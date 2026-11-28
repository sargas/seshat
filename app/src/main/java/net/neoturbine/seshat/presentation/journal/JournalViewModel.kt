package net.neoturbine.seshat.presentation.journal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import net.neoturbine.seshat.domain.model.FeedOrdering
import net.neoturbine.seshat.domain.model.MonthFeed
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class JournalViewModel(
    private val taskRepository: TaskRepository,
    private val preferencesRepository: JournalPreferencesRepository,
    private val buildMonthFeedUseCase: BuildMonthFeedUseCase,
    private val clockProvider: ClockProvider,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) : ViewModel() {

    private val captureText = MutableStateFlow("")
    private val editingTaskId = MutableStateFlow<String?>(null)
    private val clockRefreshTick = MutableStateFlow(0L)

    private val _effects = MutableSharedFlow<JournalEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<JournalEffect> = _effects.asSharedFlow()

    private val activeMonthTasks = preferencesRepository.observeActiveYearMonth()
        .flatMapLatest { activeMonth ->
            taskRepository.observeActiveMonthTasks(activeMonth)
                .map { tasks -> activeMonth to tasks }
        }

    val uiState: StateFlow<JournalUiState> = combine(
        activeMonthTasks,
        captureText,
        editingTaskId,
        clockRefreshTick
    ) { (activeMonth, tasks), draftText, selectedEditId, _ ->
        val feed = buildMonthFeedUseCase(
            activeMonth = activeMonth,
            tasks = tasks,
            ordering = FeedOrdering.NEWEST_FIRST
        )
        val reflectionFeed = buildMonthFeedUseCase(
            activeMonth = activeMonth,
            tasks = tasks,
            ordering = FeedOrdering.OLDEST_FIRST
        )
        val editingTask = selectedEditId?.let { id -> tasks.firstOrNull { it.id == id } }
        val currentMonth = clockProvider.currentYearMonth()
        val pendingTarget = if (currentMonth.isAfter(activeMonth)) currentMonth else null

        JournalUiState(
            activeYearMonth = activeMonth,
            today = clockProvider.today(),
            pendingRolloverTarget = pendingTarget,
            feed = feed,
            reflectionFeed = reflectionFeed,
            captureText = draftText,
            editingTask = editingTask,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = run {
            val initialMonth = clockProvider.currentYearMonth()
            val emptyFeed = MonthFeed(
                activeMonth = initialMonth,
                dailyLogs = emptyList(),
                monthlySpread = emptyList(),
                openTaskCount = 0
            )
            JournalUiState(
                activeYearMonth = initialMonth,
                today = clockProvider.today(),
                pendingRolloverTarget = null,
                feed = emptyFeed,
                reflectionFeed = emptyFeed,
                captureText = "",
                editingTask = null,
                isLoading = true
            )
        }
    )

    fun onIntent(intent: JournalIntent) {
        when (intent) {
            is JournalIntent.CaptureTextChanged -> {
                captureText.value = intent.value
            }
            JournalIntent.SubmitCapture -> submitCapture()
            is JournalIntent.ToggleTaskDone -> toggleDone(intent.taskId)
            is JournalIntent.ToggleTaskCrossedOut -> toggleCrossedOut(intent.taskId)
            is JournalIntent.OpenTaskEditor -> {
                editingTaskId.value = intent.taskId
            }
            JournalIntent.DismissTaskEditor -> {
                editingTaskId.value = null
            }
            is JournalIntent.SaveTaskEdits -> saveEdits(
                taskId = intent.taskId,
                newTitle = intent.newTitle,
                targetDate = intent.targetDate
            )
            is JournalIntent.DeleteTask -> deleteTask(intent.taskId)
            is JournalIntent.PerformUndo -> performUndo(intent.action)
            JournalIntent.RefreshClock -> {
                clockRefreshTick.value = clockRefreshTick.value + 1
            }
            is JournalIntent.NotifyRolloverCompleted -> {
                viewModelScope.launch {
                    _effects.emit(JournalEffect.ShowRolloverCompletedSnackbar(intent.targetMonth))
                }
            }
        }
    }

    private fun submitCapture() {
        val trimmed = captureText.value.trim()
        if (trimmed.isEmpty()) return

        val activeMonth = uiState.value.activeYearMonth
        captureText.value = ""

        viewModelScope.launch {
            val newTask = Task(
                id = idGenerator(),
                title = trimmed,
                status = TaskStatus.OPEN,
                loggedDate = clockProvider.today(),
                activeMonth = activeMonth,
                targetDate = null,
                carryoverCount = 0,
                originTaskId = null,
                resolvedAt = null,
                createdAt = clockProvider.now(),
                sortOrder = 0
            )
            taskRepository.upsertTask(newTask)
        }
    }

    private fun toggleDone(taskId: String) {
        viewModelScope.launch {
            val current = taskRepository.getTaskById(taskId) ?: return@launch
            val (nextStatus, nextResolvedAt, snackbarKind) = when (current.status) {
                TaskStatus.DONE -> Triple(TaskStatus.OPEN, null, SnackbarKind.TASK_REOPENED)
                TaskStatus.OPEN, TaskStatus.CROSSED_OUT -> Triple(
                    TaskStatus.DONE,
                    clockProvider.now(),
                    SnackbarKind.TASK_DONE
                )
                TaskStatus.MIGRATED -> return@launch
            }
            taskRepository.upsertTask(
                current.copy(
                    status = nextStatus,
                    resolvedAt = nextResolvedAt
                )
            )
            _effects.emit(
                JournalEffect.ShowUndoSnackbar(
                    kind = snackbarKind,
                    undoAction = UndoAction.RestoreTask(current)
                )
            )
        }
    }

    private fun toggleCrossedOut(taskId: String) {
        viewModelScope.launch {
            val current = taskRepository.getTaskById(taskId) ?: return@launch
            val (nextStatus, nextResolvedAt, snackbarKind) = when (current.status) {
                TaskStatus.CROSSED_OUT -> Triple(TaskStatus.OPEN, null, SnackbarKind.TASK_RESTORED)
                TaskStatus.OPEN, TaskStatus.DONE -> Triple(
                    TaskStatus.CROSSED_OUT,
                    clockProvider.now(),
                    SnackbarKind.TASK_CROSSED_OUT
                )
                TaskStatus.MIGRATED -> return@launch
            }
            if (editingTaskId.value == taskId) {
                editingTaskId.value = null
            }
            taskRepository.upsertTask(
                current.copy(
                    status = nextStatus,
                    resolvedAt = nextResolvedAt
                )
            )
            _effects.emit(
                JournalEffect.ShowUndoSnackbar(
                    kind = snackbarKind,
                    undoAction = UndoAction.RestoreTask(current)
                )
            )
        }
    }

    private fun saveEdits(
        taskId: String,
        newTitle: String,
        targetDate: java.time.LocalDate?
    ) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return

        editingTaskId.value = null
        viewModelScope.launch {
            val current = taskRepository.getTaskById(taskId) ?: return@launch
            taskRepository.upsertTask(
                current.copy(
                    title = trimmed,
                    targetDate = targetDate
                )
            )
        }
    }

    private fun deleteTask(taskId: String) {
        if (editingTaskId.value == taskId) {
            editingTaskId.value = null
        }
        viewModelScope.launch {
            val current = taskRepository.getTaskById(taskId) ?: return@launch
            taskRepository.deleteTask(taskId)
            _effects.emit(
                JournalEffect.ShowUndoSnackbar(
                    kind = SnackbarKind.TASK_DELETED,
                    undoAction = UndoAction.RestoreTask(current)
                )
            )
        }
    }

    private fun performUndo(action: UndoAction) {
        viewModelScope.launch {
            when (action) {
                is UndoAction.RestoreTask -> taskRepository.upsertTask(action.snapshot)
            }
        }
    }
}
