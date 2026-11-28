package net.neoturbine.seshat.presentation.rollover

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class MonthlyReflectionViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `gates commit until all open items have valid decisions including non-blank edited title and target date`() = runTest(testDispatcher) {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val task1 = Task(
            id = "t-1",
            title = "Renew AWS certs",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 2),
            activeMonth = nov,
            targetDate = LocalDate.of(2026, 12, 18), // upcoming -> kept as default
            createdAt = Instant.ofEpochMilli(100L)
        )
        val task2 = Task(
            id = "t-2",
            title = "Wash winter coat",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 18),
            activeMonth = nov,
            targetDate = LocalDate.of(2026, 11, 25), // past -> defaults to null
            createdAt = Instant.ofEpochMilli(200L)
        )

        val repo = FakeRolloverTaskRepo(listOf(task1, task2))
        val prefs = FakeRolloverPrefsRepo(nov)
        val clock = FakeRolloverClock(LocalDate.of(2026, 12, 1))
        val queueUseCase = BuildRolloverQueueUseCase()
        var nextId = 1
        val executeUseCase = ExecuteMonthlyReflectionUseCase(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = queueUseCase,
            clockProvider = clock,
            idGenerator = { "carried-${nextId++}" }
        )

        val viewModel = MonthlyReflectionViewModel(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = queueUseCase,
            executeMonthlyReflectionUseCase = executeUseCase,
            clockProvider = clock
        )

        val effects = mutableListOf<MonthlyReflectionEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.effects.collect { effects += it }
        }
        advanceUntilIdle()

        val initial = viewModel.uiState.value
        assertTrue(initial.isRolloverEligible)
        assertEquals(2, initial.items.size)
        assertFalse(initial.canCommit)
        // Verify default target date behavior: upcoming preserved, past cleared to null
        assertEquals(LocalDate.of(2026, 12, 18), initial.items.first { it.task.id == "t-1" }.editedTargetDate)
        assertNull(initial.items.first { it.task.id == "t-2" }.editedTargetDate)

        // Choose Edit & Carry for task1, clear text -> invalid so commit stays disabled
        viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverChoice.EDIT_AND_CARRY))
        viewModel.onIntent(MonthlyReflectionIntent.UpdateEditedTitle("t-1", "   "))
        viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-2", RolloverChoice.MARK_DONE))
        assertFalse(viewModel.uiState.value.canCommit)
        assertEquals(1, viewModel.uiState.value.decidedCount)

        // Enter valid edited title and update target date -> commit enables
        val updatedDate = LocalDate.of(2026, 12, 28)
        viewModel.onIntent(MonthlyReflectionIntent.UpdateEditedTitle("t-1", "Book AWS SAA exam slot"))
        viewModel.onIntent(MonthlyReflectionIntent.UpdateEditedTargetDate("t-1", updatedDate))
        val ready = viewModel.uiState.value
        assertTrue(ready.canCommit)
        assertEquals(2, ready.decidedCount)
        assertEquals(1, ready.carryOverCount)
        assertEquals(1, ready.markDoneCount)
        assertEquals(0, ready.crossOutCount)

        // Commit rollover atomically
        viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
        advanceUntilIdle()

        assertEquals(dec, prefs.currentMonth)
        assertEquals(listOf(MonthlyReflectionEffect.RolloverCompleted(dec)), effects)
        val decTasks = repo.getActiveMonthTasks(dec)
        assertEquals(1, decTasks.size)
        assertEquals("Book AWS SAA exam slot", decTasks.single().title)
        assertEquals(updatedDate, decTasks.single().targetDate)
    }

    @Test
    fun `defaults edited target date to existing date when today or future and null when past`() = runTest(testDispatcher) {
        val nov = YearMonth.of(2026, 11)
        val today = LocalDate.of(2026, 12, 3)
        val tasks = listOf(
            Task(
                id = "t-past",
                title = "Past due",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 11, 2),
                activeMonth = nov,
                targetDate = LocalDate.of(2026, 12, 2),
                createdAt = Instant.ofEpochMilli(100L)
            ),
            Task(
                id = "t-today",
                title = "Due today",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 11, 5),
                activeMonth = nov,
                targetDate = today,
                createdAt = Instant.ofEpochMilli(200L)
            ),
            Task(
                id = "t-future",
                title = "Due later",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 11, 8),
                activeMonth = nov,
                targetDate = LocalDate.of(2026, 12, 20),
                createdAt = Instant.ofEpochMilli(300L)
            )
        )

        val repo = FakeRolloverTaskRepo(tasks)
        val prefs = FakeRolloverPrefsRepo(nov)
        val clock = FakeRolloverClock(today)
        val queueUseCase = BuildRolloverQueueUseCase()
        val executeUseCase = ExecuteMonthlyReflectionUseCase(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = queueUseCase,
            clockProvider = clock
        )

        val viewModel = MonthlyReflectionViewModel(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = queueUseCase,
            executeMonthlyReflectionUseCase = executeUseCase,
            clockProvider = clock
        )
        advanceUntilIdle()

        val itemsById = viewModel.uiState.value.items.associateBy { it.task.id }
        assertNull(itemsById.getValue("t-past").editedTargetDate)
        assertEquals(today, itemsById.getValue("t-today").editedTargetDate)
        assertEquals(LocalDate.of(2026, 12, 20), itemsById.getValue("t-future").editedTargetDate)
    }

    @Test
    fun `disables rollover when current calendar month has not advanced`() = runTest(testDispatcher) {
        val nov = YearMonth.of(2026, 11)
        val repo = FakeRolloverTaskRepo(emptyList())
        val prefs = FakeRolloverPrefsRepo(nov)
        val clock = FakeRolloverClock(LocalDate.of(2026, 11, 28))
        val queueUseCase = BuildRolloverQueueUseCase()
        val executeUseCase = ExecuteMonthlyReflectionUseCase(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = queueUseCase,
            clockProvider = clock
        )

        val viewModel = MonthlyReflectionViewModel(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildRolloverQueueUseCase = queueUseCase,
            executeMonthlyReflectionUseCase = executeUseCase,
            clockProvider = clock
        )
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isRolloverEligible)
        assertFalse(viewModel.uiState.value.canCommit)
    }

    private class FakeRolloverClock(private val today: LocalDate) : ClockProvider {
        override fun today(): LocalDate = today
        override fun currentYearMonth(): YearMonth = YearMonth.from(today)
        override fun now(): Instant = Instant.parse("2026-12-01T12:00:00Z")
    }

    private class FakeRolloverPrefsRepo(initial: YearMonth) : JournalPreferencesRepository {
        private val flow = MutableStateFlow(initial)
        private val display = MutableStateFlow(DisplayPreferences())
        val currentMonth: YearMonth get() = flow.value
        override fun observeActiveYearMonth(): Flow<YearMonth> = flow
        override suspend fun setActiveYearMonth(yearMonth: YearMonth) {
            flow.value = yearMonth
        }
        override fun observeDisplayPreferences(): Flow<DisplayPreferences> = display
        override suspend fun setThemePreference(preference: ThemePreference) {
            display.value = display.value.copy(themePreference = preference)
        }
        override suspend fun setDynamicColor(enabled: Boolean) {
            display.value = display.value.copy(dynamicColor = enabled)
        }
    }

    private class FakeRolloverTaskRepo(initial: List<Task>) : TaskRepository {
        private val store = MutableStateFlow(initial.associateBy { it.id })
        override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
            store.map { it.values.filter { t -> t.activeMonth == activeMonth && t.status != TaskStatus.MIGRATED } }
        override suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task> =
            store.value.values.filter { it.activeMonth == activeMonth && it.status != TaskStatus.MIGRATED }
        override suspend fun getTaskById(id: String): Task? = store.value[id]
        override suspend fun upsertTask(task: Task) { store.value = store.value + (task.id to task) }
        override suspend fun deleteTask(id: String) { store.value = store.value - id }
        override suspend fun applyRollover(updatedClosingTasks: List<Task>, insertedTargetTasks: List<Task>) {
            val next = store.value.toMutableMap()
            updatedClosingTasks.forEach { next[it.id] = it }
            insertedTargetTasks.forEach { next[it.id] = it }
            store.value = next
        }
        override fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>> =
            store.map { it.values.filter { t -> t.activeMonth.isBefore(beforeMonth) } }
        override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
            store.map { it.values.filter { t -> t.activeMonth == yearMonth } }
        override fun observeTotalTaskCount(): Flow<Int> = store.map { it.size }
        override fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int> =
            store.map { map ->
                map.values.filter { it.activeMonth.isBefore(beforeMonth) }.map { it.activeMonth }.distinct().size
            }
    }
}
