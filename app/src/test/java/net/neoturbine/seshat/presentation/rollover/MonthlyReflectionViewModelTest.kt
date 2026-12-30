package net.neoturbine.seshat.presentation.rollover

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import net.neoturbine.seshat.domain.model.RolloverCommitResult
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.port.UserDraftsRepository
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeConnectivityRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.FakeUserDraftsRepository
import net.neoturbine.seshat.testutil.MainDispatcherRule
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class MonthlyReflectionViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val testDispatcher get() = mainDispatcherRule.testDispatcher
    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)

    private fun createViewModel(
        repo: TaskRepository,
        today: LocalDate = LocalDate.of(2026, 12, 1),
        clock: FakeClockProvider = FakeClockProvider(today),
        connectivity: ConnectivityRepository = FakeConnectivityRepository(),
        draftRepo: UserDraftsRepository = FakeUserDraftsRepository(),
        idGenerator: ((String, YearMonth) -> String)? = null,
    ): MonthlyReflectionViewModel {
        val queueUseCase = BuildRolloverQueueUseCase()
        val executeUseCase =
            if (idGenerator != null) {
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                    idGenerator = idGenerator,
                )
            } else {
                ExecuteMonthlyReflectionUseCase(
                    taskRepository = repo,
                    buildRolloverQueueUseCase = queueUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivity,
                )
            }
        return MonthlyReflectionViewModel(
            taskRepository = repo,
            buildRolloverQueueUseCase = queueUseCase,
            executeMonthlyReflectionUseCase = executeUseCase,
            clockProvider = clock,
            connectivityRepository = connectivity,
            userDraftsRepository = draftRepo,
        )
    }

    private fun TestScope.collectEffects(vm: MonthlyReflectionViewModel): MutableList<MonthlyReflectionEffect> =
        mutableListOf<MonthlyReflectionEffect>().also { effects ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.effects.collect { effects += it }
            }
        }

    private fun TestScope.assertLoadFailureRecoversOnRetry(
        failOp: FakeTaskRepository.Op,
        initialTasks: List<Task>,
        today: LocalDate = LocalDate.of(2026, 12, 1),
    ): Pair<FakeTaskRepository, MonthlyReflectionViewModel> {
        val repo = FakeTaskRepository(initialMonth = nov, initialTasks = initialTasks).apply { failNext(failOp) }
        val viewModel = createViewModel(repo = repo, today = today)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(RolloverError.LOAD_FAILED, viewModel.uiState.value.error)

        viewModel.onIntent(MonthlyReflectionIntent.RetryLoad)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.error)
        assertTrue(viewModel.uiState.value.isRolloverEligible)
        assertEquals(initialTasks.size, viewModel.uiState.value.items.size)
        return repo to viewModel
    }

    @Test
    fun `rollover completion clears stale items and buffers effect until collector resumes`() =
        runTest(testDispatcher) {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks = listOf(testTask(id = "t-bg-1", title = "Finish review")),
                )
            val vm = createViewModel(repo = repo, idGenerator = { _, _ -> "carried-bg-1" })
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
            val effects = collectEffects(vm)
            advanceUntilIdle()

            assertEquals(listOf(MonthlyReflectionEffect.RolloverCompleted(dec)), effects)
        }

    @Test
    fun `gates commit until all prior-month open items have valid decisions and excludes current-month captures`() =
        runTest(testDispatcher) {
            val tasks =
                listOf(
                    testTask(
                        id = "t-1",
                        title = "Renew AWS certs",
                        loggedDate = LocalDate.of(2026, 11, 2),
                        targetDate = LocalDate.of(2026, 12, 18), // upcoming -> kept as default
                    ),
                    testTask(
                        id = "t-2",
                        title = "Wash winter coat",
                        loggedDate = LocalDate.of(2026, 11, 18),
                        targetDate = LocalDate.of(2026, 11, 25), // past -> defaults to null
                        createdAt = Instant.ofEpochMilli(200L),
                    ),
                    testTask(
                        id = "t-dec-new",
                        title = "Already captured in December",
                        loggedDate = LocalDate.of(2026, 12, 1),
                        createdAt = Instant.ofEpochMilli(300L),
                    ),
                )
            val repo = FakeTaskRepository(initialMonth = nov, initialTasks = tasks)
            var nextId = 1
            val viewModel = createViewModel(repo = repo, idGenerator = { _, _ -> "carried-${nextId++}" })
            val effects = collectEffects(viewModel)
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
            assertTrue(viewModel.uiState.value.canCommit)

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
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-1",
                                title = "Pay property tax",
                                loggedDate = LocalDate.of(2026, 11, 10),
                            ),
                        ),
                ).apply { failNext(FakeTaskRepository.Op.COMMIT_ROLLOVER) }
            val viewModel = createViewModel(repo = repo)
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
            assertLoadFailureRecoversOnRetry(
                failOp = FakeTaskRepository.Op.LOAD_OPEN_BEFORE_MONTH,
                initialTasks =
                    listOf(
                        testTask(
                            id = "t-1",
                            title = "Retryable item",
                            loggedDate = LocalDate.of(2026, 11, 10),
                        ),
                    ),
            )
        }

    @Test
    fun `disables rollover and emits no effects when current calendar month is already up to date`() =
        runTest(testDispatcher) {
            val viewModel =
                createViewModel(
                    repo = FakeTaskRepository(initialMonth = nov),
                    today = LocalDate.of(2026, 11, 28),
                )
            val effects = collectEffects(viewModel)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertFalse(viewModel.uiState.value.canCommit)
            assertTrue(effects.isEmpty())
        }

    @Test
    fun `quietly saves choices edited titles and cleared target dates then restores and clears on commit`() =
        runTest(testDispatcher) {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-1",
                                title = "Renew AWS certs",
                                loggedDate = LocalDate.of(2026, 11, 2),
                                targetDate = LocalDate.of(2026, 12, 18),
                            ),
                            testTask(
                                id = "t-2",
                                title = "Wash winter coat",
                                loggedDate = LocalDate.of(2026, 11, 18),
                                createdAt = Instant.ofEpochMilli(200L),
                            ),
                        ),
                )
            val draftRepo = FakeUserDraftsRepository()

            // First session: select Edit & Carry, clear target date, type edited title, flush immediately
            val firstVm = createViewModel(repo = repo, draftRepo = draftRepo)
            advanceUntilIdle()

            firstVm.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.EDIT_AND_CARRY))
            firstVm.onIntent(MonthlyReflectionIntent.UpdateEditedTargetDate("t-1", null))
            firstVm.onIntent(MonthlyReflectionIntent.UpdateEditedTitle("t-1", "Book AWS exam"))
            firstVm.onIntent(MonthlyReflectionIntent.FlushDraft)
            advanceUntilIdle()

            assertEquals(1, draftRepo.currentRolloverDraft.entries.size)
            assertEquals(
                RolloverDecision.EditAndCarryOver(newTitle = "Book AWS exam", targetDate = null),
                draftRepo.currentRolloverDraft.entries.getValue("t-1"),
            )

            // Reopen fresh ViewModel -> restores choice, edited title, and explicitly cleared null target date
            val resumedVm = createViewModel(repo = repo, draftRepo = draftRepo)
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
            assertTrue(draftRepo.currentRolloverDraft.isEmpty)
        }

    @Test
    fun `keeps saved draft choices across month boundaries for still-open tasks and prunes resolved ones`() =
        runTest(testDispatcher) {
            val mar = YearMonth.of(2026, 3)
            val repo =
                FakeTaskRepository(
                    initialMonth = mar,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "mar-open",
                                title = "Schedule eye exam",
                                loggedDate = LocalDate.of(2026, 3, 10),
                            ),
                            testTask(
                                id = "mar-done",
                                title = "Done on Feed",
                                status = TaskStatus.DONE,
                                loggedDate = LocalDate.of(2026, 3, 12),
                                resolvedAt = Instant.ofEpochMilli(150L),
                                createdAt = Instant.ofEpochMilli(110L),
                            ),
                            testTask(
                                id = "apr-open",
                                title = "File state return",
                                loggedDate = LocalDate.of(2026, 4, 8),
                                createdAt = Instant.ofEpochMilli(200L),
                            ),
                        ),
                )
            val draftRepo =
                FakeUserDraftsRepository(
                    initialRolloverDraft =
                        RolloverDraft(
                            mapOf(
                                "mar-open" to RolloverDecision.CarryOver,
                                "mar-done" to RolloverDecision.CrossOut,
                            ),
                        ),
                )
            // Clock has now moved to May (started draft in April, reopened in May)
            val viewModel = createViewModel(repo = repo, today = LocalDate.of(2026, 5, 2), draftRepo = draftRepo)
            advanceUntilIdle()

            val itemsById =
                viewModel.uiState.value.items
                    .associateBy { it.task.id }
            assertEquals(setOf("mar-open", "apr-open"), itemsById.keys)
            assertEquals(RolloverDraftChoice.CARRY_OVER, itemsById.getValue("mar-open").selectedChoice)
            assertNull(itemsById.getValue("apr-open").selectedChoice)
            // Resolved March task pruned from persisted draft
            assertEquals(setOf("mar-open"), draftRepo.currentRolloverDraft.entries.keys)
        }

    @Test
    fun `auto-refreshes queue and preserves draft choices when late-synced task arrives before commit`() =
        runTest(testDispatcher) {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-1",
                                title = "Organize tax folder",
                                loggedDate = LocalDate.of(2026, 11, 5),
                            ),
                        ),
                )
            val draftRepo = FakeUserDraftsRepository()
            val viewModel = createViewModel(repo = repo, today = LocalDate.of(2026, 12, 2), draftRepo = draftRepo)
            val effects = collectEffects(viewModel)
            advanceUntilIdle()

            // Decide t-1 with Edit & Carry
            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.EDIT_AND_CARRY))
            viewModel.onIntent(MonthlyReflectionIntent.UpdateEditedTitle("t-1", "Scan W-2 and 1099s"))
            advanceUntilIdle()

            // Offline device reconnects and syncs an older November task right before user taps Commit
            repo.createTask(testTask(id = "t-late", title = "Mail spare key", createdAt = Instant.ofEpochMilli(200L)))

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
            assertTrue(draftRepo.currentRolloverDraft.isEmpty)
            assertEquals(listOf(MonthlyReflectionEffect.RolloverCompleted(dec)), effects)
        }

    @Test
    fun `clears obsolete draft and transitions cleanly when another device already committed rollover`() =
        runTest(testDispatcher) {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-1",
                                title = "Call insurer",
                                loggedDate = LocalDate.of(2026, 11, 10),
                            ),
                        ),
                )
            val draftRepo = FakeUserDraftsRepository()
            val viewModel = createViewModel(repo = repo, today = LocalDate.of(2026, 12, 2), draftRepo = draftRepo)
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.MARK_DONE))
            advanceUntilIdle()
            assertFalse(draftRepo.currentRolloverDraft.isEmpty)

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
            assertTrue(draftRepo.currentRolloverDraft.isEmpty)
        }

    @Test
    fun `enters LATE_SYNCED_RECOVERY mode when active month is current but prior open tasks exist`() =
        runTest(testDispatcher) {
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "late-nov-1",
                                title = "Synced from offline tablet",
                                loggedDate = LocalDate.of(2026, 11, 29),
                            ),
                        ),
                )
            repo.lastDailyReflectionDate.value = LocalDate.of(2026, 12, 1)
            val viewModel = createViewModel(repo = repo, today = LocalDate.of(2026, 12, 4))
            val effects = collectEffects(viewModel)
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
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-1",
                                title = "Initial task",
                                loggedDate = LocalDate.of(2026, 11, 10),
                            ),
                        ),
                )
            val connectivity = FakeConnectivityRepository(initialOffline = true)
            val viewModel = createViewModel(repo = repo, today = LocalDate.of(2026, 12, 2), connectivity = connectivity)
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.MARK_DONE))
            assertTrue(viewModel.uiState.value.isOffline)
            assertFalse(viewModel.uiState.value.canCommit)

            // Reconnect with a newly synced task on server -> auto-refreshes while preserving t-1 choice
            repo.createTask(testTask(id = "t-2", title = "Synced on reconnect", createdAt = Instant.ofEpochMilli(200L)))
            connectivity.setOffline(false)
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
            val jan = YearMonth.of(2027, 1)
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(id = "nov-1", title = "November item", loggedDate = LocalDate.of(2026, 11, 12)),
                            testTask(
                                id = "dec-1",
                                title = "December item",
                                loggedDate = LocalDate.of(2026, 12, 15),
                                createdAt = Instant.ofEpochMilli(200L),
                            ),
                        ),
                )
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 31))
            val viewModel = createViewModel(repo = repo, clock = clock)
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
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-1",
                                title = "Call insurer",
                                loggedDate = LocalDate.of(2026, 11, 10),
                            ),
                        ),
                )
            val draftRepo = FakeUserDraftsRepository()
            val viewModel = createViewModel(repo = repo, today = LocalDate.of(2026, 12, 2), draftRepo = draftRepo)
            val effects = collectEffects(viewModel)
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.MARK_DONE))
            advanceUntilIdle()
            assertFalse(draftRepo.currentRolloverDraft.isEmpty)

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
            assertTrue(draftRepo.currentRolloverDraft.isEmpty)
            assertEquals(
                listOf(MonthlyReflectionEffect.AlreadyCompletedExternally(RolloverMode.MONTHLY_ADVANCE)),
                effects,
            )
        }

    @Test
    fun `external completion of late-synced recovery tasks clears draft and emits AlreadyCompletedExternally once`() =
        runTest(testDispatcher) {
            val lateTask =
                testTask(
                    id = "late-nov-1",
                    title = "Synced from offline tablet",
                    loggedDate = LocalDate.of(2026, 11, 29),
                )
            val repo = FakeTaskRepository(initialMonth = dec, initialTasks = listOf(lateTask))
            val draftRepo = FakeUserDraftsRepository()
            val viewModel = createViewModel(repo = repo, today = LocalDate.of(2026, 12, 4), draftRepo = draftRepo)
            val effects = collectEffects(viewModel)
            advanceUntilIdle()

            assertEquals(RolloverMode.LATE_SYNCED_RECOVERY, viewModel.uiState.value.mode)
            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("late-nov-1", RolloverDraftChoice.CARRY_OVER))
            advanceUntilIdle()
            assertFalse(draftRepo.currentRolloverDraft.isEmpty)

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
            assertTrue(draftRepo.currentRolloverDraft.isEmpty)
            assertEquals(
                listOf(MonthlyReflectionEffect.AlreadyCompletedExternally(RolloverMode.LATE_SYNCED_RECOVERY)),
                effects,
            )
        }

    @Test
    fun `recovery open tasks stream error does not crash MonthlyReflectionViewModel`() =
        runTest(testDispatcher) {
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "late-nov-1",
                                title = "Synced from offline tablet",
                                loggedDate = LocalDate.of(2026, 11, 29),
                            ),
                        ),
                ).apply { failNext(FakeTaskRepository.Op.PRIOR_OPEN_TASKS_STREAM) }
            val viewModel = createViewModel(repo = repo, today = LocalDate.of(2026, 12, 4))
            advanceUntilIdle()

            assertEquals(RolloverMode.LATE_SYNCED_RECOVERY, viewModel.uiState.value.mode)
            assertEquals(1, viewModel.uiState.value.items.size)
        }

    @Test
    fun `meta observer restarts on RetryLoad after transient stream error and detects external completion`() =
        runTest(testDispatcher) {
            val (repo, viewModel) =
                assertLoadFailureRecoversOnRetry(
                    failOp = FakeTaskRepository.Op.META_STREAM,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "t-1",
                                title = "Call insurer",
                                loggedDate = LocalDate.of(2026, 11, 10),
                            ),
                        ),
                    today = LocalDate.of(2026, 12, 2),
                )
            val effects = collectEffects(viewModel)

            repo.setActiveMonth(dec)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertEquals(
                listOf(MonthlyReflectionEffect.AlreadyCompletedExternally(RolloverMode.MONTHLY_ADVANCE)),
                effects,
            )
        }

    @Test
    fun `recovery external completion emitted while commit fails still triggers AlreadyCompletedExternally`() =
        runTest(testDispatcher) {
            val lateTask =
                testTask(
                    id = "late-nov-1",
                    title = "Synced from offline tablet",
                    loggedDate = LocalDate.of(2026, 11, 29),
                )
            val repo = FakeTaskRepository(initialMonth = dec, initialTasks = listOf(lateTask))

            // Custom repo wrapper that resolves the late task DURING applyRollover before failing commit
            val racingRepo =
                object : TaskRepository by repo {
                    override suspend fun applyRollover(
                        targetMonth: YearMonth,
                        updatedClosingTasks: List<Task>,
                        insertedTargetTasks: List<Task>,
                        dailyReflectionDate: LocalDate?,
                        advanceActiveMonth: Boolean,
                        archivedMonths: Set<YearMonth>,
                    ): RolloverCommitResult {
                        repo.updateTask(
                            existing = lateTask,
                            updated = lateTask.copy(status = TaskStatus.DONE, resolvedAt = Instant.ofEpochMilli(300L)),
                        )
                        yield()
                        throw IOException("Simulated commit failure after external resolution")
                    }
                }
            val viewModel = createViewModel(repo = racingRepo, today = LocalDate.of(2026, 12, 4))
            val effects = collectEffects(viewModel)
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
        }

    @Test
    fun `reuses a single metadata subscription across initial load, reconnect, and clock refresh`() =
        runTest(testDispatcher) {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "nov-1",
                                title = "Review subscriptions",
                                loggedDate = LocalDate.of(2026, 11, 10),
                            ),
                        ),
                )
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 31))
            val connectivity = FakeConnectivityRepository(initialOffline = true)
            val viewModel = createViewModel(repo = repo, clock = clock, connectivity = connectivity)
            advanceUntilIdle()
            assertEquals(1, repo.metaSubscriptionCount)

            // Reconnect refresh reuses the existing metadata subscription
            connectivity.setOffline(false)
            advanceUntilIdle()
            assertEquals(1, repo.metaSubscriptionCount)

            // Month-boundary clock refresh also reuses the existing metadata subscription
            clock.jumpTo(LocalDate.of(2027, 1, 1))
            viewModel.onIntent(MonthlyReflectionIntent.RefreshClock)
            advanceUntilIdle()
            assertEquals(YearMonth.of(2027, 1), viewModel.uiState.value.targetYearMonth)
            assertEquals(1, repo.metaSubscriptionCount)
        }

    @Test
    fun `re-selecting unchanged choice does not rewrite rollover draft to disk`() =
        runTest(testDispatcher) {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(id = "t-1", title = "File receipt", loggedDate = LocalDate.of(2026, 11, 10)),
                        ),
                )
            val draftRepo = FakeUserDraftsRepository()
            val viewModel = createViewModel(repo = repo, draftRepo = draftRepo)
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.CARRY_OVER))
            advanceUntilIdle()
            assertEquals(1, draftRepo.rolloverSaveCalls)

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.CARRY_OVER))
            viewModel.onIntent(MonthlyReflectionIntent.FlushDraft)
            advanceUntilIdle()
            assertEquals(1, draftRepo.rolloverSaveCalls)
        }

    @Test
    fun `monthly advance external completion emitted while commit fails triggers AlreadyCompletedExternally`() =
        runTest(testDispatcher) {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(id = "t-1", title = "Call insurer", loggedDate = LocalDate.of(2026, 11, 10)),
                        ),
                )
            val racingRepo =
                object : TaskRepository by repo {
                    override suspend fun applyRollover(
                        targetMonth: YearMonth,
                        updatedClosingTasks: List<Task>,
                        insertedTargetTasks: List<Task>,
                        dailyReflectionDate: LocalDate?,
                        advanceActiveMonth: Boolean,
                        archivedMonths: Set<YearMonth>,
                    ): RolloverCommitResult {
                        repo.setActiveMonth(dec)
                        yield()
                        throw IOException("Simulated commit failure after external advance")
                    }
                }
            val viewModel = createViewModel(repo = racingRepo, today = LocalDate.of(2026, 12, 2))
            val effects = collectEffects(viewModel)
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.MARK_DONE))
            viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertTrue(
                viewModel.uiState.value.items
                    .isEmpty(),
            )
            assertEquals(
                listOf(MonthlyReflectionEffect.AlreadyCompletedExternally(RolloverMode.MONTHLY_ADVANCE)),
                effects,
            )
        }

    @Test
    fun `completed phase ignores subsequent reconnect, clock refresh, and draft intents`() =
        runTest(testDispatcher) {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(id = "t-1", title = "Finish review", loggedDate = LocalDate.of(2026, 11, 10)),
                        ),
                )
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 31))
            val connectivity = FakeConnectivityRepository(initialOffline = false)
            val draftRepo = FakeUserDraftsRepository()
            val viewModel =
                createViewModel(repo = repo, clock = clock, connectivity = connectivity, draftRepo = draftRepo)
            val effects = collectEffects(viewModel)
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.MARK_DONE))
            advanceUntilIdle()
            val savesBeforeCommit = draftRepo.rolloverSaveCalls

            viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
            advanceUntilIdle()
            assertEquals(listOf(MonthlyReflectionEffect.RolloverCompleted(dec)), effects)
            // ExecuteMonthlyReflectionUseCase reads meta once during commit; post-completion events must not subscribe again.
            val metaSubscriptionsAfterCommit = repo.metaSubscriptionCount

            // Post-completion reconnect, month-boundary clock jump, and stray draft intents are no-ops
            connectivity.setOffline(true)
            advanceUntilIdle()
            connectivity.setOffline(false)
            clock.jumpTo(LocalDate.of(2027, 1, 2))
            viewModel.onIntent(MonthlyReflectionIntent.RefreshClock)
            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.CARRY_OVER))
            viewModel.onIntent(MonthlyReflectionIntent.FlushDraft)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isRolloverEligible)
            assertTrue(
                viewModel.uiState.value.items
                    .isEmpty(),
            )
            assertEquals(savesBeforeCommit, draftRepo.rolloverSaveCalls)
            assertEquals(metaSubscriptionsAfterCommit, repo.metaSubscriptionCount)
            assertEquals(listOf(MonthlyReflectionEffect.RolloverCompleted(dec)), effects)
        }

    @Test
    fun `in-flight background refresh and RetryLoad cannot interrupt COMMITTING phase`() =
        runTest(testDispatcher) {
            val repo =
                FakeTaskRepository(
                    initialMonth = nov,
                    initialTasks =
                        listOf(
                            testTask(id = "t-1", title = "Finish review", loggedDate = LocalDate.of(2026, 11, 10)),
                        ),
                )
            val refreshStarted = CompletableDeferred<Unit>()
            val releaseRefresh = CompletableDeferred<Unit>()
            val commitStarted = CompletableDeferred<Unit>()
            val releaseCommit = CompletableDeferred<Unit>()
            var openTaskLoads = 0

            val racingRepo =
                object : TaskRepository by repo {
                    override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> {
                        val callIndex = ++openTaskLoads
                        if (callIndex == 2) {
                            refreshStarted.complete(Unit)
                            withContext(NonCancellable) {
                                releaseRefresh.await()
                            }
                        }
                        return repo.getOpenTasksBeforeMonth(beforeMonth)
                    }

                    override suspend fun applyRollover(
                        targetMonth: YearMonth,
                        updatedClosingTasks: List<Task>,
                        insertedTargetTasks: List<Task>,
                        dailyReflectionDate: LocalDate?,
                        advanceActiveMonth: Boolean,
                        archivedMonths: Set<YearMonth>,
                    ): RolloverCommitResult {
                        commitStarted.complete(Unit)
                        releaseCommit.await()
                        return repo.applyRollover(
                            targetMonth = targetMonth,
                            updatedClosingTasks = updatedClosingTasks,
                            insertedTargetTasks = insertedTargetTasks,
                            dailyReflectionDate = dailyReflectionDate,
                            advanceActiveMonth = advanceActiveMonth,
                            archivedMonths = archivedMonths,
                        )
                    }
                }

            val connectivity = FakeConnectivityRepository(initialOffline = true)
            val viewModel = createViewModel(repo = racingRepo, connectivity = connectivity)
            val effects = collectEffects(viewModel)
            advanceUntilIdle()

            viewModel.onIntent(MonthlyReflectionIntent.SelectChoice("t-1", RolloverDraftChoice.MARK_DONE))
            // Reconnect starts a background refresh that suspends in getOpenTasksBeforeMonth (call #2)
            connectivity.setOffline(false)
            runCurrent()
            assertTrue(refreshStarted.isCompleted)

            // Commit starts while the background refresh is still suspended
            viewModel.onIntent(MonthlyReflectionIntent.CommitRollover)
            runCurrent()
            assertTrue(commitStarted.isCompleted)
            assertTrue(viewModel.uiState.value.isCommitting)
            assertEquals(3, openTaskLoads)

            // Let the suspended background refresh finish mid-commit; it must not clobber COMMITTING
            releaseRefresh.complete(Unit)
            runCurrent()
            assertTrue(viewModel.uiState.value.isCommitting)
            assertFalse(viewModel.uiState.value.isLoading)
            assertNull(viewModel.uiState.value.error)

            // RetryLoad during COMMITTING must be ignored without launching a concurrent load
            viewModel.onIntent(MonthlyReflectionIntent.RetryLoad)
            runCurrent()
            assertTrue(viewModel.uiState.value.isCommitting)
            assertFalse(viewModel.uiState.value.isLoading)
            assertEquals(3, openTaskLoads)

            // Release the commit -> completes cleanly
            releaseCommit.complete(Unit)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isCommitting)
            assertFalse(viewModel.uiState.value.isLoading)
            assertNull(viewModel.uiState.value.error)
            assertEquals(dec, repo.currentMonth)
            assertEquals(listOf(MonthlyReflectionEffect.RolloverCompleted(dec)), effects)
        }
}
