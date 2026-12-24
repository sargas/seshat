package net.neoturbine.seshat.presentation.rollover

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeRolloverDraftRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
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

    private class FakeConnectivityRepository(
        val isOffline: MutableStateFlow<Boolean> = MutableStateFlow(false),
    ) : ConnectivityRepository {
        override fun observeIsOffline(): Flow<Boolean> = isOffline

        override fun isCurrentlyOffline(): Boolean = isOffline.value
    }

    private fun onlineConnectivity() = FakeConnectivityRepository()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `rollover completion clears stale items and buffers effect until collector resumes`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val task =
                Task(
                    id = "t-bg-1",
                    title = "Finish review",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 20),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task))
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 1))
            val queueUseCase = BuildRolloverQueueUseCase()
            val connectivity = onlineConnectivity()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    idGenerator = { _, _ -> "carried-bg-1" },
                )
            val vm =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
                )
            advanceUntilIdle()

            // Commit without an active effects collector (simulating background/rotation mid-commit)
            vm.onIntent(MonthlyReflectionIntent.SelectChoice("t-bg-1", RolloverDraftChoice.MARK_DONE))
            vm.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()

            assertTrue(
                vm.uiState.value.items
                    .isEmpty(),
            )
            assertEquals(dec, vm.uiState.value.closingYearMonth)
            assertFalse(vm.uiState.value.isCommitting)

            // Once UI resumes collecting, buffered completion effect is delivered
            val effects = mutableListOf<MonthlyReflectionEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.effects.collect { effects += it }
            }
            advanceUntilIdle()

            assertEquals(listOf(MonthlyReflectionEffect.RolloverCompleted(dec)), effects)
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

            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task1, task2, decCapture))
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 1))
            val queueUseCase = BuildRolloverQueueUseCase()
            var nextId = 1
            val connectivity = onlineConnectivity()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    idGenerator = { _, _ -> "carried-${nextId++}" },
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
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
            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.EDIT_AND_CARRY))
            viewModel.onIntent(MonthlyReflectionIntent.UpdateEditedTitle("t-1", "   "))
            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-2", RolloverDraftChoice.MARK_DONE))
            assertFalse(viewModel.uiState.value.canCommit)

            // Enter valid edited title and update target date -> commit enables
            val updatedDate = LocalDate.of(2026, 12, 28)
            viewModel.onIntent(MonthlyReflectionIntent.UpdateEditedTitle("t-1", "Book AWS SAA exam slot"))
            viewModel.onIntent(MonthlyReflectionIntent.UpdateEditedTargetDate("t-1", updatedDate))
            val ready = viewModel.uiState.value
            assertTrue(ready.canCommit)

            // Commit rollover atomically
            viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()

            assertEquals(dec, repo.currentMonth)
            assertEquals(listOf(MonthlyReflectionEffect.RolloverCompleted(dec)), effects)
            val decTasks = repo.allTasksFor(dec)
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
                FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task)).apply {
                    failNextCommit = true
                }
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 1))
            val queueUseCase = BuildRolloverQueueUseCase()
            val connectivity = onlineConnectivity()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )
            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
                )
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.MARK_DONE))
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
                FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task)).apply {
                    failNextLoad = true
                }
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 1))
            val queueUseCase = BuildRolloverQueueUseCase()
            val connectivity = onlineConnectivity()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )
            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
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

            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = tasks)
            val clock = FakeClockProvider(today)
            val queueUseCase = BuildRolloverQueueUseCase()
            val connectivity = onlineConnectivity()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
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
            val repo = FakeTaskRepository(initialMonth = nov)
            val clock = FakeClockProvider(LocalDate.of(2026, 11, 28))
            val queueUseCase = BuildRolloverQueueUseCase()
            val connectivity = onlineConnectivity()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
                )
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertFalse(viewModel.uiState.value.canCommit)
        }

    @Test
    fun `quietly saves choices edited titles and cleared target dates then restores and clears on commit`() =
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
                    targetDate = LocalDate.of(2026, 12, 18),
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val task2 =
                Task(
                    id = "t-2",
                    title = "Wash winter coat",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 18),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(200L),
                )
            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task1, task2))
            val draftRepo = FakeRolloverDraftRepository()
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 1))
            val queueUseCase = BuildRolloverQueueUseCase()
            val connectivity = onlineConnectivity()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            // First session: select Edit & Carry, clear target date, type edited title, flush immediately
            val firstVm =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = draftRepo,
                )
            advanceUntilIdle()

            firstVm.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.EDIT_AND_CARRY))
            firstVm.onIntent(MonthlyReflectionIntent.UpdateEditedTargetDate("t-1", null))
            firstVm.onIntent(MonthlyReflectionIntent.UpdateEditedTitle("t-1", "Book AWS exam"))
            firstVm.onIntent(MonthlyReflectionIntent.FlushDraft)
            advanceUntilIdle()

            assertEquals(1, draftRepo.currentDraft.entries.size)
            assertEquals(
                RolloverDecision.EditAndCarryOver(newTitle = "Book AWS exam", targetDate = null),
                draftRepo.currentDraft.entries.getValue("t-1"),
            )

            // Reopen fresh ViewModel -> restores choice, edited title, and explicitly cleared null target date
            val resumedVm =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = draftRepo,
                )
            advanceUntilIdle()

            val restoredItem =
                resumedVm.uiState.value.items
                    .first { it.task.id == "t-1" }
            assertEquals(RolloverDraftChoice.EDIT_AND_CARRY, restoredItem.selectedChoice)
            assertEquals("Book AWS exam", restoredItem.editedTitle)
            assertNull(restoredItem.editedTargetDate)
            assertNull(
                resumedVm.uiState.value.items
                    .first { it.task.id == "t-2" }
                    .selectedChoice,
            )

            // Complete remaining item and commit -> local draft clears cleanly
            resumedVm.onIntent(MonthlyReflectionIntent.SelectChoice("t-2", RolloverDraftChoice.MARK_DONE))
            resumedVm.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()

            assertEquals(dec, repo.currentMonth)
            assertTrue(draftRepo.currentDraft.isEmpty)
        }

    @Test
    fun `keeps saved draft choices across month boundaries for still-open tasks and prunes resolved ones`() =
        runTest(testDispatcher) {
            val mar = YearMonth.of(2026, 3)
            val apr = YearMonth.of(2026, 4)
            val stillOpenMar =
                Task(
                    id = "mar-open",
                    title = "Schedule eye exam",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 3, 10),
                    activeMonth = mar,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val resolvedMar =
                Task(
                    id = "mar-done",
                    title = "Done on Feed",
                    status = TaskStatus.DONE,
                    loggedDate = LocalDate.of(2026, 3, 12),
                    activeMonth = mar,
                    resolvedAt = Instant.ofEpochMilli(150L),
                    createdAt = Instant.ofEpochMilli(110L),
                )
            val newOpenApr =
                Task(
                    id = "apr-open",
                    title = "File state return",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 4, 8),
                    activeMonth = apr,
                    createdAt = Instant.ofEpochMilli(200L),
                )
            val repo =
                FakeTaskRepository(
                    initialMonth = mar,
                    initialTasks = listOf(stillOpenMar, resolvedMar, newOpenApr),
                )
            val draftRepo =
                FakeRolloverDraftRepository(
                    initialDraft =
                        RolloverDraft(
                            mapOf(
                                "mar-open" to RolloverDecision.CarryOver,
                                "mar-done" to RolloverDecision.CrossOut,
                            ),
                        ),
                )
            // Clock has now moved to May (started draft in April, reopened in May)
            val clock = FakeClockProvider(LocalDate.of(2026, 5, 2))
            val queueUseCase = BuildRolloverQueueUseCase()
            val connectivity = onlineConnectivity()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = draftRepo,
                )
            advanceUntilIdle()

            val itemsById =
                viewModel.uiState.value.items
                    .associateBy { it.task.id }
            assertEquals(setOf("mar-open", "apr-open"), itemsById.keys)
            assertEquals(RolloverDraftChoice.CARRY_OVER, itemsById.getValue("mar-open").selectedChoice)
            assertNull(itemsById.getValue("apr-open").selectedChoice)
            // Resolved March task pruned from persisted draft
            assertEquals(setOf("mar-open"), draftRepo.currentDraft.entries.keys)
        }

    @Test
    fun `auto-refreshes queue and preserves draft choices when late-synced task arrives before commit`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val task1 =
                Task(
                    id = "t-1",
                    title = "Organize tax folder",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 5),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task1))
            val draftRepo = FakeRolloverDraftRepository()
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 2))
            val queueUseCase = BuildRolloverQueueUseCase()
            val connectivity = onlineConnectivity()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = draftRepo,
                )
            val effects = mutableListOf<MonthlyReflectionEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            // Decide t-1 with Edit & Carry
            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.EDIT_AND_CARRY))
            viewModel.onIntent(MonthlyReflectionIntent.UpdateEditedTitle("t-1", "Scan W-2 and 1099s"))
            advanceUntilIdle()

            // Offline device reconnects and syncs an older November task right before user taps Commit
            val lateSynced =
                Task(
                    id = "t-late",
                    title = "Mail spare key",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 20),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(200L),
                )
            repo.createTask(lateSynced)

            viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()

            val refreshed = viewModel.uiState.value
            assertFalse(refreshed.isCommitting)
            assertNull(refreshed.error)
            assertTrue(refreshed.hasNewSyncedTasks)
            assertFalse(refreshed.canCommit)
            assertEquals(listOf("t-1", "t-late"), refreshed.items.map { it.task.id })
            // Existing draft choice & edited title preserved
            val preserved = refreshed.items.first { it.task.id == "t-1" }
            assertEquals(RolloverDraftChoice.EDIT_AND_CARRY, preserved.selectedChoice)
            assertEquals("Scan W-2 and 1099s", preserved.editedTitle)
            assertNull(refreshed.items.first { it.task.id == "t-late" }.selectedChoice)
            assertEquals(nov, repo.currentMonth)

            // Deciding the late-synced task auto-clears the calm notice and enables commit
            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-late", RolloverDraftChoice.CROSS_OUT))
            assertFalse(viewModel.uiState.value.hasNewSyncedTasks)
            assertTrue(viewModel.uiState.value.canCommit)

            viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()

            assertEquals(dec, repo.currentMonth)
            assertTrue(draftRepo.currentDraft.isEmpty)
            assertEquals(listOf(MonthlyReflectionEffect.RolloverCompleted(dec)), effects)
        }

    @Test
    fun `clears obsolete draft and transitions cleanly when another device already committed rollover`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val task =
                Task(
                    id = "t-1",
                    title = "Call insurer",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 10),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task))
            val draftRepo = FakeRolloverDraftRepository()
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 2))
            val queueUseCase = BuildRolloverQueueUseCase()
            val connectivity = onlineConnectivity()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = draftRepo,
                )
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.MARK_DONE))
            advanceUntilIdle()
            assertFalse(draftRepo.currentDraft.isEmpty)

            // Another device finishes December rollover
            repo.setActiveMonth(dec)

            viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertTrue(
                viewModel.uiState.value.items
                    .isEmpty(),
            )
            assertNull(viewModel.uiState.value.error)
            assertTrue(draftRepo.currentDraft.isEmpty)
        }

    @Test
    fun `enters LATE_SYNCED_RECOVERY mode when active month is current but prior open tasks exist`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val lateTask =
                Task(
                    id = "late-nov-1",
                    title = "Synced from offline tablet",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 29),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo = FakeTaskRepository(initialMonth = dec, initialTasks = listOf(lateTask))
            repo.lastDailyReflectionDate.value = LocalDate.of(2026, 12, 1)
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 4))
            val connectivity = onlineConnectivity()
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )
            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
                )
            val effects = mutableListOf<MonthlyReflectionEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            val loaded = viewModel.uiState.value
            assertEquals(RolloverMode.LATE_SYNCED_RECOVERY, loaded.mode)
            assertTrue(loaded.isRolloverEligible)
            assertEquals(listOf("late-nov-1"), loaded.items.map { it.task.id })

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("late-nov-1", RolloverDraftChoice.CARRY_OVER))
            viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()

            assertEquals(
                listOf(MonthlyReflectionEffect.RolloverCompleted(dec, RolloverMode.LATE_SYNCED_RECOVERY)),
                effects,
            )
            assertEquals(dec, repo.currentMonth)
            assertEquals(LocalDate.of(2026, 12, 1), repo.lastDailyReflectionDateValue)
            assertEquals(TaskStatus.MIGRATED, repo.getTaskById("late-nov-1")!!.status)
        }

    @Test
    fun `disables commit while offline, preserves draft choices, and refreshes on reconnect`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val task1 =
                Task(
                    id = "t-1",
                    title = "Initial task",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 10),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task1))
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 2))
            val connectivity = FakeConnectivityRepository(MutableStateFlow(true))
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )
            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
                )
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.MARK_DONE))
            assertTrue(viewModel.uiState.value.isOffline)
            assertFalse(viewModel.uiState.value.canCommit)

            // Reconnect with a newly synced task on server -> auto-refreshes while preserving t-1 choice
            repo.createTask(
                Task(
                    id = "t-2",
                    title = "Synced on reconnect",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 20),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(200L),
                ),
            )
            connectivity.isOffline.value = false
            advanceUntilIdle()

            val reconnected = viewModel.uiState.value
            assertFalse(reconnected.isOffline)
            assertEquals(listOf("t-1", "t-2"), reconnected.items.map { it.task.id })
            assertEquals(
                RolloverDraftChoice.MARK_DONE,
                reconnected.items.first { it.task.id == "t-1" }.selectedChoice,
            )
            assertFalse(reconnected.canCommit)

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-2", RolloverDraftChoice.CROSS_OUT))
            assertTrue(viewModel.uiState.value.canCommit)
        }

    @Test
    fun `RefreshClock updates targetYearMonth across month boundary while preserving draft choices`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val jan = YearMonth.of(2027, 1)
            val novTask =
                Task(
                    id = "nov-1",
                    title = "November item",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 12),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val decTask =
                Task(
                    id = "dec-1",
                    title = "December item",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 12, 15),
                    activeMonth = dec,
                    createdAt = Instant.ofEpochMilli(200L),
                )
            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(novTask, decTask))
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 31))
            val connectivity = onlineConnectivity()
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )
            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
                )
            advanceUntilIdle()

            assertEquals(dec, viewModel.uiState.value.targetYearMonth)
            assertEquals(
                listOf("nov-1"),
                viewModel.uiState.value.items
                    .map { it.task.id },
            )
            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("nov-1", RolloverDraftChoice.CARRY_OVER))

            // Clock crosses midnight into January -> ON_RESUME dispatches RefreshClock
            clock.jumpTo(LocalDate.of(2027, 1, 1))
            viewModel.onIntent(MonthlyReflectionIntent.RefreshClock)
            advanceUntilIdle()

            val refreshed = viewModel.uiState.value
            assertEquals(jan, refreshed.targetYearMonth)
            assertEquals(listOf("nov-1", "dec-1"), refreshed.items.map { it.task.id })
            assertEquals(
                RolloverDraftChoice.CARRY_OVER,
                refreshed.items.first { it.task.id == "nov-1" }.selectedChoice,
            )
            assertNull(refreshed.items.first { it.task.id == "dec-1" }.selectedChoice)
        }

    @Test
    fun `external rollover completion via meta stream clears draft marks ineligible and emits effect once`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val task =
                Task(
                    id = "t-1",
                    title = "Call insurer",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 10),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task))
            val draftRepo = FakeRolloverDraftRepository()
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 2))
            val connectivity = onlineConnectivity()
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = draftRepo,
                )
            val effects = mutableListOf<MonthlyReflectionEffect>()
            val collector =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.effects.collect { effects += it }
                }
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.MARK_DONE))
            advanceUntilIdle()
            assertFalse(draftRepo.currentDraft.isEmpty)

            // Another device finishes December rollover while this screen is open
            repo.setActiveMonth(dec)
            advanceUntilIdle()
            // Re-emitting meta should not fire the effect a second time
            repo.setActiveMonth(YearMonth.of(2027, 1))
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertTrue(
                viewModel.uiState.value.items
                    .isEmpty(),
            )
            assertTrue(draftRepo.currentDraft.isEmpty)
            assertEquals(
                listOf(MonthlyReflectionEffect.AlreadyCompletedExternally(RolloverMode.MONTHLY_ADVANCE)),
                effects,
            )
            collector.cancel()
        }

    @Test
    fun `external completion of late-synced recovery tasks clears draft and emits AlreadyCompletedExternally once`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val lateTask =
                Task(
                    id = "late-nov-1",
                    title = "Synced from offline tablet",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 29),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo = FakeTaskRepository(initialMonth = dec, initialTasks = listOf(lateTask))
            val draftRepo = FakeRolloverDraftRepository()
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 4))
            val connectivity = onlineConnectivity()
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = draftRepo,
                )
            val effects = mutableListOf<MonthlyReflectionEffect>()
            val collector =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.effects.collect { effects += it }
                }
            advanceUntilIdle()

            assertEquals(RolloverMode.LATE_SYNCED_RECOVERY, viewModel.uiState.value.mode)
            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("late-nov-1", RolloverDraftChoice.CARRY_OVER))
            advanceUntilIdle()
            assertFalse(draftRepo.currentDraft.isEmpty)

            // Another device resolves the late-synced task
            repo.updateTask(
                existing = lateTask,
                updated = lateTask.copy(status = TaskStatus.DONE, resolvedAt = Instant.ofEpochMilli(200L)),
            )
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertTrue(
                viewModel.uiState.value.items
                    .isEmpty(),
            )
            assertTrue(draftRepo.currentDraft.isEmpty)
            assertEquals(
                listOf(MonthlyReflectionEffect.AlreadyCompletedExternally(RolloverMode.LATE_SYNCED_RECOVERY)),
                effects,
            )
            collector.cancel()
        }

    @Test
    fun `opening MonthlyReflectionViewModel when already up to date keeps fallback state without effect`() =
        runTest(testDispatcher) {
            val dec = YearMonth.of(2026, 12)
            val repo = FakeTaskRepository(initialMonth = dec, initialTasks = emptyList())
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 5))
            val connectivity = onlineConnectivity()
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
                )
            val effects = mutableListOf<MonthlyReflectionEffect>()
            val collector =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.effects.collect { effects += it }
                }
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertTrue(effects.isEmpty())
            collector.cancel()
        }

    @Test
    fun `recovery open tasks stream error does not crash MonthlyReflectionViewModel`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val lateTask =
                Task(
                    id = "late-nov-1",
                    title = "Synced from offline tablet",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 29),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo =
                FakeTaskRepository(initialMonth = dec, initialTasks = listOf(lateTask)).apply {
                    failNextPriorOpenTasksStream = true
                }
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 4))
            val connectivity = onlineConnectivity()
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
                )
            advanceUntilIdle()

            assertEquals(RolloverMode.LATE_SYNCED_RECOVERY, viewModel.uiState.value.mode)
            assertEquals(1, viewModel.uiState.value.items.size)
        }

    @Test
    fun `meta observer restarts on RetryLoad after transient stream error and detects external completion`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val task =
                Task(
                    id = "t-1",
                    title = "Call insurer",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 10),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo =
                FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task)).apply {
                    failNextMetaStream = true
                }
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 2))
            val connectivity = onlineConnectivity()
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
                )
            val effects = mutableListOf<MonthlyReflectionEffect>()
            val collector =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.effects.collect { effects += it }
                }
            advanceUntilIdle()

            // Initial shared meta stream failed on failNextMetaStream; RetryLoad re-attaches it
            assertEquals(RolloverError.LOAD_FAILED, viewModel.uiState.value.error)
            viewModel.onIntent(MonthlyReflectionIntent.RetryLoad)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isRolloverEligible)

            repo.setActiveMonth(dec)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertEquals(
                listOf(MonthlyReflectionEffect.AlreadyCompletedExternally(RolloverMode.MONTHLY_ADVANCE)),
                effects,
            )
            collector.cancel()
        }

    @Test
    fun `recovery external completion emitted while commit fails still triggers AlreadyCompletedExternally`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val lateTask =
                Task(
                    id = "late-nov-1",
                    title = "Synced from offline tablet",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 29),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo = FakeTaskRepository(initialMonth = dec, initialTasks = listOf(lateTask))
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 4))
            val connectivity = onlineConnectivity()
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            // Custom repo wrapper that resolves the late task DURING applyRollover before failing commit
            val racingRepo =
                object : net.neoturbine.seshat.domain.port.TaskRepository by repo {
                    override suspend fun applyRollover(
                        targetMonth: YearMonth,
                        updatedClosingTasks: List<Task>,
                        insertedTargetTasks: List<Task>,
                        dailyReflectionDate: LocalDate?,
                        advanceActiveMonth: Boolean,
                    ): net.neoturbine.seshat.domain.model.RolloverCommitResult {
                        repo.updateTask(
                            existing = lateTask,
                            updated = lateTask.copy(status = TaskStatus.DONE, resolvedAt = Instant.ofEpochMilli(300L)),
                        )
                        kotlinx.coroutines.yield()
                        throw java.io.IOException("Simulated commit failure after external resolution")
                    }
                }
            val racingExecute =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = racingRepo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = racingRepo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = racingExecute,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
                )
            val effects = mutableListOf<MonthlyReflectionEffect>()
            val collector =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.effects.collect { effects += it }
                }
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("late-nov-1", RolloverDraftChoice.MARK_DONE))
            viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertTrue(
                viewModel.uiState.value.items
                    .isEmpty(),
            )
            assertEquals(
                listOf(MonthlyReflectionEffect.AlreadyCompletedExternally(RolloverMode.LATE_SYNCED_RECOVERY)),
                effects,
            )
            collector.cancel()
        }

    @Test
    fun `reuses a single metadata subscription across initial load, reconnect, and clock refresh`() =
        runTest(testDispatcher) {
            val nov = YearMonth.of(2026, 11)
            val task =
                Task(
                    id = "nov-1",
                    title = "Review subscriptions",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 10),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L),
                )
            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task))
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 31))
            val connectivity = FakeConnectivityRepository(MutableStateFlow(true))
            val queueUseCase = BuildRolloverQueueUseCase()
            val executeUseCase =
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )

            val viewModel =
                MonthlyReflectionViewModel(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    rolloverDraftRepository = FakeRolloverDraftRepository(),
                )
            advanceUntilIdle()
            assertEquals(1, repo.metaSubscriptionCount)

            // Reconnect refresh reuses the existing metadata subscription
            connectivity.isOffline.value = false
            advanceUntilIdle()
            assertEquals(1, repo.metaSubscriptionCount)

            // Month-boundary clock refresh also reuses the existing metadata subscription
            clock.jumpTo(LocalDate.of(2027, 1, 1))
            viewModel.onIntent(MonthlyReflectionIntent.RefreshClock)
            advanceUntilIdle()
            assertEquals(YearMonth.of(2027, 1), viewModel.uiState.value.targetYearMonth)
            assertEquals(1, repo.metaSubscriptionCount)
        }
}
