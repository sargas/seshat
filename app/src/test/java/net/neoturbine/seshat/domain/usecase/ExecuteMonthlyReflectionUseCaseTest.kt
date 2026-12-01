package net.neoturbine.seshat.domain.usecase

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class ExecuteMonthlyReflectionUseCaseTest {
    private val rolloverNow = Instant.parse("2026-12-01T14:00:00Z")

    @Test
    fun `commits all four triage decisions atomically with active month advance`() =
        runTest {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val tCarry =
                Task(
                    id = "t-carry",
                    title = "Replace fridge water filter",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 10, 12),
                    activeMonth = nov,
                    targetDate = LocalDate.of(2026, 12, 15),
                    carryoverCount = 1,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val tEdit =
                Task(
                    id = "t-edit",
                    title = "Update LinkedIn",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 5),
                    activeMonth = nov,
                    targetDate = LocalDate.of(2026, 11, 20),
                    carryoverCount = 0,
                    createdAt = Instant.ofEpochMilli(200L),
                )
            val tDone =
                Task(
                    id = "t-done",
                    title = "Schedule emissions test",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 10),
                    activeMonth = nov,
                    carryoverCount = 0,
                    createdAt = Instant.ofEpochMilli(300L),
                )
            val tCross =
                Task(
                    id = "t-cross",
                    title = "Research obscure keyboard switches",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 18),
                    activeMonth = nov,
                    carryoverCount = 0,
                    createdAt = Instant.ofEpochMilli(400L),
                )

            val repo = InMemoryTaskRepository(initialMonth = nov, initial = listOf(tCarry, tEdit, tDone, tCross))
            var nextId = 1
            val useCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
                    clockProvider = FixedClock(LocalDate.of(2026, 12, 1), rolloverNow),
                    idGenerator = { "new-${nextId++}" },
                )

            val newTargetDate = LocalDate.of(2026, 12, 22)
            val outcome =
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

            assertEquals(nov, outcome.closingMonth)
            assertEquals(dec, outcome.targetMonth)
            assertEquals(2, outcome.carriedOverCount)
            assertEquals(1, outcome.markedDoneCount)
            assertEquals(1, outcome.crossedOutCount)
            assertEquals(dec, repo.currentMonth)
            assertEquals(LocalDate.of(2026, 12, 1), repo.lastDailyReflectionDate)
            assertEquals(1, repo.rolloverCalls)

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
            val decTasks = repo.getActiveMonthTasks(dec)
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
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)

            val octLeftover =
                Task(
                    id = "oct-1",
                    title = "October leftover",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 10, 20),
                    activeMonth = oct,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val novLeftover =
                Task(
                    id = "nov-1",
                    title = "November leftover",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 14),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(200L),
                )
            val decPreRolloverCapture =
                Task(
                    id = "dec-pre",
                    title = "Captured on Dec 1 before rollover",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 12, 1),
                    activeMonth = dec,
                    carryoverCount = 0,
                    createdAt = Instant.ofEpochMilli(300L),
                )

            val repo =
                InMemoryTaskRepository(
                    initialMonth = oct,
                    initial = listOf(octLeftover, novLeftover, decPreRolloverCapture),
                )
            var nextId = 1
            val useCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
                    clockProvider = FixedClock(LocalDate.of(2026, 12, 1), rolloverNow),
                    idGenerator = { "carried-${nextId++}" },
                )

            val outcome =
                useCase(
                    closingMonth = oct,
                    targetMonth = dec,
                    decisions =
                        mapOf(
                            "oct-1" to RolloverDecision.MarkDone,
                            "nov-1" to RolloverDecision.CarryOver,
                        ),
                )

            assertEquals(dec, repo.currentMonth)
            assertEquals(1, outcome.carriedOverCount)
            assertEquals(1, outcome.markedDoneCount)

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
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val pastTargetTask =
                Task(
                    id = "t-past",
                    title = "Renew library card",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 3),
                    activeMonth = nov,
                    targetDate = LocalDate.of(2026, 11, 15),
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val todayTargetTask =
                Task(
                    id = "t-today",
                    title = "Submit reimbursement",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 20),
                    activeMonth = nov,
                    targetDate = LocalDate.of(2026, 12, 1),
                    createdAt = Instant.ofEpochMilli(200L),
                )

            val repo = InMemoryTaskRepository(initialMonth = nov, initial = listOf(pastTargetTask, todayTargetTask))
            var nextId = 1
            val useCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
                    clockProvider = FixedClock(LocalDate.of(2026, 12, 1), rolloverNow),
                    idGenerator = { "dec-${nextId++}" },
                )

            useCase(
                closingMonth = nov,
                targetMonth = dec,
                decisions =
                    mapOf(
                        "t-past" to RolloverDecision.CarryOver,
                        "t-today" to RolloverDecision.CarryOver,
                    ),
            )

            val decTasks = repo.getActiveMonthTasks(dec)
            assertNull(decTasks.first { it.originTaskId == "t-past" }.targetDate)
            assertEquals(LocalDate.of(2026, 12, 1), decTasks.first { it.originTaskId == "t-today" }.targetDate)
            assertEquals(LocalDate.of(2026, 11, 15), repo.getTaskById("t-past")!!.targetDate)
        }

    @Test
    fun `handles multi-month gap directly in a single pass with zero empty intermediate months`() =
        runTest {
            val aug = YearMonth.of(2026, 8)
            val nov = YearMonth.of(2026, 11)
            val openAug =
                Task(
                    id = "aug-1",
                    title = "Renew passport",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 8, 14),
                    activeMonth = aug,
                    carryoverCount = 0,
                    createdAt = Instant.ofEpochMilli(100L),
                )

            val repo = InMemoryTaskRepository(initialMonth = aug, initial = listOf(openAug))
            val useCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
                    clockProvider = FixedClock(LocalDate.of(2026, 11, 28), rolloverNow),
                    idGenerator = { "nov-child-1" },
                )

            val outcome =
                useCase(
                    closingMonth = aug,
                    targetMonth = nov,
                    decisions = mapOf("aug-1" to RolloverDecision.CarryOver),
                )

            assertEquals(nov, repo.currentMonth)
            assertEquals(1, outcome.carriedOverCount)

            // No tasks created for September or October
            assertTrue(repo.allTasksFor(YearMonth.of(2026, 9)).isEmpty())
            assertTrue(repo.allTasksFor(YearMonth.of(2026, 10)).isEmpty())

            val novTasks = repo.getActiveMonthTasks(nov)
            assertEquals(1, novTasks.size)
            assertEquals(1, novTasks.single().carryoverCount)
            assertEquals("aug-1", novTasks.single().originTaskId)
        }

    @Test
    fun `handles year boundary rollover from December to January`() =
        runTest {
            val dec2026 = YearMonth.of(2026, 12)
            val jan2027 = YearMonth.of(2027, 1)
            val decTask =
                Task(
                    id = "dec-1",
                    title = "File quarterly estimated taxes",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 12, 29),
                    activeMonth = dec2026,
                    targetDate = LocalDate.of(2027, 1, 15),
                    carryoverCount = 0,
                    createdAt = Instant.ofEpochMilli(100L),
                )

            val repo = InMemoryTaskRepository(initialMonth = dec2026, initial = listOf(decTask))
            val useCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
                    clockProvider = FixedClock(LocalDate.of(2027, 1, 2), Instant.parse("2027-01-02T09:00:00Z")),
                    idGenerator = { "jan-1" },
                )

            val outcome =
                useCase(
                    closingMonth = dec2026,
                    targetMonth = jan2027,
                    decisions = mapOf("dec-1" to RolloverDecision.CarryOver),
                )

            assertEquals(dec2026, outcome.closingMonth)
            assertEquals(jan2027, outcome.targetMonth)
            assertEquals(jan2027, repo.currentMonth)

            val carried = repo.getActiveMonthTasks(jan2027).single()
            assertEquals(jan2027, carried.activeMonth)
            assertEquals(LocalDate.of(2026, 12, 29), carried.loggedDate)
            assertEquals(LocalDate.of(2027, 1, 15), carried.targetDate)
            assertEquals(1, carried.carryoverCount)
        }

    @Test
    fun `handles empty month or all-resolved month by advancing active month atomically`() =
        runTest {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val alreadyDone =
                Task(
                    id = "done-only",
                    title = "Finished task",
                    status = TaskStatus.DONE,
                    loggedDate = LocalDate.of(2026, 11, 12),
                    activeMonth = nov,
                    resolvedAt = Instant.ofEpochMilli(500L),
                    createdAt = Instant.ofEpochMilli(100L),
                )

            val repo = InMemoryTaskRepository(initialMonth = nov, initial = listOf(alreadyDone))
            val useCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
                    clockProvider = FixedClock(LocalDate.of(2026, 12, 1), rolloverNow),
                )

            val outcome =
                useCase(
                    closingMonth = nov,
                    targetMonth = dec,
                    decisions = emptyMap(),
                )

            assertEquals(dec, repo.currentMonth)
            assertEquals(1, repo.rolloverCalls)
            assertEquals(0, outcome.carriedOverCount)
            assertEquals(0, outcome.markedDoneCount)
            assertEquals(0, outcome.crossedOutCount)
        }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects early rollover when target month is not after closing month`() =
        runTest {
            val nov = YearMonth.of(2026, 11)
            val repo = InMemoryTaskRepository(initialMonth = nov, initial = emptyList())
            val useCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
                    clockProvider = FixedClock(LocalDate.of(2026, 11, 28), rolloverNow),
                )

            useCase(
                closingMonth = nov,
                targetMonth = nov,
                decisions = emptyMap(),
            )
        }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects blank edited title`() =
        runTest {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val openTask =
                Task(
                    id = "t-1",
                    title = "Original",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 5),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo = InMemoryTaskRepository(initialMonth = nov, initial = listOf(openTask))
            val useCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
                    clockProvider = FixedClock(LocalDate.of(2026, 12, 1), rolloverNow),
                )

            useCase(
                closingMonth = nov,
                targetMonth = dec,
                decisions = mapOf("t-1" to RolloverDecision.EditAndCarryOver("   ")),
            )
        }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects edited title exceeding max length`() =
        runTest {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val openTask =
                Task(
                    id = "t-1",
                    title = "Original",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 5),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo = InMemoryTaskRepository(initialMonth = nov, initial = listOf(openTask))
            val useCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
                    clockProvider = FixedClock(LocalDate.of(2026, 12, 1), rolloverNow),
                )

            useCase(
                closingMonth = nov,
                targetMonth = dec,
                decisions = mapOf("t-1" to RolloverDecision.EditAndCarryOver("a".repeat(Task.MAX_TITLE_LENGTH + 1))),
            )
        }

    private class FixedClock(
        private val today: LocalDate,
        private val now: Instant,
    ) : ClockProvider {
        override fun today(): LocalDate = today

        override fun currentYearMonth(): YearMonth = YearMonth.from(today)

        override fun now(): Instant = now
    }

    private class InMemoryTaskRepository(
        initialMonth: YearMonth,
        initial: List<Task>,
    ) : TaskRepository {
        private val activeMonthFlow = MutableStateFlow(initialMonth)
        private val lastDailyReflectionDateFlow = MutableStateFlow<LocalDate?>(null)
        private val store = MutableStateFlow(initial.associateBy { it.id })
        var rolloverCalls: Int = 0
        val currentMonth: YearMonth get() = activeMonthFlow.value
        val lastDailyReflectionDate: LocalDate? get() = lastDailyReflectionDateFlow.value

        fun allTasksFor(month: YearMonth): List<Task> = store.value.values.filter { it.activeMonth == month }

        override fun observeActiveYearMonth(): Flow<YearMonth> = activeMonthFlow

        override fun observeLastDailyReflectionDate(): Flow<LocalDate?> = lastDailyReflectionDateFlow

        override suspend fun setLastDailyReflectionDate(date: LocalDate?) {
            lastDailyReflectionDateFlow.value = date
        }

        override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
            store.map { map ->
                map.values.filter { !it.activeMonth.isBefore(activeMonth) && it.status != TaskStatus.MIGRATED }
            }

        override suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task> =
            store.value.values.filter { !it.activeMonth.isBefore(activeMonth) && it.status != TaskStatus.MIGRATED }

        override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> =
            store.value.values.filter { it.activeMonth.isBefore(beforeMonth) && it.status == TaskStatus.OPEN }

        override suspend fun getTaskById(id: String): Task? = store.value[id]

        override suspend fun upsertTask(task: Task) {
            store.value = store.value + (task.id to task)
        }

        override suspend fun deleteTask(id: String) {
            store.value = store.value - id
        }

        override suspend fun applyRollover(
            targetMonth: YearMonth,
            updatedClosingTasks: List<Task>,
            insertedTargetTasks: List<Task>,
            dailyReflectionDate: LocalDate,
        ) {
            rolloverCalls++
            val updated = store.value.toMutableMap()
            updatedClosingTasks.forEach { updated[it.id] = it }
            insertedTargetTasks.forEach { updated[it.id] = it }
            store.value = updated
            activeMonthFlow.value = targetMonth
            lastDailyReflectionDateFlow.value = dailyReflectionDate
        }

        override fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>> =
            store.map { map -> map.values.filter { it.activeMonth.isBefore(beforeMonth) } }

        override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
            store.map { map -> map.values.filter { it.activeMonth == yearMonth } }

        override fun observeTotalTaskCount(): Flow<Int> = store.map { it.size }

        override fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int> =
            store.map { map ->
                map.values
                    .filter { it.activeMonth.isBefore(beforeMonth) }
                    .map { it.activeMonth }
                    .distinct()
                    .size
            }
    }
}
