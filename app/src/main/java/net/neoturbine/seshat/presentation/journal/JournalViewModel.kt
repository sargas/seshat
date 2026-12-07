package net.neoturbine.seshat.presentation.journal

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.neoturbine.seshat.domain.model.FeedOrdering
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.MonthFeed
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DefaultDispatcherProvider
import net.neoturbine.seshat.domain.port.DispatcherProvider
import net.neoturbine.seshat.domain.port.QuickCaptureDraftRepository
import net.neoturbine.seshat.domain.port.RolloverDraftRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@OptIn(ExperimentalCoroutinesApi::class)
class JournalViewModel(
    private val taskRepository: TaskRepository,
    buildMonthFeedUseCase: BuildMonthFeedUseCase,
    private val clockProvider: ClockProvider,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val connectivityRepository: ConnectivityRepository? = null,
    rolloverDraftRepository: RolloverDraftRepository? = null,
    quickCaptureDraftRepository: QuickCaptureDraftRepository? = null,
    dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val savedStateHandle: SavedStateHandle? = null,
) : ViewModel() {
    // Kept outside `uiState`'s combine pipeline so typing in Quick Capture never re-runs
    // BuildMonthFeedUseCase or recomposes the Feed/Reflection LazyColumn.
    private val captureDraftController =
        QuickCaptureDraftController(
            scope = viewModelScope,
            draftRepository = quickCaptureDraftRepository,
        )
    val captureText: StateFlow<String> = captureDraftController.captureText

    private val fallbackEditingTaskId = MutableStateFlow<String?>(null)
    private val editingTaskId: StateFlow<String?> =
        savedStateHandle?.getStateFlow<String?>(KEY_EDITING_TASK_ID, null)
            ?: fallbackEditingTaskId.asStateFlow()
    private val clockRefreshTick = MutableStateFlow(0L)
    private val retryTrigger = MutableStateFlow(0L)
    private val taskMutationMutexes = ConcurrentHashMap<String, Mutex>()

    private val _effects = Channel<JournalEffect>(Channel.BUFFERED)
    val effects: Flow<JournalEffect> = _effects.receiveAsFlow()

    private val offlineFlow: Flow<Boolean> =
        connectivityRepository?.observeIsOffline() ?: flowOf(false)

    private val rolloverDraftFlow: Flow<RolloverDraft> =
        rolloverDraftRepository?.observeDraft() ?: flowOf(RolloverDraft.EMPTY)

    // Single shared metadata stream so both Feed/Reflection UI and mutations (Daily Reflection,
    // Undo guards) reuse one Firestore snapshot listener instead of attaching transient `.first()` ones.
    private val journalMetaFlow: SharedFlow<MetaEmission> =
        retryTrigger
            .flatMapLatest { attempt ->
                taskRepository
                    .observeJournalMeta()
                    .map { meta -> MetaEmission(attempt = attempt, result = Result.success(meta)) }
                    .catch { error ->
                        rethrowIfPureCancellation(error)
                        emit(MetaEmission(attempt = attempt, result = Result.failure(error)))
                    }
            }.shareIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                replay = 1,
            )

    @Volatile
    private var latestActiveTasksById: Map<String, Task> = emptyMap()

    private fun initialUiState(
        isLoading: Boolean,
        hasLoadError: Boolean = false,
    ): JournalUiState {
        val today = clockProvider.today()
        val initialMonth = YearMonth.from(today)
        val emptyFeed =
            MonthFeed(
                activeMonth = initialMonth,
                dailyLogs = emptyList(),
                monthlySpread = emptyList(),
                openTaskCount = 0,
            )
        return JournalUiState(
            activeYearMonth = initialMonth,
            today = today,
            pendingRolloverTarget = null,
            feed = emptyFeed,
            reflectionFeed = emptyFeed,
            editingTask = null,
            isLoading = isLoading,
            isOffline = connectivityRepository?.isCurrentlyOffline() ?: false,
            hasLoadError = hasLoadError,
        )
    }

    val uiState: StateFlow<JournalUiState> =
        retryTrigger
            .flatMapLatest { attempt ->
                val attemptMetaFlow: Flow<JournalMeta> =
                    journalMetaFlow
                        .filter { it.attempt == attempt }
                        .map { it.result.getOrThrow() }

                val builtFeedsFlow: Flow<BuiltFeeds> =
                    attemptMetaFlow
                        .map { it.activeYearMonth }
                        .distinctUntilChanged()
                        .flatMapLatest { activeMonth ->
                            taskRepository
                                .observeActiveMonthTasks(activeMonth)
                                .onEach { tasks -> latestActiveTasksById = tasks.associateBy { it.id } }
                                .map { tasks -> activeMonth to tasks }
                        }.map { (activeMonth, tasks) ->
                            BuiltFeeds(
                                activeMonth = activeMonth,
                                tasks = tasks,
                                feed =
                                    buildMonthFeedUseCase(
                                        activeMonth = activeMonth,
                                        tasks = tasks,
                                        ordering = FeedOrdering.NEWEST_FIRST,
                                    ),
                                reflectionFeed =
                                    buildMonthFeedUseCase(
                                        activeMonth = activeMonth,
                                        tasks = tasks,
                                        ordering = FeedOrdering.OLDEST_FIRST,
                                    ),
                            )
                        }.flowOn(dispatcherProvider.default)

                val reflectionMetaAndDraftFlow: Flow<ReflectionMetaAndDraft> =
                    combine(
                        attemptMetaFlow.map { it.lastDailyReflectionDate }.distinctUntilChanged(),
                        rolloverDraftFlow,
                    ) { lastDailyReflectionDate, rolloverDraft ->
                        ReflectionMetaAndDraft(
                            lastDailyReflectionDate = lastDailyReflectionDate,
                            rolloverDraft = rolloverDraft,
                        )
                    }

                combine(
                    builtFeedsFlow,
                    reflectionMetaAndDraftFlow,
                    editingTaskId,
                    clockRefreshTick,
                    offlineFlow,
                ) { builtFeeds, metaAndDraft, selectedEditId, _, isOffline ->
                    val editingTask = selectedEditId?.let { id -> builtFeeds.tasks.firstOrNull { it.id == id } }
                    val today = clockProvider.today()
                    val currentMonth = YearMonth.from(today)
                    val pendingTarget = if (currentMonth.isAfter(builtFeeds.activeMonth)) currentMonth else null
                    val hasDraftInProgress =
                        pendingTarget != null &&
                            !metaAndDraft.rolloverDraft.isEmpty &&
                            builtFeeds.tasks.any { task ->
                                task.activeMonth.isBefore(pendingTarget) &&
                                    task.status == TaskStatus.OPEN &&
                                    task.id in metaAndDraft.rolloverDraft.entries
                            }

                    JournalUiState(
                        activeYearMonth = builtFeeds.activeMonth,
                        today = today,
                        pendingRolloverTarget = pendingTarget,
                        hasRolloverDraftInProgress = hasDraftInProgress,
                        lastDailyReflectionDate = metaAndDraft.lastDailyReflectionDate,
                        feed = builtFeeds.feed,
                        reflectionFeed = builtFeeds.reflectionFeed,
                        editingTask = editingTask,
                        isLoading = false,
                        isOffline = isOffline,
                        hasLoadError = false,
                    )
                }.onStart {
                    if (attempt > 0L) {
                        emit(initialUiState(isLoading = true))
                    }
                }.catch { error ->
                    rethrowIfPureCancellation(error)
                    emit(initialUiState(isLoading = false, hasLoadError = true))
                }
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = initialUiState(isLoading = true),
            )

    // Isolated editing-task stream so TaskEditorBottomSheet host does not recompose on unrelated feed updates.
    val editingTask: StateFlow<Task?> =
        uiState
            .map { it.editingTask }
            .distinctUntilChanged()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = null,
            )

    fun onIntent(intent: JournalIntent) {
        when (intent) {
            is JournalIntent.CaptureTextChanged -> {
                captureDraftController.onTextChanged(intent.value)
            }

            JournalIntent.FlushCaptureDraft -> {
                captureDraftController.flushPendingDraft()
            }

            JournalIntent.SubmitCapture -> {
                submitCapture()
            }

            is JournalIntent.ToggleTaskDone -> {
                toggleDone(intent.taskId)
            }

            is JournalIntent.ToggleTaskCrossedOut -> {
                toggleCrossedOut(intent.taskId)
            }

            is JournalIntent.OpenTaskEditor -> {
                setEditingTaskId(intent.taskId)
            }

            JournalIntent.DismissTaskEditor -> {
                setEditingTaskId(null)
            }

            is JournalIntent.SaveTaskEdits -> {
                saveEdits(
                    taskId = intent.taskId,
                    newTitle = intent.newTitle,
                    targetDate = intent.targetDate,
                )
            }

            is JournalIntent.DeleteTask -> {
                deleteTask(intent.taskId)
            }

            JournalIntent.CompleteDailyReflection -> {
                completeDailyReflection()
            }

            is JournalIntent.PerformUndo -> {
                performUndo(intent.action)
            }

            JournalIntent.RefreshClock -> {
                clockRefreshTick.value = clockRefreshTick.value + 1
            }

            JournalIntent.RetryLoad -> {
                retryTrigger.value = retryTrigger.value + 1
            }

            is JournalIntent.NotifyRolloverCompleted -> {
                viewModelScope.launch {
                    _effects.send(JournalEffect.ShowRolloverCompletedSnackbar(intent.targetMonth))
                }
            }
        }
    }

    private fun submitCapture() {
        val trimmed = captureDraftController.consumeForSubmit() ?: return

        viewModelScope.launch {
            val succeeded =
                runMutation {
                    // Stamp loggedDate from the submission clock and clamp activeMonth to at least
                    // activeYearMonth so westward travel / multi-device captures never vanish into
                    // a closed Archive month, while pre-rollover captures on the 1st of a new month
                    // still receive the new month and stay out of prior-month triage.
                    val today = clockProvider.today()
                    val activeMonth = maxOf(YearMonth.from(today), uiState.value.activeYearMonth)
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

    override fun onCleared() {
        savedStateHandle?.remove<String>(KEY_EDITING_TASK_ID)
    }

    private fun setEditingTaskId(taskId: String?) {
        if (savedStateHandle != null) {
            savedStateHandle[KEY_EDITING_TASK_ID] = taskId
        } else {
            fallbackEditingTaskId.value = taskId
        }
    }

    private suspend fun <T> withTaskLock(
        taskId: String,
        block: suspend () -> T,
    ): T {
        val mutex = taskMutationMutexes.computeIfAbsent(taskId) { Mutex() }
        return mutex.withLock { block() }
    }

    private suspend fun findTask(taskId: String): Task? =
        latestActiveTasksById[taskId] ?: taskRepository.getTaskById(taskId)

    private fun toggleDone(taskId: String) {
        viewModelScope.launch {
            withTaskLock(taskId) {
                runMutation {
                    val current = findTask(taskId) ?: return@runMutation
                    val (nextStatus, nextResolvedAt, snackbarKind) =
                        when (current.status) {
                            TaskStatus.DONE -> {
                                Triple(TaskStatus.OPEN, null, SnackbarKind.TASK_REOPENED)
                            }

                            TaskStatus.OPEN, TaskStatus.CROSSED_OUT -> {
                                Triple(
                                    TaskStatus.DONE,
                                    clockProvider.now(),
                                    SnackbarKind.TASK_DONE,
                                )
                            }

                            TaskStatus.MIGRATED -> {
                                return@runMutation
                            }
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
                    latestActiveTasksById = latestActiveTasksById + (updated.id to updated)
                    _effects.send(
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
    }

    private fun toggleCrossedOut(taskId: String) {
        viewModelScope.launch {
            withTaskLock(taskId) {
                runMutation {
                    val current = findTask(taskId) ?: return@runMutation
                    val (nextStatus, nextResolvedAt, snackbarKind) =
                        when (current.status) {
                            TaskStatus.CROSSED_OUT -> {
                                Triple(TaskStatus.OPEN, null, SnackbarKind.TASK_RESTORED)
                            }

                            TaskStatus.OPEN, TaskStatus.DONE -> {
                                Triple(
                                    TaskStatus.CROSSED_OUT,
                                    clockProvider.now(),
                                    SnackbarKind.TASK_CROSSED_OUT,
                                )
                            }

                            TaskStatus.MIGRATED -> {
                                return@runMutation
                            }
                        }
                    if (editingTaskId.value == taskId) {
                        setEditingTaskId(null)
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
                    latestActiveTasksById = latestActiveTasksById + (updated.id to updated)
                    _effects.send(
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
    }

    private fun saveEdits(
        taskId: String,
        newTitle: String,
        targetDate: java.time.LocalDate?,
    ) {
        val trimmed = newTitle.trim().take(Task.MAX_TITLE_LENGTH)
        if (trimmed.isEmpty()) return

        setEditingTaskId(null)
        viewModelScope.launch {
            withTaskLock(taskId) {
                runMutation {
                    val current = findTask(taskId) ?: return@runMutation
                    val updated =
                        current.copy(
                            title = trimmed,
                            targetDate = targetDate,
                        )
                    taskRepository.updateTask(
                        existing = current,
                        updated = updated,
                    )
                    latestActiveTasksById = latestActiveTasksById + (updated.id to updated)
                }
            }
        }
    }

    private fun deleteTask(taskId: String) {
        if (editingTaskId.value == taskId) {
            setEditingTaskId(null)
        }
        viewModelScope.launch {
            withTaskLock(taskId) {
                runMutation {
                    val current = findTask(taskId) ?: return@runMutation
                    taskRepository.deleteTask(taskId)
                    latestActiveTasksById = latestActiveTasksById - taskId
                    _effects.send(
                        JournalEffect.ShowUndoSnackbar(
                            kind = SnackbarKind.TASK_DELETED,
                            undoAction = UndoAction.RestoreTask(current),
                        ),
                    )
                }
            }
        }
    }

    private fun completeDailyReflection() {
        viewModelScope.launch {
            runMutation {
                val today = clockProvider.today()
                val meta = currentJournalMeta()
                // Monthly Reflection takes precedence and covers that day's reflection.
                if (YearMonth.from(today).isAfter(meta.activeYearMonth)) {
                    return@runMutation
                }
                val previousDate = meta.lastDailyReflectionDate
                if (previousDate != null && !previousDate.isBefore(today)) {
                    return@runMutation
                }
                taskRepository.setLastDailyReflectionDate(today)
                _effects.send(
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

    private fun performUndo(action: UndoAction) {
        viewModelScope.launch {
            when (action) {
                is UndoAction.RevertTaskStatus -> revertTaskStatus(action)
                is UndoAction.RestoreTask -> restoreTask(action)
                is UndoAction.RestoreDailyReflection -> restoreDailyReflection(action)
            }
        }
    }

    private suspend fun revertTaskStatus(action: UndoAction.RevertTaskStatus) {
        withTaskLock(action.taskId) {
            runMutation {
                // Guard against reverting a task in an already-closed archive month.
                val currentActiveMonth = currentJournalMeta().activeYearMonth
                if (action.activeMonth.isBefore(currentActiveMonth)) return@runMutation

                val latest = findTask(action.taskId) ?: return@runMutation
                if (latest.activeMonth.isBefore(currentActiveMonth) || latest.status == TaskStatus.MIGRATED) {
                    return@runMutation
                }
                if (latest.status == action.previousStatus && latest.resolvedAt == action.previousResolvedAt) {
                    return@runMutation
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
                latestActiveTasksById = latestActiveTasksById + (updated.id to updated)
            }
        }
    }

    private suspend fun restoreTask(action: UndoAction.RestoreTask) {
        withTaskLock(action.snapshot.id) {
            runMutation {
                // Guard against restoring a snapshot into an already-closed archive month.
                val currentActiveMonth = currentJournalMeta().activeYearMonth
                if (!action.snapshot.activeMonth.isBefore(currentActiveMonth)) {
                    taskRepository.upsertTask(action.snapshot)
                    latestActiveTasksById = latestActiveTasksById + (action.snapshot.id to action.snapshot)
                }
            }
        }
    }

    private suspend fun restoreDailyReflection(action: UndoAction.RestoreDailyReflection) {
        runMutation {
            val today = clockProvider.today()
            val meta = currentJournalMeta()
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

    private suspend fun currentJournalMeta(): JournalMeta {
        val currentAttempt = retryTrigger.value
        return journalMetaFlow
            .first { it.attempt == currentAttempt }
            .result
            .getOrThrow()
    }

    private suspend fun runMutation(block: suspend () -> Unit): Boolean =
        try {
            block()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _effects.send(JournalEffect.ShowStorageError)
            false
        }

    private fun rethrowIfPureCancellation(error: Throwable) {
        val nonCancellationCause =
            generateSequence(error) { it.cause }
                .firstOrNull { it !is CancellationException }
        if (nonCancellationCause == null && error is CancellationException) throw error
    }

    private data class MetaEmission(
        val attempt: Long,
        val result: Result<JournalMeta>,
    )

    private data class BuiltFeeds(
        val activeMonth: YearMonth,
        val tasks: List<Task>,
        val feed: MonthFeed,
        val reflectionFeed: MonthFeed,
    )

    private data class ReflectionMetaAndDraft(
        val lastDailyReflectionDate: LocalDate?,
        val rolloverDraft: RolloverDraft,
    )

    internal companion object {
        const val KEY_EDITING_TASK_ID = "editing_task_id"
    }
}
