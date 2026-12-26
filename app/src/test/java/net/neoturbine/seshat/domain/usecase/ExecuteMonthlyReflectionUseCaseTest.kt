package net.neoturbine.seshat.domain.usecase

import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.RolloverCommitResult
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverExecutionResult
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.deterministicCarriedTaskId
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeConnectivityRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class ExecuteMonthlyReflectionUseCaseTest {
    private val rolloverNow = Instant.parse("2026-12-01T14:00:00Z")
    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)

    private fun createUseCase(
        repo: FakeTaskRepository,
        today: LocalDate = LocalDate.of(2026, 12, 1),
        now: Instant = rolloverNow,
        isOffline: Boolean = false,
        idGenerator: ((String, YearMonth) -> String)? = null,
    ): ExecuteMonthlyReflectionUseCase =
        if (idGenerator != null) {
            ExecuteMonthlyReflectionUseCase(
                taskRepository = repo,
                buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
                clockProvider = FakeClockProvider(today, now),
                connectivityRepository = FakeConnectivityRepository(isOffline),
                idGenerator = idGenerator,
            )
        } else {
            ExecuteMonthlyReflectionUseCase(
                taskRepository = repo,
                buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
                clockProvider = FakeClockProvider(today, now),
                connectivityRepository = FakeConnectivityRepository(isOffline),
            )
        }

    @Test
    fun `commits all four triage decisions atomically with active month advance`() =
        runTest {
            val tCarry =
                testTask(
                    id = "t-carry",
                    title = "Replace fridge water filter",
                    loggedDate = LocalDate.of(2026, 10, 12),
                    activeMonth = nov,
                    targetDate = LocalDate.of(2026, 12, 15),
                    carryoverCount = 1,
                    originTaskId = "t-root",
                )
            val tEdit =
                testTask(
                    id = "t-edit",
                    title = "Update LinkedIn",
                    loggedDate = LocalDate.of(2026, 11, 5),
                    targetDate = LocalDate.of(2026, 11, 20),
                    createdAt = Instant.ofEpochMilli(200L),
                )
            val tDone =
                testTask(
                    id = "t-done",
                    title = "Schedule emissions test",
                    loggedDate = LocalDate.of(2026, 11, 10),
                    createdAt = Instant.ofEpochMilli(300L),
                )
            val tCross =
                testTask(
                    id = "t-cross",
                    title = "Research obscure keyboard switches",
                    loggedDate = LocalDate.of(2026, 11, 18),
                    createdAt = Instant.ofEpochMilli(400L),
                )

            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(tCarry, tEdit, tDone, tCross))
            var nextId = 1
            val useCase = createUseCase(repo = repo, idGenerator = { _, _ -> "new-${nextId++}" })

            val newTargetDate = LocalDate.of(2026, 12, 22)
            val result =
                useCase(
                    closingMonth = nov,
                    targetMonth = dec,
                    decisions =
                        mapOf(
                            "t-carry" to RolloverDecision.CarryOver,
                            "t-edit" to
                                RolloverDecision.EditAndCarryOver(
                                    newTitle = "  Draft 3 bullet points for current role  ",
                                    targetDate = newTargetDate,
                                ),
                            "t-done" to RolloverDecision.MarkDone,
                            "t-cross" to RolloverDecision.CrossOut,
                        ),
                )
            val completed = result as RolloverExecutionResult.Completed

            assertEquals(dec, completed.targetMonth)
            assertEquals(RolloverMode.MONTHLY_ADVANCE, completed.mode)
            assertEquals(dec, repo.currentMonth)
            assertEquals(LocalDate.of(2026, 12, 1), repo.lastDailyReflectionDateValue)
            assertEquals(1, repo.rolloverCalls)
            assertEquals(setOf(nov), repo.lastRecordedArchivedMonths)
            assertEquals(setOf(nov), repo.archivedMonths.value)

            // Closing month snapshots preserved faithfully
            val closedCarry = repo.getTaskById("t-carry")!!
            assertEquals(TaskStatus.MIGRATED, closedCarry.status)
            assertEquals(nov, closedCarry.activeMonth)
            assertEquals("Replace fridge water filter", closedCarry.title)
            assertEquals(rolloverNow, closedCarry.resolvedAt)

            val closedEdit = repo.getTaskById("t-edit")!!
            assertEquals(TaskStatus.MIGRATED, closedEdit.status)
            assertEquals("Update LinkedIn", closedEdit.title)
            assertEquals(LocalDate.of(2026, 11, 20), closedEdit.targetDate)

            val closedDone = repo.getTaskById("t-done")!!
            assertEquals(TaskStatus.DONE, closedDone.status)
            assertEquals(rolloverNow, closedDone.resolvedAt)

            val closedCross = repo.getTaskById("t-cross")!!
            assertEquals(TaskStatus.CROSSED_OUT, closedCross.status)
            assertEquals(rolloverNow, closedCross.resolvedAt)

            // Target month seeded strictly with carried-over linked rows
            val decTasks = repo.allTasksFor(dec)
            assertEquals(2, decTasks.size)

            val childCarry = decTasks.first { it.originTaskId == "t-carry" }
            assertEquals("Replace fridge water filter", childCarry.title)
            assertEquals(TaskStatus.OPEN, childCarry.status)
            assertEquals(dec, childCarry.activeMonth)
            assertEquals(2, childCarry.carryoverCount)
            assertEquals(tCarry.loggedDate, childCarry.loggedDate)
            assertEquals(tCarry.targetDate, childCarry.targetDate)
            assertNull(childCarry.resolvedAt)

            val childEdit = decTasks.first { it.originTaskId == "t-edit" }
            assertEquals("Draft 3 bullet points for current role", childEdit.title)
            assertEquals(TaskStatus.OPEN, childEdit.status)
            assertEquals(dec, childEdit.activeMonth)
            assertEquals(1, childEdit.carryoverCount)
            assertEquals(tEdit.loggedDate, childEdit.loggedDate)
            assertEquals(newTargetDate, childEdit.targetDate)
        }

    @Test
    fun `leaves pre-rollover current-month captures untouched while triaging all prior months`() =
        runTest {
            val oct = YearMonth.of(2026, 10)
            val repo =
                FakeTaskRepository(
                    initialMonth = oct,
                    initialTasks =
                        listOf(
                            testTask(id = "oct-1", title = "October leftover", loggedDate = LocalDate.of(2026, 10, 20)),
                            testTask(
                                id = "nov-1",
                                title = "November leftover",
                                loggedDate = LocalDate.of(2026, 11, 14),
                                createdAt = Instant.ofEpochMilli(200L),
                            ),
                            testTask(
                                id = "dec-pre",
                                title = "Captured on Dec 1 before rollover",
                                loggedDate = LocalDate.of(2026, 12, 1),
                                createdAt = Instant.ofEpochMilli(300L),
                            ),
                        ),
                )
            var nextId = 1
            val useCase = createUseCase(repo = repo, idGenerator = { _, _ -> "carried-${nextId++}" })

            val result =
                useCase(
                    closingMonth = oct,
                    targetMonth = dec,
                    decisions =
                        mapOf(
                            "oct-1" to RolloverDecision.MarkDone,
                            "nov-1" to RolloverDecision.CarryOver,
                        ),
                )
            val completed = result as RolloverExecutionResult.Completed

            assertEquals(dec, completed.targetMonth)
            assertEquals(dec, repo.currentMonth)
            assertEquals(TaskStatus.DONE, repo.getTaskById("oct-1")!!.status)
            assertEquals(TaskStatus.MIGRATED, repo.getTaskById("nov-1")!!.status)

            // Dec 1 capture stays untouched in Daily Logs (carryoverCount == 0, still OPEN, original id)
            val preservedDec = repo.getTaskById("dec-pre")!!
            assertEquals(TaskStatus.OPEN, preservedDec.status)
            assertEquals(0, preservedDec.carryoverCount)
            assertEquals(dec, preservedDec.activeMonth)

            // Prior months have zero stranded open tasks
            assertTrue(repo.getOpenTasksBeforeMonth(dec).isEmpty())
        }

    @Test
    fun `carry over clears past target dates without guilt while preserving upcoming ones`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-past",
                                title = "Renew library card",
                                loggedDate = LocalDate.of(2026, 11, 3),
                                targetDate = LocalDate.of(2026, 11, 15),
                            ),
                            testTask(
                                id = "t-today",
                                title = "Submit reimbursement",
                                targetDate = LocalDate.of(2026, 12, 1),
                                createdAt = Instant.ofEpochMilli(200L),
                            ),
                        ),
                )
            var nextId = 1
            val useCase = createUseCase(repo = repo, idGenerator = { _, _ -> "dec-${nextId++}" })

            useCase(
                closingMonth = nov,
                targetMonth = dec,
                decisions =
                    mapOf(
                        "t-past" to RolloverDecision.CarryOver,
                        "t-today" to RolloverDecision.CarryOver,
                    ),
            )

            val decTasks = repo.allTasksFor(dec)
            assertNull(decTasks.first { it.originTaskId == "t-past" }.targetDate)
            assertEquals(LocalDate.of(2026, 12, 1), decTasks.first { it.originTaskId == "t-today" }.targetDate)
            assertEquals(LocalDate.of(2026, 11, 15), repo.getTaskById("t-past")!!.targetDate)
        }

    @Test
    fun `handles multi-month gap directly in a single pass with zero empty intermediate months`() =
        runTest {
            val aug = YearMonth.of(2026, 8)
            val repo =
                FakeTaskRepository(
                    initialMonth = aug,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "aug-1",
                                title = "Renew passport",
                                loggedDate = LocalDate.of(2026, 8, 14),
                            ),
                        ),
                )
            val useCase =
                createUseCase(
                    repo = repo,
                    today = LocalDate.of(2026, 11, 28),
                    idGenerator = { _, _ -> "nov-child-1" },
                )

            val result =
                useCase(
                    closingMonth = aug,
                    targetMonth = nov,
                    decisions = mapOf("aug-1" to RolloverDecision.CarryOver),
                )
            val completed = result as RolloverExecutionResult.Completed

            assertEquals(nov, completed.targetMonth)
            assertEquals(nov, repo.currentMonth)

            // No tasks created for September or October
            assertTrue(repo.allTasksFor(YearMonth.of(2026, 9)).isEmpty())
            assertTrue(repo.allTasksFor(YearMonth.of(2026, 10)).isEmpty())
            assertEquals(setOf(aug), repo.archivedMonths.value)

            val novTasks = repo.allTasksFor(nov)
            assertEquals(1, novTasks.size)
            assertEquals(1, novTasks.single().carryoverCount)
            assertEquals("aug-1", novTasks.single().originTaskId)
        }

    @Test
    fun `handles year boundary rollover from December to January`() =
        runTest {
            val jan2027 = YearMonth.of(2027, 1)
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "dec-1",
                                title = "File quarterly estimated taxes",
                                loggedDate = LocalDate.of(2026, 12, 29),
                                targetDate = LocalDate.of(2027, 1, 15),
                            ),
                        ),
                )
            val useCase =
                createUseCase(
                    repo = repo,
                    today = LocalDate.of(2027, 1, 2),
                    now = Instant.parse("2027-01-02T09:00:00Z"),
                    idGenerator = { _, _ -> "jan-1" },
                )

            val result =
                useCase(
                    closingMonth = dec,
                    targetMonth = jan2027,
                    decisions = mapOf("dec-1" to RolloverDecision.CarryOver),
                )
            val completed = result as RolloverExecutionResult.Completed

            assertEquals(jan2027, completed.targetMonth)
            assertEquals(jan2027, repo.currentMonth)

            val carried = repo.allTasksFor(jan2027).single()
            assertEquals(jan2027, carried.activeMonth)
            assertEquals(LocalDate.of(2026, 12, 29), carried.loggedDate)
            assertEquals(LocalDate.of(2027, 1, 15), carried.targetDate)
            assertEquals(1, carried.carryoverCount)
        }

    @Test
    fun `handles empty month or all-resolved month by advancing active month atomically`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "done-only",
                                title = "Finished task",
                                status = TaskStatus.DONE,
                                loggedDate = LocalDate.of(2026, 11, 12),
                                resolvedAt = Instant.ofEpochMilli(500L),
                            ),
                        ),
                )
            val result =
                createUseCase(repo = repo)(
                    closingMonth = nov,
                    targetMonth = dec,
                    decisions = emptyMap(),
                )
            val completed = result as RolloverExecutionResult.Completed

            assertEquals(dec, completed.targetMonth)
            assertEquals(dec, repo.currentMonth)
            assertEquals(1, repo.rolloverCalls)
            assertTrue(repo.allTasksFor(dec).isEmpty())
        }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects early rollover when target month is not after closing month`() =
        runTest {
            createUseCase(repo = FakeTaskRepository(initialMonth = nov), today = LocalDate.of(2026, 11, 28))(
                closingMonth = nov,
                targetMonth = nov,
                decisions = emptyMap(),
            )
        }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects blank edited title`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-1",
                                title = "Original",
                                loggedDate = LocalDate.of(2026, 11, 5),
                            ),
                        ),
                )
            createUseCase(repo = repo)(
                closingMonth = nov,
                targetMonth = dec,
                decisions = mapOf("t-1" to RolloverDecision.EditAndCarryOver("   ")),
            )
        }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects edited title exceeding max length`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-1",
                                title = "Original",
                                loggedDate = LocalDate.of(2026, 11, 5),
                            ),
                        ),
                )
            createUseCase(repo = repo)(
                closingMonth = nov,
                targetMonth = dec,
                decisions = mapOf("t-1" to RolloverDecision.EditAndCarryOver("a".repeat(Task.MAX_TITLE_LENGTH + 1))),
            )
        }

    @Test
    fun `returns QueueOutdated without mutating repository when late-synced open task arrives before commit`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-1",
                                title = "Original November task",
                                loggedDate = LocalDate.of(2026, 11, 5),
                            ),
                            testTask(
                                id = "t-late",
                                title = "Synced from offline phone",
                                loggedDate = LocalDate.of(2026, 11, 22),
                                createdAt = Instant.ofEpochMilli(200L),
                            ),
                        ),
                )
            val result =
                createUseCase(repo = repo)(
                    closingMonth = nov,
                    targetMonth = dec,
                    decisions = mapOf("t-1" to RolloverDecision.MarkDone),
                )

            val outdated = result as RolloverExecutionResult.QueueOutdated
            assertEquals(nov, outdated.closingMonth)
            assertEquals(listOf("t-1", "t-late"), outdated.refreshedQueue.map { it.id })
            assertEquals(0, repo.rolloverCalls)
            assertEquals(nov, repo.currentMonth)
            assertEquals(TaskStatus.OPEN, repo.getTaskById("t-1")!!.status)
        }

    @Test
    fun `returns AlreadyUpToDate without mutating repository when another device already committed rollover`() =
        runTest {
            val repo = FakeTaskRepository(initialMonth = dec)
            val result =
                createUseCase(repo = repo, today = LocalDate.of(2026, 12, 2))(
                    closingMonth = nov,
                    targetMonth = dec,
                    decisions = emptyMap(),
                )

            val alreadyUpToDate = result as RolloverExecutionResult.AlreadyUpToDate
            assertEquals(dec, alreadyUpToDate.activeYearMonth)
            assertEquals(0, repo.rolloverCalls)
            assertNull(repo.lastDailyReflectionDateValue)
        }

    @Test
    fun `deterministicCarriedTaskId is stable, unique per parent-month, and fixed 36-char UUID across chains`() {
        val jan = YearMonth.of(2027, 1)

        val first = deterministicCarriedTaskId("task-root", dec)
        val second = deterministicCarriedTaskId("task-root", dec)
        val nextMonth = deterministicCarriedTaskId("task-root", jan)
        val chained = deterministicCarriedTaskId(first, jan)

        assertEquals(first, second)
        assertNotEquals(first, nextMonth)
        assertNotEquals(first, chained)
        assertEquals(36, first.length)
        assertEquals(36, chained.length)
        assertTrue(Task.isValidId(first))
        assertTrue(Task.isValidId(chained))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects rollover into a future calendar month beyond clockProvider`() =
        runTest {
            createUseCase(repo = FakeTaskRepository(initialMonth = nov), today = LocalDate.of(2026, 11, 30))(
                closingMonth = nov,
                targetMonth = dec,
                decisions = emptyMap(),
            )
        }

    @Test
    fun `returns Offline without mutating repository when device is offline`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-offline",
                                title = "Offline item",
                                loggedDate = LocalDate.of(2026, 11, 10),
                            ),
                        ),
                )
            val result =
                createUseCase(repo = repo, isOffline = true)(
                    closingMonth = nov,
                    targetMonth = dec,
                    decisions = mapOf("t-offline" to RolloverDecision.CarryOver),
                )

            assertEquals(RolloverExecutionResult.Offline, result)
            assertEquals(0, repo.rolloverCalls)
            assertEquals(nov, repo.currentMonth)
        }

    @Test
    fun `late-synced recovery triages prior-month open tasks without changing activeYearMonth or daily reflection`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "late-1",
                                title = "Captured offline in November",
                                loggedDate = LocalDate.of(2026, 11, 29),
                            ),
                        ),
                )
            repo.lastDailyReflectionDate.value = LocalDate.of(2026, 12, 1)

            val result =
                createUseCase(repo = repo, today = LocalDate.of(2026, 12, 5))(
                    closingMonth = dec,
                    targetMonth = dec,
                    decisions = mapOf("late-1" to RolloverDecision.CarryOver),
                    mode = RolloverMode.LATE_SYNCED_RECOVERY,
                )

            val completed = result as RolloverExecutionResult.Completed
            assertEquals(dec, completed.targetMonth)
            assertEquals(RolloverMode.LATE_SYNCED_RECOVERY, completed.mode)
            assertEquals(dec, repo.currentMonth)
            // Daily reflection date from Dec 1 stays untouched (not bumped to Dec 5).
            assertEquals(LocalDate.of(2026, 12, 1), repo.lastDailyReflectionDateValue)
            assertEquals(TaskStatus.MIGRATED, repo.getTaskById("late-1")!!.status)
            val carried = repo.getTaskById(deterministicCarriedTaskId("late-1", dec))!!
            assertEquals(dec, carried.activeMonth)
            assertEquals("late-1", carried.originTaskId)
            assertEquals(1, carried.carryoverCount)
            assertEquals(setOf(nov), repo.lastRecordedArchivedMonths)
            assertEquals(setOf(nov), repo.archivedMonths.value)
        }

    @Test
    fun `all-clear rollover records closing month with only resolved tasks and omits empty skipped months`() =
        runTest {
            val oct = YearMonth.of(2026, 10)
            val jan = YearMonth.of(2027, 1)
            val repo =
                FakeTaskRepository(
                    initialMonth = oct,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "oct-done",
                                title = "Already done in October",
                                status = TaskStatus.DONE,
                                loggedDate = LocalDate.of(2026, 10, 15),
                                activeMonth = oct,
                            ),
                        ),
                )

            val result =
                createUseCase(repo = repo, today = LocalDate.of(2027, 1, 5))(
                    closingMonth = oct,
                    targetMonth = jan,
                    decisions = emptyMap(),
                )

            assertTrue(result is RolloverExecutionResult.Completed)
            assertEquals(setOf(oct), repo.lastRecordedArchivedMonths)
            assertEquals(setOf(oct), repo.archivedMonths.value)
        }

    @Test
    fun `maps repository TasksChanged conflict to QueueOutdated with refreshed queue`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-conflict",
                                title = "Concurrent edit",
                                loggedDate = LocalDate.of(2026, 11, 10),
                            ),
                        ),
                )
            repo.nextRolloverCommitResult = RolloverCommitResult.TasksChanged

            val result =
                createUseCase(repo = repo)(
                    closingMonth = nov,
                    targetMonth = dec,
                    decisions = mapOf("t-conflict" to RolloverDecision.CarryOver),
                )

            val outdated = result as RolloverExecutionResult.QueueOutdated
            assertEquals(nov, outdated.closingMonth)
            assertEquals(listOf("t-conflict"), outdated.refreshedQueue.map { it.id })
        }
}
