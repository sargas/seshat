package net.neoturbine.seshat.presentation.journal

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.FakeUserDraftsRepository
import net.neoturbine.seshat.testutil.MainDispatcherRule
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class JournalMutationControllerTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val nov = YearMonth.of(2026, 11)
    private val clock = FakeClockProvider(LocalDate.of(2026, 11, 27), Instant.parse("2026-11-27T18:00:00Z"))

    private fun TestScope.createController(
        repo: TaskRepository,
        activeTasksById: MutableStateFlow<Map<String, Task>>,
        effects: MutableList<JournalEffect> = mutableListOf(),
        dismissedIds: MutableList<String> = mutableListOf(),
    ): JournalMutationController =
        JournalMutationController(
            scope = backgroundScope,
            taskRepository = repo,
            evaluateReflectionStatusUseCase = EvaluateReflectionStatusUseCase(),
            clockProvider = clock,
            captureDraftController = QuickCaptureDraftController(backgroundScope, FakeUserDraftsRepository()),
            stateAccess =
                JournalMutationStateAccess(
                    activeTasksById = activeTasksById,
                    currentJournalMeta = { JournalMeta(activeYearMonth = nov) },
                    currentPriorOpenTasks = { emptyList() },
                    currentActiveYearMonth = { nov },
                    dismissEditingTaskIfMatching = { dismissedIds += it },
                    sendEffect = { effects += it },
                ),
            idGenerator = { "generated-1" },
        )

    @Test
    fun `serializes concurrent mutations on the same task and evicts mutex entry once all settle`() =
        runTest {
            val task = testTask(id = "t-1", title = "Serialized item", loggedDate = LocalDate.of(2026, 11, 27))
            val baseRepo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task))
            val firstStarted = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            val transitions = mutableListOf<Pair<TaskStatus, TaskStatus>>()
            val gatedRepo =
                object : TaskRepository by baseRepo {
                    override suspend fun updateTask(
                        existing: Task,
                        updated: Task,
                    ) {
                        transitions += existing.status to updated.status
                        if (transitions.size == 1) {
                            firstStarted.complete(Unit)
                            releaseFirst.await()
                        }
                        baseRepo.updateTask(existing, updated)
                    }
                }
            val activeTasks = MutableStateFlow(mapOf(task.id to task))
            val controller = createController(repo = gatedRepo, activeTasksById = activeTasks)

            controller.toggleTaskStatus("t-1", TaskStatus.DONE, SnackbarKind.TASK_DONE, SnackbarKind.TASK_REOPENED)
            controller.toggleTaskStatus("t-1", TaskStatus.DONE, SnackbarKind.TASK_DONE, SnackbarKind.TASK_REOPENED)
            controller.toggleTaskStatus(
                "t-1",
                TaskStatus.CROSSED_OUT,
                SnackbarKind.TASK_CROSSED_OUT,
                SnackbarKind.TASK_RESTORED,
            )
            runCurrent()

            assertTrue(firstStarted.isCompleted)
            assertEquals(1, controller.activeTaskLockCount)
            assertEquals(1, transitions.size)

            releaseFirst.complete(Unit)
            // Use runCurrent() because backgroundScope dispatches non-foreground events that
            // advanceUntilIdle() ignores once no foreground events remain queued.
            runCurrent()

            assertEquals(
                listOf(
                    TaskStatus.OPEN to TaskStatus.DONE,
                    TaskStatus.DONE to TaskStatus.OPEN,
                    TaskStatus.OPEN to TaskStatus.CROSSED_OUT,
                ),
                transitions,
            )
            assertEquals(0, controller.activeTaskLockCount)
        }

    @Test
    fun `evicts mutex entry after IOException and after queued waiter cancellation`() =
        runTest {
            val task = testTask(id = "t-1", title = "Failing item", loggedDate = LocalDate.of(2026, 11, 27))
            val baseRepo = FakeTaskRepository(initialMonth = nov, initialTasks = listOf(task))
            val firstStarted = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            var failNext = true
            val gatedRepo =
                object : TaskRepository by baseRepo {
                    override suspend fun updateTask(
                        existing: Task,
                        updated: Task,
                    ) {
                        if (failNext) {
                            failNext = false
                            firstStarted.complete(Unit)
                            releaseFirst.await()
                            throw IOException("transient storage failure")
                        }
                        baseRepo.updateTask(existing, updated)
                    }
                }
            val activeTasks = MutableStateFlow(mapOf(task.id to task))
            val effects = mutableListOf<JournalEffect>()
            val controller = createController(repo = gatedRepo, activeTasksById = activeTasks, effects = effects)

            controller.toggleTaskStatus("t-1", TaskStatus.DONE, SnackbarKind.TASK_DONE, SnackbarKind.TASK_REOPENED)
            runCurrent()
            assertTrue(firstStarted.isCompleted)
            assertEquals(1, controller.activeTaskLockCount)

            // Queue a second caller via mutateTask and cancel it while waiting on the lock
            val queuedJob =
                launch {
                    controller.mutateTask("t-1") {
                        error("cancelled waiter must never enter body")
                    }
                }
            runCurrent()
            queuedJob.cancelAndJoin()

            // First mutation still holds the lock until released
            assertEquals(1, controller.activeTaskLockCount)

            releaseFirst.complete(Unit)
            // Use runCurrent() because backgroundScope dispatches non-foreground events that
            // advanceUntilIdle() ignores once no foreground events remain queued.
            runCurrent()

            assertEquals(listOf(JournalEffect.ShowStorageError), effects)
            assertEquals(0, controller.activeTaskLockCount)
        }
}
