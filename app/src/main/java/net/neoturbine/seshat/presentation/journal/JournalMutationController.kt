package net.neoturbine.seshat.presentation.journal

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase
import java.time.LocalDate
import java.time.YearMonth

/**
 * State and callback hooks shared between [JournalViewModel] and [JournalMutationController]
 * without coupling the controller to [JournalViewModel]'s stream pipeline.
 */
internal class JournalMutationStateAccess(
    val activeTasksById: MutableStateFlow<Map<String, Task>>,
    val currentJournalMeta: suspend () -> JournalMeta,
    val currentPriorOpenTasks: () -> List<Task>,
    val currentActiveYearMonth: () -> YearMonth,
    val dismissEditingTaskIfMatching: (String) -> Unit,
    val sendEffect: suspend (JournalEffect) -> Unit,
)

/**
 * Handles task, quick-capture, daily reflection, and undo mutations for [JournalViewModel].
 * Per-task mutexes are reference-counted so settled entries are evicted from [taskLocks].
 */
internal class JournalMutationController(
    private val scope: CoroutineScope,
    private val taskRepository: TaskRepository,
    private val evaluateReflectionStatusUseCase: EvaluateReflectionStatusUseCase,
    private val clockProvider: ClockProvider,
    private val captureDraftController: QuickCaptureDraftController,
    private val stateAccess: JournalMutationStateAccess,
    private val idGenerator: () -> String,
) {
    private class TaskLockEntry {
        val mutex = Mutex()
        var activeCount: Int = 0
    }

    private val taskLocksLock = Any()
    private val taskLocks = HashMap<String, TaskLockEntry>()

    internal val activeTaskLockCount: Int
        get() = synchronized(taskLocksLock) { taskLocks.size }

    fun submitCapture() {
        val trimmed = captureDraftController.consumeForSubmit() ?: return

        scope.launch {
            val succeeded =
                runMutation {
                    // Stamp loggedDate from the submission clock and clamp activeMonth to at least
                    // activeYearMonth so westward travel / multi-device captures never vanish into
                    // a closed Archive month, while pre-rollover captures on the 1st of a new month
                    // still receive the new month and stay out of prior-month triage.
                    val today = clockProvider.today()
                    val activeMonth = maxOf(YearMonth.from(today), stateAccess.currentActiveYearMonth())
                    val newTask =
                        Task(
                            id = idGenerator(),
                            title = trimmed,
                            status = TaskStatus.OPEN,
                            loggedDate = today,
                            activeMonth = activeMonth,
                            targetDate = null,
                            carryoverCount = 0,
                            originTaskId = null,
                            resolvedAt = null,
                            createdAt = clockProvider.now(),
                            sortOrder = 0,
                        )
                    taskRepository.createTask(newTask)
                }
            captureDraftController.onSubmitFinished(
                submittedText = trimmed,
                succeeded = succeeded,
            )
        }
    }

    fun toggleTaskStatus(
        taskId: String,
        targetStatus: TaskStatus,
        setSnackbarKind: SnackbarKind,
        reopenSnackbarKind: SnackbarKind,
        dismissEditorIfOpen: Boolean = false,
    ) {
        scope.launch {
            mutateTask(taskId) {
                val current = findTask(taskId) ?: return@mutateTask
                if (current.status == TaskStatus.MIGRATED) return@mutateTask
                val isReopening = current.status == targetStatus
                val nextStatus = if (isReopening) TaskStatus.OPEN else targetStatus
                val nextResolvedAt = if (isReopening) null else clockProvider.now()
                val snackbarKind = if (isReopening) reopenSnackbarKind else setSnackbarKind
                if (dismissEditorIfOpen) {
                    stateAccess.dismissEditingTaskIfMatching(taskId)
                }
                val updated =
                    current.copy(
                        status = nextStatus,
                        resolvedAt = nextResolvedAt,
                    )
                taskRepository.updateTask(
                    existing = current,
                    updated = updated,
                )
                stateAccess.activeTasksById.value = stateAccess.activeTasksById.value + (updated.id to updated)
                stateAccess.sendEffect(
                    JournalEffect.ShowUndoSnackbar(
                        kind = snackbarKind,
                        undoAction =
                            UndoAction.RevertTaskStatus(
                                taskId = current.id,
                                activeMonth = current.activeMonth,
                                previousStatus = current.status,
                                previousResolvedAt = current.resolvedAt,
                            ),
                    ),
                )
            }
        }
    }

    fun saveEdits(
        taskId: String,
        newTitle: String,
        targetDate: LocalDate?,
    ) {
        val trimmed = newTitle.trim().take(Task.MAX_TITLE_LENGTH)
        if (trimmed.isEmpty()) return

        stateAccess.dismissEditingTaskIfMatching(taskId)
        scope.launch {
            mutateTask(taskId) {
                val current = findTask(taskId) ?: return@mutateTask
                val updated =
                    current.copy(
                        title = trimmed,
                        targetDate = targetDate,
                    )
                taskRepository.updateTask(
                    existing = current,
                    updated = updated,
                )
                stateAccess.activeTasksById.value = stateAccess.activeTasksById.value + (updated.id to updated)
            }
        }
    }

    fun deleteTask(taskId: String) {
        stateAccess.dismissEditingTaskIfMatching(taskId)
        scope.launch {
            mutateTask(taskId) {
                val current = findTask(taskId) ?: return@mutateTask
                taskRepository.deleteTask(taskId)
                stateAccess.activeTasksById.value = stateAccess.activeTasksById.value - taskId
                stateAccess.sendEffect(
                    JournalEffect.ShowUndoSnackbar(
                        kind = SnackbarKind.TASK_DELETED,
                        undoAction = UndoAction.RestoreTask(current),
                    ),
                )
            }
        }
    }

    fun completeDailyReflection() {
        scope.launch {
            runMutation {
                val today = clockProvider.today()
                val meta = stateAccess.currentJournalMeta()
                val status =
                    evaluateReflectionStatusUseCase(
                        today = today,
                        meta = meta,
                        activeTasks =
                            stateAccess.activeTasksById.value.values
                                .toList(),
                        priorOpenTasks = stateAccess.currentPriorOpenTasks(),
                    )
                if (status == ReflectionStatus.MONTHLY_PENDING) {
                    stateAccess.sendEffect(JournalEffect.DailyReflectionCompleted(undoAction = null))
                    return@runMutation
                }
                val previousDate = meta.lastDailyReflectionDate
                if (previousDate == today) {
                    stateAccess.sendEffect(JournalEffect.DailyReflectionCompleted(undoAction = null))
                    return@runMutation
                }
                taskRepository.setLastDailyReflectionDate(today)
                stateAccess.sendEffect(
                    JournalEffect.DailyReflectionCompleted(
                        undoAction =
                            UndoAction.RestoreDailyReflection(
                                markedDate = today,
                                previousDate = previousDate,
                            ),
                    ),
                )
            }
        }
    }

    fun performUndo(action: UndoAction) {
        scope.launch {
            when (action) {
                is UndoAction.RevertTaskStatus -> revertTaskStatus(action)
                is UndoAction.RestoreTask -> restoreTask(action)
                is UndoAction.RestoreDailyReflection -> restoreDailyReflection(action)
            }
        }
    }

    internal suspend fun mutateTask(
        taskId: String,
        block: suspend () -> Unit,
    ) {
        val entry =
            synchronized(taskLocksLock) {
                taskLocks.getOrPut(taskId) { TaskLockEntry() }.also { it.activeCount += 1 }
            }
        try {
            entry.mutex.withLock {
                runMutation(block)
            }
        } finally {
            synchronized(taskLocksLock) {
                entry.activeCount -= 1
                if (entry.activeCount == 0) {
                    taskLocks.remove(taskId)
                }
            }
        }
    }

    private suspend fun revertTaskStatus(action: UndoAction.RevertTaskStatus) {
        mutateTask(action.taskId) {
            // Guard against reverting a task in an already-closed archive month.
            val currentActiveMonth = stateAccess.currentJournalMeta().activeYearMonth
            if (action.activeMonth.isBefore(currentActiveMonth)) return@mutateTask

            val latest = findTask(action.taskId) ?: return@mutateTask
            if (latest.activeMonth.isBefore(currentActiveMonth) || latest.status == TaskStatus.MIGRATED) {
                return@mutateTask
            }
            if (latest.status == action.previousStatus && latest.resolvedAt == action.previousResolvedAt) {
                return@mutateTask
            }
            val updated =
                latest.copy(
                    status = action.previousStatus,
                    resolvedAt = action.previousResolvedAt,
                )
            taskRepository.updateTask(
                existing = latest,
                updated = updated,
            )
            stateAccess.activeTasksById.value = stateAccess.activeTasksById.value + (updated.id to updated)
        }
    }

    private suspend fun restoreTask(action: UndoAction.RestoreTask) {
        mutateTask(action.snapshot.id) {
            // Guard against restoring a snapshot into an already-closed archive month.
            val currentActiveMonth = stateAccess.currentJournalMeta().activeYearMonth
            if (!action.snapshot.activeMonth.isBefore(currentActiveMonth)) {
                taskRepository.upsertTask(action.snapshot)
                stateAccess.activeTasksById.value =
                    stateAccess.activeTasksById.value + (action.snapshot.id to action.snapshot)
            }
        }
    }

    private suspend fun restoreDailyReflection(action: UndoAction.RestoreDailyReflection) {
        runMutation {
            val today = clockProvider.today()
            val meta = stateAccess.currentJournalMeta()
            val hasPendingRollover = YearMonth.from(today).isAfter(meta.activeYearMonth)
            val currentReflectionDate = meta.lastDailyReflectionDate
            if (!hasPendingRollover &&
                today == action.markedDate &&
                currentReflectionDate == action.markedDate
            ) {
                taskRepository.setLastDailyReflectionDate(action.previousDate)
            }
        }
    }

    private suspend fun findTask(taskId: String): Task? =
        stateAccess.activeTasksById.value[taskId] ?: taskRepository.getTaskById(taskId)

    private suspend fun runMutation(block: suspend () -> Unit): Boolean =
        try {
            block()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (expected: RuntimeException) {
            throw expected
        } catch (_: Exception) {
            stateAccess.sendEffect(JournalEffect.ShowStorageError)
            false
        }
}
