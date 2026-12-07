package net.neoturbine.seshat.presentation.journal

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.RolloverDraftChoice
import net.neoturbine.seshat.domain.model.RolloverDraftEntry
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.DispatcherProvider
import net.neoturbine.seshat.domain.port.QuickCaptureDraftRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeQuickCaptureDraftRepository
import net.neoturbine.seshat.testutil.FakeRolloverDraftRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class JournalViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val fakeClock =
        FakeClockProvider(
            today = LocalDate.of(2026, 11, 27),
            now = Instant.parse("2026-11-27T18:00:00Z"),
        )
    private lateinit var fakeTaskRepo: FakeTaskRepository
    private lateinit var viewModel: JournalViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeTaskRepo = FakeTaskRepository(YearMonth.of(2026, 11))
        var nextId = 1
        viewModel =
            JournalViewModel(
                taskRepository = fakeTaskRepo,
                buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                clockProvider = fakeClock,
                idGenerator = { "task-${nextId++}" },
                dispatcherProvider = TestDispatcherProvider(testDispatcher),
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.collectUiState() =
        backgroundScope.launch {
            viewModel.uiState.collect {}
        }

    @Test
    fun `capturing plain text creates open task and isolates captureText from feed uiState`() =
        runTest {
            val stateEmissions = mutableListOf<JournalUiState>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect { stateEmissions += it }
            }
            advanceUntilIdle()
            val emissionsAfterStartup = stateEmissions.size

            // Typing keystrokes updates captureText without emitting new JournalUiState
            viewModel.onIntent(JournalIntent.CaptureTextChanged("   "))
            viewModel.onIntent(JournalIntent.CaptureTextChanged("Replace"))
            viewModel.onIntent(JournalIntent.CaptureTextChanged("  Replace water filter  "))
            advanceUntilIdle()
            assertEquals("  Replace water filter  ", viewModel.captureText.value)
            assertEquals(emissionsAfterStartup, stateEmissions.size)

            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals("", viewModel.captureText.value)
            assertEquals(1, state.feed.openTaskCount)
            val created =
                state.feed.dailyLogs
                    .single()
                    .tasks
                    .single()
            assertEquals("Replace water filter", created.title)
            assertEquals(TaskStatus.OPEN, created.status)
            assertEquals(LocalDate.of(2026, 11, 27), created.loggedDate)
            assertEquals(YearMonth.of(2026, 11), created.activeMonth)
            assertEquals(0, created.carryoverCount)
        }

    @Test
    fun `quick capture clamps activeMonth to activeYearMonth when device clock is behind active month`() =
        runTest {
            val aheadRepo = FakeTaskRepository(YearMonth.of(2026, 12))
            val aheadVm =
                JournalViewModel(
                    taskRepository = aheadRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    idGenerator = { "westward-1" },
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                )
            backgroundScope.launch { aheadVm.uiState.collect {} }
            advanceUntilIdle()

            // Device clock is still Nov 27 while activeYearMonth has already rolled over to Dec 2026
            aheadVm.onIntent(JournalIntent.CaptureTextChanged("Book airport shuttle"))
            aheadVm.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            val created = aheadRepo.getTaskById("westward-1")
            assertNotNull(created)
            assertEquals(LocalDate.of(2026, 11, 27), created?.loggedDate)
            assertEquals(YearMonth.of(2026, 12), created?.activeMonth)
            assertEquals(1, aheadVm.uiState.value.feed.openTaskCount)
        }

    @Test
    fun `quick capture on Dec 1 before Nov rollover stamps Dec activeMonth and shows immediately in Feed`() =
        runTest {
            collectUiState()
            advanceUntilIdle()

            // Clock advances into December before November rollover has run
            fakeClock.today = LocalDate.of(2026, 12, 1)
            viewModel.onIntent(JournalIntent.RefreshClock)
            advanceUntilIdle()

            assertEquals(YearMonth.of(2026, 11), viewModel.uiState.value.activeYearMonth)
            assertEquals(YearMonth.of(2026, 12), viewModel.uiState.value.pendingRolloverTarget)

            viewModel.onIntent(JournalIntent.CaptureTextChanged("Book holiday train"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            val created =
                viewModel.uiState.value.feed.dailyLogs
                    .single()
                    .tasks
                    .single()
            assertEquals("Book holiday train", created.title)
            assertEquals(LocalDate.of(2026, 12, 1), created.loggedDate)
            assertEquals(YearMonth.of(2026, 12), created.activeMonth)
        }

    @Test
    fun `clamps oversized titles to max length in quick capture and task editor`() =
        runTest {
            collectUiState()
            advanceUntilIdle()

            val oversized = "x".repeat(Task.MAX_TITLE_LENGTH + 75)
            viewModel.onIntent(JournalIntent.CaptureTextChanged(oversized))
            assertEquals(Task.MAX_TITLE_LENGTH, viewModel.captureText.value.length)

            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()
            assertEquals(Task.MAX_TITLE_LENGTH, fakeTaskRepo.getTaskById("task-1")!!.title.length)

            viewModel.onIntent(JournalIntent.SaveTaskEdits("task-1", "y".repeat(Task.MAX_TITLE_LENGTH + 20), null))
            advanceUntilIdle()
            assertEquals(Task.MAX_TITLE_LENGTH, fakeTaskRepo.getTaskById("task-1")!!.title.length)
        }

    @Test
    fun `toggling done emits undo effect and undo restores original open snapshot`() =
        runTest {
            collectUiState()
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch { viewModel.effects.collect { effects += it } }
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.CaptureTextChanged("Schedule emissions test"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.ToggleTaskDone("task-1"))
            advanceUntilIdle()

            val doneTask =
                viewModel.uiState.value.feed.dailyLogs
                    .single()
                    .tasks
                    .single()
            assertEquals(TaskStatus.DONE, doneTask.status)
            assertNotNull(doneTask.resolvedAt)
            assertEquals(0, viewModel.uiState.value.feed.openTaskCount)

            val undoEffect = effects.last() as JournalEffect.ShowUndoSnackbar
            assertEquals(SnackbarKind.TASK_DONE, undoEffect.kind)

            viewModel.onIntent(JournalIntent.PerformUndo(undoEffect.undoAction))
            advanceUntilIdle()

            val restored =
                viewModel.uiState.value.feed.dailyLogs
                    .single()
                    .tasks
                    .single()
            assertEquals(TaskStatus.OPEN, restored.status)
            assertNull(restored.resolvedAt)
            assertEquals(1, viewModel.uiState.value.feed.openTaskCount)
        }

    @Test
    fun `ignores stale cross-month undo after rollover advances activeYearMonth`() =
        runTest {
            collectUiState()
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.CaptureTextChanged("Old November entry"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.ToggleTaskDone("task-1"))
            advanceUntilIdle()
            val staleUndo = (effects.last() as JournalEffect.ShowUndoSnackbar).undoAction

            // Rollover advances active month to December -> November is now a closed archive month
            fakeTaskRepo.setActiveMonth(YearMonth.of(2026, 12))
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.PerformUndo(staleUndo))
            advanceUntilIdle()

            // Archived November task must remain DONE (never reopened by stale Undo)
            assertEquals(TaskStatus.DONE, fakeTaskRepo.getTaskById("task-1")!!.status)
        }

    @Test
    fun `emits ShowStorageError effect when storage mutation throws`() =
        runTest {
            collectUiState()
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            fakeTaskRepo.failNextWrite = true
            viewModel.onIntent(JournalIntent.CaptureTextChanged("Failing save"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            assertTrue(effects.any { it is JournalEffect.ShowStorageError })
        }

    @Test
    fun `editing title and target date persists cleanly`() =
        runTest {
            collectUiState()
            backgroundScope.launch { viewModel.editingTask.collect {} }
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.CaptureTextChanged("Renew registration"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.OpenTaskEditor("task-1"))
            advanceUntilIdle()
            assertEquals("task-1", viewModel.editingTask.value?.id)

            val target = LocalDate.of(2026, 12, 28)
            viewModel.onIntent(
                JournalIntent.SaveTaskEdits(
                    taskId = "task-1",
                    newTitle = "Renew car registration online",
                    targetDate = target,
                ),
            )
            advanceUntilIdle()

            assertNull(viewModel.editingTask.value)
            val updated =
                viewModel.uiState.value.feed.dailyLogs
                    .single()
                    .tasks
                    .single()
            assertEquals("Renew car registration online", updated.title)
            assertEquals(target, updated.targetDate)
        }

    @Test
    fun `crossing out and deleting support undo restoration`() =
        runTest {
            collectUiState()
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch { viewModel.effects.collect { effects += it } }
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.CaptureTextChanged("Call plumber"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.ToggleTaskCrossedOut("task-1"))
            advanceUntilIdle()
            assertEquals(
                TaskStatus.CROSSED_OUT,
                viewModel.uiState.value.feed.dailyLogs
                    .single()
                    .tasks
                    .single()
                    .status,
            )

            viewModel.onIntent(JournalIntent.DeleteTask("task-1"))
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.feed.isEmpty)

            val deleteEffect = effects.last() as JournalEffect.ShowUndoSnackbar
            assertEquals(SnackbarKind.TASK_DELETED, deleteEffect.kind)

            viewModel.onIntent(JournalIntent.PerformUndo(deleteEffect.undoAction))
            advanceUntilIdle()

            val restored =
                viewModel.uiState.value.feed.dailyLogs
                    .single()
                    .tasks
                    .single()
            assertEquals("Call plumber", restored.title)
            assertEquals(TaskStatus.CROSSED_OUT, restored.status)
        }

    @Test
    fun `detects pending rollover when clock advances into a new calendar month`() =
        runTest {
            collectUiState()
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.pendingRolloverTarget)

            fakeClock.today = LocalDate.of(2026, 12, 2)
            viewModel.onIntent(JournalIntent.RefreshClock)
            advanceUntilIdle()

            assertEquals(YearMonth.of(2026, 12), viewModel.uiState.value.pendingRolloverTarget)
            assertTrue(viewModel.uiState.value.hasPendingRollover)
        }

    @Test
    fun `offloads month feed projections onto injected default dispatcher`() =
        runTest {
            val trackingDefault = TrackingDispatcher(testDispatcher)
            val trackedViewModel =
                JournalViewModel(
                    taskRepository = fakeTaskRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    idGenerator = { "tracked-1" },
                    dispatcherProvider =
                        object : DispatcherProvider {
                            override val default: CoroutineDispatcher = trackingDefault
                        },
                )

            backgroundScope.launch { trackedViewModel.uiState.collect {} }
            advanceUntilIdle()
            val dispatchesAfterInitialLoad = trackingDefault.dispatchCount
            assertTrue(dispatchesAfterInitialLoad > 0)

            trackedViewModel.onIntent(JournalIntent.CaptureTextChanged("Offloaded task"))
            trackedViewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            assertTrue(trackingDefault.dispatchCount > dispatchesAfterInitialLoad)
            assertEquals(
                "Offloaded task",
                trackedViewModel.uiState.value.feed.dailyLogs
                    .single()
                    .tasks
                    .single()
                    .title,
            )
        }

    @Test
    fun `daily reflection stays hidden on empty journal and appears once any entry exists including completed ones`() =
        runTest {
            collectUiState()
            advanceUntilIdle()

            // Empty journal skips daily reflection prompt
            assertFalse(viewModel.uiState.value.isDailyReflectionPending)

            // Adding a task makes daily reflection pending
            viewModel.onIntent(JournalIntent.CaptureTextChanged("Check tire pressure"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isDailyReflectionPending)

            // Even when all entries are completed, reviewing the month's state still prompts daily reflection
            viewModel.onIntent(JournalIntent.ToggleTaskDone("task-1"))
            advanceUntilIdle()
            assertEquals(0, viewModel.uiState.value.feed.openTaskCount)
            assertTrue(viewModel.uiState.value.isDailyReflectionPending)
        }

    @Test
    fun `completing daily reflection marks today read emits undo effect and undo restores pending state`() =
        runTest {
            collectUiState()
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.CaptureTextChanged("Plan weekend hike"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isDailyReflectionPending)

            viewModel.onIntent(JournalIntent.CompleteDailyReflection)
            advanceUntilIdle()

            assertEquals(LocalDate.of(2026, 11, 27), viewModel.uiState.value.lastDailyReflectionDate)
            assertFalse(viewModel.uiState.value.isDailyReflectionPending)

            val completedEffect = effects.last() as JournalEffect.DailyReflectionCompleted
            assertEquals(LocalDate.of(2026, 11, 27), completedEffect.undoAction.markedDate)
            assertNull(completedEffect.undoAction.previousDate)

            // Pressing Undo restores previous null date and brings prompt back for today
            viewModel.onIntent(JournalIntent.PerformUndo(completedEffect.undoAction))
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.lastDailyReflectionDate)
            assertTrue(viewModel.uiState.value.isDailyReflectionPending)
        }

    @Test
    fun `daily reflection returns next day and stale undo from a prior day is safely ignored`() =
        runTest {
            collectUiState()
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.CaptureTextChanged("Review reading list"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            // Complete on Nov 27
            viewModel.onIntent(JournalIntent.CompleteDailyReflection)
            advanceUntilIdle()
            val nov27Undo = (effects.last() as JournalEffect.DailyReflectionCompleted).undoAction
            assertFalse(viewModel.uiState.value.isDailyReflectionPending)

            // Advance to Nov 28 -> prompt reappears cleanly
            fakeClock.today = LocalDate.of(2026, 11, 28)
            viewModel.onIntent(JournalIntent.RefreshClock)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isDailyReflectionPending)

            // Stale Undo from Nov 27 must NOT erase Nov 27 record on Nov 28
            viewModel.onIntent(JournalIntent.PerformUndo(nov27Undo))
            advanceUntilIdle()
            assertEquals(LocalDate.of(2026, 11, 27), viewModel.uiState.value.lastDailyReflectionDate)
        }

    @Test
    fun `pending monthly rollover suppresses daily reflection prompt and ignores complete intent`() =
        runTest {
            collectUiState()
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.CaptureTextChanged("November entry"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isDailyReflectionPending)

            // Clock crosses into December -> Monthly Reflection takes precedence
            fakeClock.today = LocalDate.of(2026, 12, 1)
            viewModel.onIntent(JournalIntent.RefreshClock)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.hasPendingRollover)
            assertFalse(viewModel.uiState.value.isDailyReflectionPending)

            // Attempting CompleteDailyReflection while monthly rollover is pending is a no-op
            viewModel.onIntent(JournalIntent.CompleteDailyReflection)
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.lastDailyReflectionDate)
            assertTrue(effects.none { it is JournalEffect.DailyReflectionCompleted })
        }

    @Test
    fun `reuses a single metadata subscription and routes capture edit and undo to dedicated writes`() =
        runTest {
            collectUiState()
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()
            assertEquals(1, fakeTaskRepo.metaSubscriptionCount)

            // Capture uses createTask (0 upserts)
            viewModel.onIntent(JournalIntent.CaptureTextChanged("Draft Q4 roadmap"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()
            assertEquals(1, fakeTaskRepo.createTaskCalls)
            assertEquals(0, fakeTaskRepo.updateTaskCalls)
            assertEquals(0, fakeTaskRepo.upsertTaskCalls)

            // Toggle done & edit use updateTask (0 upserts)
            viewModel.onIntent(JournalIntent.ToggleTaskDone("task-1"))
            advanceUntilIdle()
            viewModel.onIntent(
                JournalIntent.SaveTaskEdits(
                    taskId = "task-1",
                    newTitle = "Draft Q4 roadmap v2",
                    targetDate = null,
                ),
            )
            advanceUntilIdle()
            assertEquals(1, fakeTaskRepo.createTaskCalls)
            assertEquals(2, fakeTaskRepo.updateTaskCalls)
            assertEquals(0, fakeTaskRepo.upsertTaskCalls)

            // Daily reflection completion + Undo reuse the existing shared metadata subscription
            viewModel.onIntent(JournalIntent.CompleteDailyReflection)
            advanceUntilIdle()
            val reflectionEffect = effects.filterIsInstance<JournalEffect.DailyReflectionCompleted>().single()
            viewModel.onIntent(JournalIntent.PerformUndo(reflectionEffect.undoAction))
            advanceUntilIdle()
            assertEquals(1, fakeTaskRepo.metaSubscriptionCount)

            // Status-toggle Undo uses partial updateTask (0 upserts) and preserves the edited title
            val toggleUndo = effects.filterIsInstance<JournalEffect.ShowUndoSnackbar>().first().undoAction
            viewModel.onIntent(JournalIntent.PerformUndo(toggleUndo))
            advanceUntilIdle()
            assertEquals(3, fakeTaskRepo.updateTaskCalls)
            assertEquals(0, fakeTaskRepo.upsertTaskCalls)
            assertEquals("Draft Q4 roadmap v2", fakeTaskRepo.getTaskById("task-1")?.title)

            // Delete Undo uses upsertTask to recreate the deleted task
            viewModel.onIntent(JournalIntent.DeleteTask("task-1"))
            advanceUntilIdle()
            val deleteUndo = effects.filterIsInstance<JournalEffect.ShowUndoSnackbar>().last().undoAction
            viewModel.onIntent(JournalIntent.PerformUndo(deleteUndo))
            advanceUntilIdle()
            assertEquals(1, fakeTaskRepo.upsertTaskCalls)
            assertEquals(1, fakeTaskRepo.metaSubscriptionCount)
        }

    @Test
    fun `opening editor toggling offline state and clock refresh do not re-sort feeds`() =
        runTest {
            val offlineState = kotlinx.coroutines.flow.MutableStateFlow(false)
            val trackingDispatcher = TrackingDispatcher(testDispatcher)
            val connectivityRepo =
                object : net.neoturbine.seshat.domain.port.ConnectivityRepository {
                    override fun observeIsOffline() = offlineState

                    override fun isCurrentlyOffline() = offlineState.value
                }
            val vm =
                JournalViewModel(
                    taskRepository = fakeTaskRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    idGenerator = { "task-upstream-1" },
                    connectivityRepository = connectivityRepo,
                    dispatcherProvider = TestDispatcherProvider(trackingDispatcher),
                )
            val stateEmissions = mutableListOf<JournalUiState>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.uiState.collect { stateEmissions += it }
            }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.editingTask.collect {}
            }
            advanceUntilIdle()

            vm.onIntent(JournalIntent.CaptureTextChanged("Check upstream feed caching"))
            vm.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            val initialFeed = vm.uiState.value.feed
            val initialReflectionFeed = vm.uiState.value.reflectionFeed
            val dispatchesAfterCapture = trackingDispatcher.dispatchCount
            val stateEmissionsAfterCapture = stateEmissions.size

            // Open & dismiss task editor updates editingTask without emitting new JournalUiState
            vm.onIntent(JournalIntent.OpenTaskEditor("task-upstream-1"))
            advanceUntilIdle()
            assertEquals("task-upstream-1", vm.editingTask.value?.id)
            assertEquals(stateEmissionsAfterCapture, stateEmissions.size)
            assertTrue(vm.uiState.value.feed === initialFeed)
            assertTrue(vm.uiState.value.reflectionFeed === initialReflectionFeed)

            vm.onIntent(JournalIntent.DismissTaskEditor)
            advanceUntilIdle()
            assertNull(vm.editingTask.value)
            assertEquals(stateEmissionsAfterCapture, stateEmissions.size)

            offlineState.value = true
            vm.onIntent(JournalIntent.RefreshClock)
            advanceUntilIdle()

            assertTrue(vm.uiState.value.isOffline)
            assertTrue(vm.uiState.value.feed === initialFeed)
            assertTrue(vm.uiState.value.reflectionFeed === initialReflectionFeed)
            assertEquals(dispatchesAfterCapture, trackingDispatcher.dispatchCount)
        }

    @Test
    fun `tracks rollover draft in progress for open prior-month tasks without re-sorting feeds`() =
        runTest {
            val draftRepo = FakeRolloverDraftRepository()
            val trackingDispatcher = TrackingDispatcher(testDispatcher)
            val vm =
                JournalViewModel(
                    taskRepository = fakeTaskRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    idGenerator = { "draft-task-1" },
                    rolloverDraftRepository = draftRepo,
                    dispatcherProvider = TestDispatcherProvider(trackingDispatcher),
                )
            backgroundScope.launch { vm.uiState.collect {} }
            advanceUntilIdle()

            // Log a November open task and advance clock into December
            vm.onIntent(JournalIntent.CaptureTextChanged("November open item"))
            vm.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            fakeClock.today = LocalDate.of(2026, 12, 2)
            vm.onIntent(JournalIntent.RefreshClock)
            advanceUntilIdle()

            assertTrue(vm.uiState.value.hasPendingRollover)
            assertFalse(vm.uiState.value.hasRolloverDraftInProgress)

            val feedBeforeDraft = vm.uiState.value.feed
            val dispatchesBeforeDraft = trackingDispatcher.dispatchCount

            // Saving a local draft flips hasRolloverDraftInProgress true without re-sorting feed
            draftRepo.saveDraft(
                RolloverDraft(
                    mapOf("draft-task-1" to RolloverDraftEntry(choice = RolloverDraftChoice.CARRY_OVER)),
                ),
            )
            advanceUntilIdle()

            assertTrue(vm.uiState.value.hasRolloverDraftInProgress)
            assertTrue(vm.uiState.value.feed === feedBeforeDraft)
            assertEquals(dispatchesBeforeDraft, trackingDispatcher.dispatchCount)

            // Completing that task directly from Feed clears hasRolloverDraftInProgress automatically
            vm.onIntent(JournalIntent.ToggleTaskDone("draft-task-1"))
            advanceUntilIdle()

            assertFalse(vm.uiState.value.hasRolloverDraftInProgress)
        }

    @Test
    fun `one-shot effects are buffered and delivered when collector subscribes after emission`() =
        runTest {
            collectUiState()
            advanceUntilIdle()

            // Emit an effect while no UI collector is subscribed (e.g., during backgrounding/rotation)
            viewModel.onIntent(JournalIntent.NotifyRolloverCompleted(YearMonth.of(2026, 12)))
            advanceUntilIdle()

            val collected = mutableListOf<JournalEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { collected += it }
            }
            advanceUntilIdle()

            assertEquals(
                listOf(JournalEffect.ShowRolloverCompletedSnackbar(YearMonth.of(2026, 12))),
                collected,
            )
        }

    @Test
    fun `quick capture write failure restores draft text and emits storage error`() =
        runTest {
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            collectUiState()
            advanceUntilIdle()

            fakeTaskRepo.failNextWrite = true
            viewModel.onIntent(JournalIntent.CaptureTextChanged("  Call the plumber  "))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            assertEquals("Call the plumber", viewModel.captureText.value)
            assertEquals(listOf(JournalEffect.ShowStorageError), effects)
            assertEquals(0, viewModel.uiState.value.feed.openTaskCount)
        }

    @Test
    fun `quick capture write failure does not clobber newer draft text`() =
        runTest {
            collectUiState()
            advanceUntilIdle()

            fakeTaskRepo.failNextWrite = true
            viewModel.onIntent(JournalIntent.CaptureTextChanged("First draft"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            // User begins typing a new task before the failing write coroutine completes
            viewModel.onIntent(JournalIntent.CaptureTextChanged("Newer task"))
            advanceUntilIdle()

            assertEquals("Newer task", viewModel.captureText.value)
        }

    @Test
    fun `metadata stream failure sets hasLoadError and RetryLoad recovers cleanly`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = YearMonth.of(2026, 11),
                    initialTasks =
                        listOf(
                            Task(
                                id = "nov-1",
                                title = "Recovered task",
                                status = TaskStatus.OPEN,
                                loggedDate = LocalDate.of(2026, 11, 27),
                                activeMonth = YearMonth.of(2026, 11),
                                createdAt = Instant.ofEpochMilli(100L),
                            ),
                        ),
                ).apply {
                    failNextMetaStream = true
                }
            val vm =
                JournalViewModel(
                    taskRepository = repo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                )
            backgroundScope.launch { vm.uiState.collect {} }
            advanceUntilIdle()

            assertTrue(vm.uiState.value.hasLoadError)
            assertFalse(vm.uiState.value.isLoading)
            assertFalse(vm.uiState.value.isDailyReflectionPending)

            vm.onIntent(JournalIntent.RetryLoad)
            advanceUntilIdle()

            assertFalse(vm.uiState.value.hasLoadError)
            assertFalse(vm.uiState.value.isLoading)
            assertEquals(1, vm.uiState.value.feed.openTaskCount)
        }

    @Test
    fun `active month tasks stream failure sets hasLoadError and RetryLoad recovers cleanly`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = YearMonth.of(2026, 11),
                    initialTasks =
                        listOf(
                            Task(
                                id = "nov-1",
                                title = "Recovered task",
                                status = TaskStatus.OPEN,
                                loggedDate = LocalDate.of(2026, 11, 27),
                                activeMonth = YearMonth.of(2026, 11),
                                createdAt = Instant.ofEpochMilli(100L),
                            ),
                        ),
                ).apply {
                    failNextActiveMonthStream = true
                }
            val vm =
                JournalViewModel(
                    taskRepository = repo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                )
            backgroundScope.launch { vm.uiState.collect {} }
            advanceUntilIdle()

            assertTrue(vm.uiState.value.hasLoadError)
            assertFalse(vm.uiState.value.isLoading)

            vm.onIntent(JournalIntent.RetryLoad)
            advanceUntilIdle()

            assertFalse(vm.uiState.value.hasLoadError)
            assertEquals(1, vm.uiState.value.feed.openTaskCount)
        }

    @Test
    fun `editingTaskId persists in SavedStateHandle and restores across ViewModel recreation`() =
        runTest {
            val savedStateHandle = SavedStateHandle()
            val vm1 =
                JournalViewModel(
                    taskRepository = fakeTaskRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    idGenerator = { "task-1" },
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                    savedStateHandle = savedStateHandle,
                )
            val collectJob1 = backgroundScope.launch { vm1.uiState.collect {} }
            val editJob1 = backgroundScope.launch { vm1.editingTask.collect {} }
            advanceUntilIdle()

            vm1.onIntent(JournalIntent.CaptureTextChanged("Check passport expiry"))
            vm1.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            vm1.onIntent(JournalIntent.OpenTaskEditor("task-1"))
            advanceUntilIdle()

            assertEquals("task-1", savedStateHandle.get<String>(JournalViewModel.KEY_EDITING_TASK_ID))
            assertEquals("task-1", vm1.editingTask.value?.id)

            // Simulate process death & recreation with a restored SavedStateHandle copy
            collectJob1.cancel()
            editJob1.cancel()
            val restoredHandle =
                SavedStateHandle(
                    mapOf(
                        JournalViewModel.KEY_EDITING_TASK_ID to
                            savedStateHandle.get<String>(JournalViewModel.KEY_EDITING_TASK_ID),
                    ),
                )
            val vm2 =
                JournalViewModel(
                    taskRepository = fakeTaskRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                    savedStateHandle = restoredHandle,
                )
            backgroundScope.launch { vm2.uiState.collect {} }
            backgroundScope.launch { vm2.editingTask.collect {} }
            advanceUntilIdle()

            assertEquals("task-1", vm2.editingTask.value?.id)

            vm2.onIntent(JournalIntent.DismissTaskEditor)
            advanceUntilIdle()
            assertNull(restoredHandle.get<String>(JournalViewModel.KEY_EDITING_TASK_ID))
            assertNull(vm2.editingTask.value)
        }

    @Test
    fun `stream failure clears editingTask and RetryLoad restores it`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = YearMonth.of(2026, 11),
                    initialTasks =
                        listOf(
                            Task(
                                id = "nov-1",
                                title = "Editable task",
                                status = TaskStatus.OPEN,
                                loggedDate = LocalDate.of(2026, 11, 27),
                                activeMonth = YearMonth.of(2026, 11),
                                createdAt = Instant.ofEpochMilli(100L),
                            ),
                        ),
                )
            val vm =
                JournalViewModel(
                    taskRepository = repo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                )
            backgroundScope.launch { vm.uiState.collect {} }
            backgroundScope.launch { vm.editingTask.collect {} }
            advanceUntilIdle()

            vm.onIntent(JournalIntent.OpenTaskEditor("nov-1"))
            advanceUntilIdle()
            assertEquals("nov-1", vm.editingTask.value?.id)

            repo.failNextActiveMonthStream = true
            vm.onIntent(JournalIntent.RetryLoad)
            advanceUntilIdle()

            assertTrue(vm.uiState.value.hasLoadError)
            assertNull(vm.editingTask.value)

            vm.onIntent(JournalIntent.RetryLoad)
            advanceUntilIdle()

            assertFalse(vm.uiState.value.hasLoadError)
            assertEquals("nov-1", vm.editingTask.value?.id)
        }

    @Test
    fun `partial undo of status toggle preserves subsequent title and target date edits`() =
        runTest {
            collectUiState()
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.CaptureTextChanged("Buy milk"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            // Toggle done -> emits partial RevertTaskStatus undo action
            viewModel.onIntent(JournalIntent.ToggleTaskDone("task-1"))
            advanceUntilIdle()
            val undoAction = (effects.last() as JournalEffect.ShowUndoSnackbar).undoAction
            assertTrue(undoAction is UndoAction.RevertTaskStatus)

            // User edits title & target date while the Undo snackbar is still visible
            val newTarget = LocalDate.of(2026, 12, 10)
            viewModel.onIntent(
                JournalIntent.SaveTaskEdits(
                    taskId = "task-1",
                    newTitle = "Buy oat milk",
                    targetDate = newTarget,
                ),
            )
            advanceUntilIdle()

            // Tapping Undo reverts status/resolvedAt without clobbering the new title or target date
            val updateCallsBeforeUndo = fakeTaskRepo.updateTaskCalls
            val upsertCallsBeforeUndo = fakeTaskRepo.upsertTaskCalls
            viewModel.onIntent(JournalIntent.PerformUndo(undoAction))
            advanceUntilIdle()

            val reverted = fakeTaskRepo.getTaskById("task-1")!!
            assertEquals(TaskStatus.OPEN, reverted.status)
            assertNull(reverted.resolvedAt)
            assertEquals("Buy oat milk", reverted.title)
            assertEquals(newTarget, reverted.targetDate)
            assertEquals(updateCallsBeforeUndo + 1, fakeTaskRepo.updateTaskCalls)
            assertEquals(upsertCallsBeforeUndo, fakeTaskRepo.upsertTaskCalls)
        }

    @Test
    fun `partial undo of cross out preserves edits and ignores migrated tasks`() =
        runTest {
            collectUiState()
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.CaptureTextChanged("Check tire pressure"))
            viewModel.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.ToggleTaskCrossedOut("task-1"))
            advanceUntilIdle()
            val crossOutUndo = (effects.last() as JournalEffect.ShowUndoSnackbar).undoAction
            assertTrue(crossOutUndo is UndoAction.RevertTaskStatus)

            val editedTarget = LocalDate.of(2026, 12, 15)
            viewModel.onIntent(
                JournalIntent.SaveTaskEdits(
                    taskId = "task-1",
                    newTitle = "Check winter tire pressure",
                    targetDate = editedTarget,
                ),
            )
            advanceUntilIdle()

            viewModel.onIntent(JournalIntent.PerformUndo(crossOutUndo))
            advanceUntilIdle()

            val restored = fakeTaskRepo.getTaskById("task-1")!!
            assertEquals(TaskStatus.OPEN, restored.status)
            assertNull(restored.resolvedAt)
            assertEquals("Check winter tire pressure", restored.title)
            assertEquals(editedTarget, restored.targetDate)

            // Guard: if the task was later migrated, RevertTaskStatus must be a no-op
            fakeTaskRepo.store.value =
                fakeTaskRepo.store.value + ("task-1" to restored.copy(status = TaskStatus.MIGRATED))
            val updateCallsBefore = fakeTaskRepo.updateTaskCalls
            viewModel.onIntent(JournalIntent.PerformUndo(crossOutUndo))
            advanceUntilIdle()

            assertEquals(TaskStatus.MIGRATED, fakeTaskRepo.getTaskById("task-1")!!.status)
            assertEquals(updateCallsBefore, fakeTaskRepo.updateTaskCalls)
        }

    @Test
    fun `rapid per-task toggleDone and toggleCrossedOut calls serialize against latestActiveTasksById`() =
        runTest {
            val firstUpdateStarted = CompletableDeferred<Unit>()
            val releaseFirstUpdate = CompletableDeferred<Unit>()
            val observedTransitions = mutableListOf<Pair<TaskStatus, TaskStatus>>()
            var updateInvocation = 0

            val gatedRepo =
                object : TaskRepository by fakeTaskRepo {
                    override suspend fun updateTask(
                        existing: Task,
                        updated: Task,
                    ) {
                        val callIndex = ++updateInvocation
                        observedTransitions += existing.status to updated.status
                        if (callIndex == 1) {
                            firstUpdateStarted.complete(Unit)
                            releaseFirstUpdate.await()
                        }
                        fakeTaskRepo.updateTask(existing, updated)
                    }
                }

            val serializedVm =
                JournalViewModel(
                    taskRepository = gatedRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    idGenerator = { "task-1" },
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                )
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch { serializedVm.uiState.collect {} }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                serializedVm.effects.collect { effects += it }
            }
            advanceUntilIdle()

            serializedVm.onIntent(JournalIntent.CaptureTextChanged("Rapid toggle item"))
            serializedVm.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            // Dispatch rapid double toggleDone + toggleCrossedOut while the first write is still in-flight
            serializedVm.onIntent(JournalIntent.ToggleTaskDone("task-1"))
            serializedVm.onIntent(JournalIntent.ToggleTaskDone("task-1"))
            serializedVm.onIntent(JournalIntent.ToggleTaskCrossedOut("task-1"))
            testScheduler.runCurrent()

            assertTrue(firstUpdateStarted.isCompleted)
            assertEquals(1, observedTransitions.size)

            releaseFirstUpdate.complete(Unit)
            advanceUntilIdle()

            assertEquals(
                listOf(
                    TaskStatus.OPEN to TaskStatus.DONE,
                    TaskStatus.DONE to TaskStatus.OPEN,
                    TaskStatus.OPEN to TaskStatus.CROSSED_OUT,
                ),
                observedTransitions,
            )
            assertEquals(TaskStatus.CROSSED_OUT, fakeTaskRepo.getTaskById("task-1")!!.status)
            val snackbarKinds = effects.filterIsInstance<JournalEffect.ShowUndoSnackbar>().map { it.kind }
            assertEquals(
                listOf(
                    SnackbarKind.TASK_DONE,
                    SnackbarKind.TASK_REOPENED,
                    SnackbarKind.TASK_CROSSED_OUT,
                ),
                snackbarKinds,
            )
        }

    @Test
    fun `quick capture draft restores on startup, debounces typing, flushes immediately, and clears on submit`() =
        runTest(testDispatcher) {
            val draftRepo = FakeQuickCaptureDraftRepository(initialDraft = "Pick up dry cleaning ")
            val firstVm =
                JournalViewModel(
                    taskRepository = fakeTaskRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    idGenerator = { "draft-task-1" },
                    quickCaptureDraftRepository = draftRepo,
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                )
            val stateEmissions = mutableListOf<JournalUiState>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                firstVm.uiState.collect { stateEmissions += it }
            }
            advanceUntilIdle()

            // Restored draft appears in captureText without extra feed recomputations
            assertEquals("Pick up dry cleaning ", firstVm.captureText.value)
            val emissionsAfterRestore = stateEmissions.size

            // Rapid typing debounces disk writes until debounce window elapses
            firstVm.onIntent(JournalIntent.CaptureTextChanged("Pick up dry cleaning on"))
            advanceTimeBy(100L)
            firstVm.onIntent(JournalIntent.CaptureTextChanged("Pick up dry cleaning on Friday"))
            assertEquals(0, draftRepo.saveCalls)

            // FlushCaptureDraft persists immediately without waiting for debounce timer
            firstVm.onIntent(JournalIntent.FlushCaptureDraft)
            advanceUntilIdle()
            assertEquals(1, draftRepo.saveCalls)
            assertEquals("Pick up dry cleaning on Friday", draftRepo.currentDraft)
            assertEquals(emissionsAfterRestore, stateEmissions.size)

            // Recreating ViewModel (app eviction / restart) restores the flushed draft quietly
            val restartedVm =
                JournalViewModel(
                    taskRepository = fakeTaskRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    idGenerator = { "draft-task-2" },
                    quickCaptureDraftRepository = draftRepo,
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                )
            backgroundScope.launch { restartedVm.uiState.collect {} }
            advanceUntilIdle()
            assertEquals("Pick up dry cleaning on Friday", restartedVm.captureText.value)

            // Submitting clears the persisted draft cleanly
            restartedVm.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()
            assertEquals("", restartedVm.captureText.value)
            assertEquals("", draftRepo.currentDraft)
            assertEquals(1, draftRepo.clearCalls)
            assertEquals("Pick up dry cleaning on Friday", fakeTaskRepo.getTaskById("draft-task-2")?.title)
        }

    @Test
    fun `late initial quick capture draft load never overwrites live user input`() =
        runTest(testDispatcher) {
            val readStarted = CompletableDeferred<Unit>()
            val releaseRead = CompletableDeferred<Unit>()
            var savedDraft = "Stale disk draft"

            val slowDraftRepo =
                object : QuickCaptureDraftRepository {
                    override suspend fun getDraft(): String {
                        readStarted.complete(Unit)
                        releaseRead.await()
                        return savedDraft
                    }

                    override suspend fun saveDraft(text: String) {
                        savedDraft = text
                    }

                    override suspend fun clearDraft() {
                        savedDraft = ""
                    }
                }

            val draftVm =
                JournalViewModel(
                    taskRepository = fakeTaskRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    quickCaptureDraftRepository = slowDraftRepo,
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                )
            testScheduler.runCurrent()
            assertTrue(readStarted.isCompleted)

            // User starts typing before slow disk load resolves
            draftVm.onIntent(JournalIntent.CaptureTextChanged("Fresh user capture"))
            releaseRead.complete(Unit)
            advanceUntilIdle()

            assertEquals("Fresh user capture", draftVm.captureText.value)
            assertEquals("Fresh user capture", savedDraft)
        }

    @Test
    fun `submit preserves new in-flight draft and persists text if createTask fails`() =
        runTest(testDispatcher) {
            val createStarted = CompletableDeferred<Unit>()
            val releaseCreate = CompletableDeferred<Unit>()
            var failCreate = false
            val gatedTaskRepo =
                object : TaskRepository by fakeTaskRepo {
                    override suspend fun createTask(task: Task) {
                        createStarted.complete(Unit)
                        releaseCreate.await()
                        if (failCreate) throw IllegalStateException("Simulated create failure")
                        fakeTaskRepo.createTask(task)
                    }
                }
            val draftRepo = FakeQuickCaptureDraftRepository(initialDraft = "First task")
            val draftVm =
                JournalViewModel(
                    taskRepository = gatedTaskRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    idGenerator = { "in-flight-1" },
                    quickCaptureDraftRepository = draftRepo,
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                )
            backgroundScope.launch { draftVm.uiState.collect {} }
            advanceUntilIdle()

            // Submit first task; while createTask is suspending, user immediately starts typing next task
            draftVm.onIntent(JournalIntent.SubmitCapture)
            testScheduler.runCurrent()
            assertTrue(createStarted.isCompleted)

            draftVm.onIntent(JournalIntent.CaptureTextChanged("Second task in progress"))
            releaseCreate.complete(Unit)
            advanceUntilIdle()

            // First task succeeded and second task's draft was NOT wiped
            assertEquals("First task", fakeTaskRepo.getTaskById("in-flight-1")?.title)
            assertEquals("Second task in progress", draftVm.captureText.value)
            assertEquals("Second task in progress", draftRepo.currentDraft)

            // Now fail a submission before debounce has persisted the text -> restored AND saved to disk
            val failingTaskRepo =
                object : TaskRepository by fakeTaskRepo {
                    override suspend fun createTask(task: Task): Unit = throw IllegalStateException("Simulated failure")
                }
            val failDraftRepo = FakeQuickCaptureDraftRepository()
            val failVm =
                JournalViewModel(
                    taskRepository = failingTaskRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    quickCaptureDraftRepository = failDraftRepo,
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                )
            val effects = mutableListOf<JournalEffect>()
            backgroundScope.launch { failVm.uiState.collect {} }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                failVm.effects.collect { effects += it }
            }
            advanceUntilIdle()

            failVm.onIntent(JournalIntent.CaptureTextChanged("Must not be lost"))
            failVm.onIntent(JournalIntent.SubmitCapture)
            advanceUntilIdle()

            assertEquals("Must not be lost", failVm.captureText.value)
            assertEquals("Must not be lost", failDraftRepo.currentDraft)
            assertTrue(JournalEffect.ShowStorageError in effects)
        }

    @Test
    fun `clearing capture text clears persisted draft and transient draft IO errors stay quiet`() =
        runTest(testDispatcher) {
            val draftRepo = FakeQuickCaptureDraftRepository(initialDraft = "Initial saved draft")
            draftRepo.failNextRead = true
            val effects = mutableListOf<JournalEffect>()

            val resilientVm =
                JournalViewModel(
                    taskRepository = fakeTaskRepo,
                    buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                    clockProvider = fakeClock,
                    quickCaptureDraftRepository = draftRepo,
                    dispatcherProvider = TestDispatcherProvider(testDispatcher),
                )
            backgroundScope.launch { resilientVm.uiState.collect {} }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                resilientVm.effects.collect { effects += it }
            }
            advanceUntilIdle()

            // Failed read stays quiet (no storage error snackbar)
            assertEquals("", resilientVm.captureText.value)
            assertTrue(effects.isEmpty())

            // Failed write stays quiet and subsequent edit still persists
            draftRepo.failNextWrite = true
            resilientVm.onIntent(JournalIntent.CaptureTextChanged("Draft A"))
            advanceUntilIdle()
            assertTrue(effects.isEmpty())

            resilientVm.onIntent(JournalIntent.CaptureTextChanged("Draft B"))
            advanceUntilIdle()
            assertEquals("Draft B", draftRepo.currentDraft)

            // Deleting back to blank clears the persisted draft
            resilientVm.onIntent(JournalIntent.CaptureTextChanged("   "))
            advanceUntilIdle()
            assertEquals("", draftRepo.currentDraft)
            assertTrue(effects.isEmpty())
        }

    private class TestDispatcherProvider(
        dispatcher: CoroutineDispatcher,
    ) : DispatcherProvider {
        override val default: CoroutineDispatcher = dispatcher
    }

    private class TrackingDispatcher(
        private val delegate: CoroutineDispatcher,
    ) : CoroutineDispatcher() {
        var dispatchCount: Int = 0
            private set

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            dispatchCount += 1
            delegate.dispatch(context, block)
        }
    }
}
