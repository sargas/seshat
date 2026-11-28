package net.neoturbine.seshat.domain.usecase

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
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
    fun `commits all four triage decisions using append-only snapshot model`() = runTest {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val tCarry = Task(
            id = "t-carry",
            title = "Replace fridge water filter",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 10, 12),
            activeMonth = nov,
            targetDate = LocalDate.of(2026, 12, 15),
            carryoverCount = 1,
            createdAt = Instant.ofEpochMilli(100L)
        )
        val tEdit = Task(
            id = "t-edit",
            title = "Update LinkedIn",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 5),
            activeMonth = nov,
            targetDate = LocalDate.of(2026, 11, 20),
            carryoverCount = 0,
            createdAt = Instant.ofEpochMilli(200L)
        )
        val tDone = Task(
            id = "t-done",
            title = "Schedule emissions test",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 10),
            activeMonth = nov,
            carryoverCount = 0,
            createdAt = Instant.ofEpochMilli(300L)
        )
        val tCross = Task(
            id = "t-cross",
            title = "Research obscure keyboard switches",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 18),
            activeMonth = nov,
            carryoverCount = 0,
            createdAt = Instant.ofEpochMilli(400L)
        )

        val repo = InMemoryTaskRepository(listOf(tCarry, tEdit, tDone, tCross))
        val prefs = InMemoryPrefsRepository(nov)
        var nextId = 1
        val useCase = ExecuteMonthlyReflectionUseCase(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
            clockProvider = FixedClock(LocalDate.of(2026, 12, 1), rolloverNow),
            idGenerator = { "new-${nextId++}" }
        )

        val newTargetDate = LocalDate.of(2026, 12, 22)
        val outcome = useCase(
            closingMonth = nov,
            targetMonth = dec,
            decisions = mapOf(
                "t-carry" to RolloverDecision.CarryOver,
                "t-edit" to RolloverDecision.EditAndCarryOver(
                    newTitle = "  Draft 3 bullet points for current role  ",
                    targetDate = newTargetDate
                ),
                "t-done" to RolloverDecision.MarkDone,
                "t-cross" to RolloverDecision.CrossOut
            )
        )

        assertEquals(nov, outcome.closingMonth)
        assertEquals(dec, outcome.targetMonth)
        assertEquals(2, outcome.carriedOverCount)
        assertEquals(1, outcome.markedDoneCount)
        assertEquals(1, outcome.crossedOutCount)
        assertEquals(dec, prefs.currentMonth)
        assertEquals(1, repo.rolloverCalls)

        // Closing month snapshots preserved faithfully
        val closedCarry = repo.getTaskById("t-carry")!!
        assertEquals(TaskStatus.MIGRATED, closedCarry.status)
        assertEquals(nov, closedCarry.activeMonth)
        assertEquals("Replace fridge water filter", closedCarry.title)
        assertEquals(rolloverNow, closedCarry.resolvedAt)

        val closedEdit = repo.getTaskById("t-edit")!!
        assertEquals(TaskStatus.MIGRATED, closedEdit.status)
        assertEquals("Update LinkedIn", closedEdit.title) // Original wording preserved in archive
        assertEquals(LocalDate.of(2026, 11, 20), closedEdit.targetDate) // Original date preserved in archive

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
    fun `carry over clears past target dates without guilt while preserving upcoming ones`() = runTest {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val pastTargetTask = Task(
            id = "t-past",
            title = "Renew library card",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 3),
            activeMonth = nov,
            targetDate = LocalDate.of(2026, 11, 15),
            createdAt = Instant.ofEpochMilli(100L)
        )
        val todayTargetTask = Task(
            id = "t-today",
            title = "Submit reimbursement",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 20),
            activeMonth = nov,
            targetDate = LocalDate.of(2026, 12, 1),
            createdAt = Instant.ofEpochMilli(200L)
        )

        val repo = InMemoryTaskRepository(listOf(pastTargetTask, todayTargetTask))
        val prefs = InMemoryPrefsRepository(nov)
        var nextId = 1
        val useCase = ExecuteMonthlyReflectionUseCase(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
            clockProvider = FixedClock(LocalDate.of(2026, 12, 1), rolloverNow),
            idGenerator = { "dec-${nextId++}" }
        )

        useCase(
            closingMonth = nov,
            targetMonth = dec,
            decisions = mapOf(
                "t-past" to RolloverDecision.CarryOver,
                "t-today" to RolloverDecision.CarryOver
            )
        )

        val decTasks = repo.getActiveMonthTasks(dec)
        assertNull(decTasks.first { it.originTaskId == "t-past" }.targetDate)
        assertEquals(LocalDate.of(2026, 12, 1), decTasks.first { it.originTaskId == "t-today" }.targetDate)
        // Closing snapshot keeps historical target date intact
        assertEquals(LocalDate.of(2026, 11, 15), repo.getTaskById("t-past")!!.targetDate)
    }

    @Test
    fun `handles multi-month gap directly in a single pass with zero empty intermediate months`() = runTest {
        val aug = YearMonth.of(2026, 8)
        val nov = YearMonth.of(2026, 11)
        val openAug = Task(
            id = "aug-1",
            title = "Renew passport",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 8, 14),
            activeMonth = aug,
            carryoverCount = 0,
            createdAt = Instant.ofEpochMilli(100L)
        )

        val repo = InMemoryTaskRepository(listOf(openAug))
        val prefs = InMemoryPrefsRepository(aug)
        val useCase = ExecuteMonthlyReflectionUseCase(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
            clockProvider = FixedClock(LocalDate.of(2026, 11, 28), rolloverNow),
            idGenerator = { "nov-child-1" }
        )

        val outcome = useCase(
            closingMonth = aug,
            targetMonth = nov,
            decisions = mapOf("aug-1" to RolloverDecision.CarryOver)
        )

        assertEquals(nov, prefs.currentMonth)
        assertEquals(1, outcome.carriedOverCount)

        // No tasks created for September or October
        assertTrue(repo.getActiveMonthTasks(YearMonth.of(2026, 9)).isEmpty())
        assertTrue(repo.getActiveMonthTasks(YearMonth.of(2026, 10)).isEmpty())

        val novTasks = repo.getActiveMonthTasks(nov)
        assertEquals(1, novTasks.size)
        assertEquals(1, novTasks.single().carryoverCount)
        assertEquals("aug-1", novTasks.single().originTaskId)
    }

    @Test
    fun `handles year boundary rollover from December to January`() = runTest {
        val dec2026 = YearMonth.of(2026, 12)
        val jan2027 = YearMonth.of(2027, 1)
        val decTask = Task(
            id = "dec-1",
            title = "File quarterly estimated taxes",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 12, 29),
            activeMonth = dec2026,
            targetDate = LocalDate.of(2027, 1, 15),
            carryoverCount = 0,
            createdAt = Instant.ofEpochMilli(100L)
        )

        val repo = InMemoryTaskRepository(listOf(decTask))
        val prefs = InMemoryPrefsRepository(dec2026)
        val useCase = ExecuteMonthlyReflectionUseCase(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
            clockProvider = FixedClock(LocalDate.of(2027, 1, 2), Instant.parse("2027-01-02T09:00:00Z")),
            idGenerator = { "jan-1" }
        )

        val outcome = useCase(
            closingMonth = dec2026,
            targetMonth = jan2027,
            decisions = mapOf("dec-1" to RolloverDecision.CarryOver)
        )

        assertEquals(dec2026, outcome.closingMonth)
        assertEquals(jan2027, outcome.targetMonth)
        assertEquals(jan2027, prefs.currentMonth)

        val carried = repo.getActiveMonthTasks(jan2027).single()
        assertEquals(jan2027, carried.activeMonth)
        assertEquals(LocalDate.of(2026, 12, 29), carried.loggedDate)
        assertEquals(LocalDate.of(2027, 1, 15), carried.targetDate)
        assertEquals(1, carried.carryoverCount)
    }

    @Test
    fun `handles empty month or all-resolved month without unnecessary task writes`() = runTest {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val alreadyDone = Task(
            id = "done-only",
            title = "Finished task",
            status = TaskStatus.DONE,
            loggedDate = LocalDate.of(2026, 11, 12),
            activeMonth = nov,
            resolvedAt = Instant.ofEpochMilli(500L),
            createdAt = Instant.ofEpochMilli(100L)
        )

        val repo = InMemoryTaskRepository(listOf(alreadyDone))
        val prefs = InMemoryPrefsRepository(nov)
        val useCase = ExecuteMonthlyReflectionUseCase(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
            clockProvider = FixedClock(LocalDate.of(2026, 12, 1), rolloverNow)
        )

        val outcome = useCase(
            closingMonth = nov,
            targetMonth = dec,
            decisions = emptyMap()
        )

        assertEquals(dec, prefs.currentMonth)
        assertEquals(0, repo.rolloverCalls)
        assertEquals(0, outcome.carriedOverCount)
        assertEquals(0, outcome.markedDoneCount)
        assertEquals(0, outcome.crossedOutCount)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects early rollover when target month is not after closing month`() = runTest {
        val nov = YearMonth.of(2026, 11)
        val repo = InMemoryTaskRepository(emptyList())
        val prefs = InMemoryPrefsRepository(nov)
        val useCase = ExecuteMonthlyReflectionUseCase(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
            clockProvider = FixedClock(LocalDate.of(2026, 11, 28), rolloverNow)
        )

        useCase(
            closingMonth = nov,
            targetMonth = nov,
            decisions = emptyMap()
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects blank edited title`() = runTest {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val openTask = Task(
            id = "t-1",
            title = "Original",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 5),
            activeMonth = nov,
            createdAt = Instant.ofEpochMilli(100L)
        )
        val repo = InMemoryTaskRepository(listOf(openTask))
        val prefs = InMemoryPrefsRepository(nov)
        val useCase = ExecuteMonthlyReflectionUseCase(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = BuildRolloverQueueUseCase(),
            clockProvider = FixedClock(LocalDate.of(2026, 12, 1), rolloverNow)
        )

        useCase(
            closingMonth = nov,
            targetMonth = dec,
            decisions = mapOf("t-1" to RolloverDecision.EditAndCarryOver("   "))
        )
    }

    private class FixedClock(
        private val today: LocalDate,
        private val now: Instant
    ) : ClockProvider {
        override fun today(): LocalDate = today
        override fun currentYearMonth(): YearMonth = YearMonth.from(today)
        override fun now(): Instant = now
    }

    private class InMemoryPrefsRepository(initial: YearMonth) : JournalPreferencesRepository {
        private val state = MutableStateFlow(initial)
        private val display = MutableStateFlow(DisplayPreferences())
        val currentMonth: YearMonth get() = state.value
        override fun observeActiveYearMonth(): Flow<YearMonth> = state
        override suspend fun setActiveYearMonth(yearMonth: YearMonth) {
            state.value = yearMonth
        }
        override fun observeDisplayPreferences(): Flow<DisplayPreferences> = display
        override suspend fun setThemePreference(preference: ThemePreference) {
            display.value = display.value.copy(themePreference = preference)
        }
        override suspend fun setDynamicColor(enabled: Boolean) {
            display.value = display.value.copy(dynamicColor = enabled)
        }
    }

    private class InMemoryTaskRepository(initial: List<Task>) : TaskRepository {
        private val store = MutableStateFlow(initial.associateBy { it.id })
        var rolloverCalls: Int = 0

        override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
            store.map { map ->
                map.values.filter { it.activeMonth == activeMonth && it.status != TaskStatus.MIGRATED }
            }

        override suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task> =
            store.value.values.filter { it.activeMonth == activeMonth && it.status != TaskStatus.MIGRATED }

        override suspend fun getTaskById(id: String): Task? = store.value[id]

        override suspend fun upsertTask(task: Task) {
            store.value = store.value + (task.id to task)
        }

        override suspend fun deleteTask(id: String) {
            store.value = store.value - id
        }

        override suspend fun applyRollover(
            updatedClosingTasks: List<Task>,
            insertedTargetTasks: List<Task>
        ) {
            rolloverCalls++
            val updated = store.value.toMutableMap()
            updatedClosingTasks.forEach { updated[it.id] = it }
            insertedTargetTasks.forEach { updated[it.id] = it }
            store.value = updated
        }

        override fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>> =
            store.map { map -> map.values.filter { it.activeMonth.isBefore(beforeMonth) } }

        override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
            store.map { map -> map.values.filter { it.activeMonth == yearMonth } }

        override fun observeTotalTaskCount(): Flow<Int> = store.map { it.size }

        override fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int> =
            store.map { map ->
                map.values.filter { it.activeMonth.isBefore(beforeMonth) }.map { it.activeMonth }.distinct().size
            }
    }
}
