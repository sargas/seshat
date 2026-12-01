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
    fun `gates commit until all prior-month open items have valid decisions and excludes current-month captures`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val task1 =
                Task(
                    id = "t-1",
                    title = "Renew AWS certs",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 2),
                    activeMonth = nov,
                    targetDate = LocalDate.of(2026, 12, 18), // upcoming -> kept as default
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val task2 =
                Task(
                    id = "t-2",
                    title = "Wash winter coat",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 18),
                    activeMonth = nov,
                    targetDate = LocalDate.of(2026, 11, 25), // past -> defaults to null
                    createdAt = Instant.ofEpochMilli(200L),
                )
            val decCapture =
                Task(
                    id = "t-dec-new",
                    title = "Already captured in December",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 12, 1),
                    activeMonth = dec,
                    createdAt = Instant.ofEpochMilli(300L),
                )

            val repo = FakeRolloverTaskRepo(initialMonth = nov, initial = listOf(task1, task2, decCapture))
            val clock = FakeRolloverClock(LocalDate.of(2026, 12, 1))
            val queueUseCase = BuildRolloverQueueUseCase()
            var nextId = 1
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    idGenerator = { "carried-${nextId++}" },
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                )

            val effects = mutableListOf<MonthlyReflectionEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            val initial = viewModel.uiState.value
            assertTrue(initial.isRolloverEligible)
            // Dec 1 capture is NOT in the triage list
            assertEquals(listOf("t-1", "t-2"), initial.items.map { it.task.id })
            assertFalse(initial.canCommit)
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

            assertEquals(dec, repo.currentMonth)
            assertEquals(listOf(MonthlyReflectionEffect.RolloverCompleted(dec)), effects)
            val decTasks = repo.getActiveMonthTasks(dec)
            assertEquals(2, decTasks.size)
            val carried = decTasks.first { it.originTaskId == "t-1" }
            assertEquals("Book AWS SAA exam slot", carried.title)
            assertEquals(updatedDate, carried.targetDate)
            assertEquals(0, decTasks.first { it.id == "t-dec-new" }.carryoverCount)
        }

    @Test
    fun `resets isCommitting and exposes retryable COMMIT_FAILED error if rollover transaction throws`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val task =
                Task(
                    id = "t-1",
                    title = "Pay property tax",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 10),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo =
                FakeRolloverTaskRepo(initialMonth = nov, initial = listOf(task)).apply {
                    failNextCommit = true
                }
            val clock = FakeRolloverClock(LocalDate.of(2026, 12, 1))
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                )
            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                )
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverChoice.MARK_DONE))
            viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()

            // Spinner must reset and decisions must remain intact for retry
            val failed = viewModel.uiState.value
            assertFalse(failed.isCommitting)
            assertEquals(RolloverError.COMMIT_FAILED, failed.error)
            assertTrue(failed.canCommit)
            assertEquals(nov, repo.currentMonth)

            // Dismiss error banner and retry -> succeeds
            viewModel.onIntent(MonthlyReflectionIntent.DismissError)
            assertNull(viewModel.uiState.value.error)

            viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.error)
            assertEquals(dec, repo.currentMonth)
        }

    @Test
    fun `recovers cleanly from load failure via RetryLoad intent`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val task =
                Task(
                    id = "t-1",
                    title = "Retryable item",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 10),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo =
                FakeRolloverTaskRepo(initialMonth = nov, initial = listOf(task)).apply {
                    failNextLoad = true
                }
            val clock = FakeRolloverClock(LocalDate.of(2026, 12, 1))
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                )
            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                )
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isLoading)
            assertEquals(RolloverError.LOAD_FAILED, viewModel.uiState.value.error)

            viewModel.onIntent(MonthlyReflectionIntent.RetryLoad)
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.error)
            assertEquals(1, viewModel.uiState.value.items.size)
        }

    @Test
    fun `defaults edited target date to existing date when today or future and null when past`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val today = LocalDate.of(2026, 12, 3)
            val tasks =
                listOf(
                    Task(
                        id = "t-past",
                        title = "Past due",
                        status = TaskStatus.OPEN,
                        loggedDate = LocalDate.of(2026, 11, 2),
                        activeMonth = nov,
                        targetDate = LocalDate.of(2026, 12, 2),
                        createdAt = Instant.ofEpochMilli(100L),
                    ),
                    Task(
                        id = "t-today",
                        title = "Due today",
                        status = TaskStatus.OPEN,
                        loggedDate = LocalDate.of(2026, 11, 5),
                        activeMonth = nov,
                        targetDate = today,
                        createdAt = Instant.ofEpochMilli(200L),
                    ),
                    Task(
                        id = "t-future",
                        title = "Due later",
                        status = TaskStatus.OPEN,
                        loggedDate = LocalDate.of(2026, 11, 8),
                        activeMonth = nov,
                        targetDate = LocalDate.of(2026, 12, 20),
                        createdAt = Instant.ofEpochMilli(300L),
                    ),
                )

            val repo = FakeRolloverTaskRepo(initialMonth = nov, initial = tasks)
            val clock = FakeRolloverClock(today)
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                )
            advanceUntilIdle()

            val itemsById =
                viewModel.uiState.value.items
                    .associateBy { it.task.id }
            assertNull(itemsById.getValue("t-past").editedTargetDate)
            assertEquals(today, itemsById.getValue("t-today").editedTargetDate)
            assertEquals(LocalDate.of(2026, 12, 20), itemsById.getValue("t-future").editedTargetDate)
        }

    @Test
    fun `disables rollover when current calendar month has not advanced`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val repo = FakeRolloverTaskRepo(initialMonth = nov, initial = emptyList())
            val clock = FakeRolloverClock(LocalDate.of(2026, 11, 28))
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                )
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertFalse(viewModel.uiState.value.canCommit)
        }

    private class FakeRolloverClock(
        private val today: LocalDate,
    ) : ClockProvider {
        override fun today(): LocalDate = today

        override fun currentYearMonth(): YearMonth = YearMonth.from(today)

        override fun now(): Instant = Instant.parse("2026-12-01T12:00:00Z")
    }

    private class FakeRolloverTaskRepo(
        initialMonth: YearMonth,
        initial: List<Task>,
    ) : TaskRepository {
        private val activeMonthFlow = MutableStateFlow(initialMonth)
        private val lastDailyReflectionDateFlow = MutableStateFlow<LocalDate?>(null)
        private val store = MutableStateFlow(initial.associateBy { it.id })
        var failNextLoad: Boolean = false
        var failNextCommit: Boolean = false
        val currentMonth: YearMonth get() = activeMonthFlow.value

        override fun observeActiveYearMonth(): Flow<YearMonth> = activeMonthFlow

        override fun observeLastDailyReflectionDate(): Flow<LocalDate?> = lastDailyReflectionDateFlow

        override suspend fun setLastDailyReflectionDate(date: LocalDate?) {
            lastDailyReflectionDateFlow.value = date
        }

        override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
            store.map {
                it.values.filter { t ->
                    !t.activeMonth.isBefore(activeMonth) && t.status != TaskStatus.MIGRATED
                }
            }

        override suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task> =
            store.value.values.filter { !it.activeMonth.isBefore(activeMonth) && it.status != TaskStatus.MIGRATED }

        override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> {
            if (failNextLoad) {
                failNextLoad = false
                throw IllegalStateException("Simulated load error")
            }
            return store.value.values.filter { it.activeMonth.isBefore(beforeMonth) && it.status == TaskStatus.OPEN }
        }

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
            if (failNextCommit) {
                failNextCommit = false
                throw IllegalStateException("Simulated transaction error")
            }
            val next = store.value.toMutableMap()
            updatedClosingTasks.forEach { next[it.id] = it }
            insertedTargetTasks.forEach { next[it.id] = it }
            store.value = next
            activeMonthFlow.value = targetMonth
            lastDailyReflectionDateFlow.value = dailyReflectionDate
        }

        override fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>> =
            store.map { it.values.filter { t -> t.activeMonth.isBefore(beforeMonth) } }

        override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
            store.map { it.values.filter { t -> t.activeMonth == yearMonth } }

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
