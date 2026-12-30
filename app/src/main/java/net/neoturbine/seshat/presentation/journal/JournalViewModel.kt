package net.neoturbine.seshat.presentation.journal

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import net.neoturbine.seshat.domain.model.FeedOrdering
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.MonthFeed
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.hasMatchingRolloverDraft
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.ReflectionStatusObserver
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.port.UserDraftsRepository
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class JournalViewModel(
    private val taskRepository: TaskRepository,
    buildMonthFeedUseCase: BuildMonthFeedUseCase,
    evaluateReflectionStatusUseCase: EvaluateReflectionStatusUseCase = EvaluateReflectionStatusUseCase(),
    private val clockProvider: ClockProvider,
    private val connectivityRepository: ConnectivityRepository,
    userDraftsRepository: UserDraftsRepository,
    private val savedStateHandle: SavedStateHandle,
    reflectionStatusObserver: ReflectionStatusObserver = ReflectionStatusObserver.NoOp,
    idGenerator: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {
    // Kept outside `uiState`'s combine pipeline so typing in Quick Capture never re-runs
    // BuildMonthFeedUseCase or recomposes the Feed/Reflection LazyColumn.
    private val captureDraftController =
        QuickCaptureDraftController(
            scope = viewModelScope,
            userDraftsRepository = userDraftsRepository,
        )
    val captureText: StateFlow<String> = captureDraftController.captureText

    private val editingTaskId: StateFlow<String?> =
        savedStateHandle.getStateFlow<String?>(KEY_EDITING_TASK_ID, null)
    private val clockRefreshTick = MutableStateFlow(0L)
    private val retryTrigger = MutableStateFlow(0L)

    private val _effects = Channel<JournalEffect>(Channel.BUFFERED)
    val effects: Flow<JournalEffect> = _effects.receiveAsFlow()

    private val offlineFlow: Flow<Boolean> = connectivityRepository.observeIsOffline()
    private val rolloverDraftFlow: Flow<RolloverDraft> = userDraftsRepository.observeRolloverDraft()

    @Volatile
    private var latestJournalMeta: JournalMeta? = null

    @Volatile
    private var latestPriorOpenTasks: List<Task> = emptyList()

    private val activeTasksById = MutableStateFlow<Map<String, Task>>(emptyMap())
    private var lastNotifiedReflectionStatus: ReflectionStatus? = null

    private val mutationController =
        JournalMutationController(
            scope = viewModelScope,
            taskRepository = taskRepository,
            evaluateReflectionStatusUseCase = evaluateReflectionStatusUseCase,
            clockProvider = clockProvider,
            captureDraftController = captureDraftController,
            stateAccess =
                JournalMutationStateAccess(
                    activeTasksById = activeTasksById,
                    currentJournalMeta = ::currentJournalMeta,
                    currentPriorOpenTasks = { latestPriorOpenTasks },
                    currentActiveYearMonth = { uiState.value.activeYearMonth },
                    dismissEditingTaskIfMatching = { id ->
                        if (editingTaskId.value == id) setEditingTaskId(null)
                    },
                    sendEffect = _effects::send,
                ),
            idGenerator = idGenerator,
        )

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
            )
        return JournalUiState(
            activeYearMonth = initialMonth,
            today = today,
            pendingRolloverTarget = null,
            feed = emptyFeed,
            reflectionFeed = emptyFeed,
            isLoading = isLoading,
            isOffline = connectivityRepository.isCurrentlyOffline(),
            hasLoadError = hasLoadError,
        )
    }

    private val uiStateSnapshots: StateFlow<UiStateSnapshot> =
        retryTrigger
            .flatMapLatest { attempt ->
                // Share one metadata listener across Feed/Reflection projections and cache the latest
                // emission so Daily Reflection and Undo guards reuse it without extra listeners.
                val metaResultFlow: SharedFlow<Result<JournalMeta>> =
                    taskRepository
                        .observeJournalMeta()
                        .onEach { meta -> latestJournalMeta = meta }
                        .map { meta -> Result.success(meta) }
                        .catch { error ->
                            emit(Result.failure(error))
                        }.shareIn(
                            scope = viewModelScope,
                            started = SharingStarted.WhileSubscribed(),
                            replay = 1,
                        )
                val attemptMetaFlow: Flow<JournalMeta> = metaResultFlow.map { it.getOrThrow() }

                val builtFeedsFlow: Flow<BuiltFeeds> =
                    attemptMetaFlow
                        .map { it.activeYearMonth }
                        .distinctUntilChanged()
                        .flatMapLatest { activeMonth ->
                            combine(
                                taskRepository
                                    .observeActiveMonthTasks(activeMonth)
                                    .onEach { tasks -> activeTasksById.value = tasks.associateBy { it.id } },
                                taskRepository
                                    .observeOpenTasksBeforeMonth(activeMonth)
                                    .onEach { priorTasks -> latestPriorOpenTasks = priorTasks },
                            ) { activeTasks, priorOpenTasks ->
                                Triple(activeMonth, activeTasks, priorOpenTasks)
                            }
                        }.map { (activeMonth, tasks, priorOpenTasks) ->
                            BuiltFeeds(
                                activeMonth = activeMonth,
                                tasks = tasks,
                                priorOpenTasks = priorOpenTasks,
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
                        }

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
                    clockRefreshTick,
                    offlineFlow,
                ) { builtFeeds, metaAndDraft, refreshTick, isOffline ->
                    val today = clockProvider.today()
                    val eligibility =
                        evaluateReflectionStatusUseCase.evaluateDetailed(
                            today = today,
                            meta =
                                JournalMeta(
                                    activeYearMonth = builtFeeds.activeMonth,
                                    lastDailyReflectionDate = metaAndDraft.lastDailyReflectionDate,
                                ),
                            activeTasks = builtFeeds.tasks,
                            priorOpenTasks = builtFeeds.priorOpenTasks,
                        )
                    val pendingTarget = eligibility.pendingRolloverTarget
                    val hasLateSyncedPriorOpenTasks = eligibility.hasLateSyncedPriorOpenTasks
                    val hasDraftInProgress =
                        hasMatchingRolloverDraft(
                            draft = metaAndDraft.rolloverDraft,
                            eligibility = eligibility,
                            activeTasks = builtFeeds.tasks,
                            priorOpenTasks = builtFeeds.priorOpenTasks,
                        )

                    UiStateSnapshot(
                        state =
                            JournalUiState(
                                activeYearMonth = builtFeeds.activeMonth,
                                today = today,
                                pendingRolloverTarget = pendingTarget,
                                hasLateSyncedPriorOpenTasks = hasLateSyncedPriorOpenTasks,
                                hasRolloverDraftInProgress = hasDraftInProgress,
                                lastDailyReflectionDate = metaAndDraft.lastDailyReflectionDate,
                                reflectionStatus = eligibility.status,
                                feed = builtFeeds.feed,
                                reflectionFeed = builtFeeds.reflectionFeed,
                                isLoading = false,
                                isOffline = isOffline,
                                hasLoadError = false,
                            ),
                        refreshTick = refreshTick,
                    )
                }.onStart {
                    if (attempt > 0L) {
                        emit(UiStateSnapshot(initialUiState(isLoading = true), clockRefreshTick.value))
                    }
                }.catch { _ ->
                    latestJournalMeta = null
                    activeTasksById.value = emptyMap()
                    latestPriorOpenTasks = emptyList()
                    emit(
                        UiStateSnapshot(
                            initialUiState(isLoading = false, hasLoadError = true),
                            clockRefreshTick.value,
                        ),
                    )
                }
            }.onEach { snapshot ->
                val state = snapshot.state
                if (!state.isLoading && !state.hasLoadError && state.reflectionStatus != lastNotifiedReflectionStatus) {
                    lastNotifiedReflectionStatus = state.reflectionStatus
                    reflectionStatusObserver.onReflectionStatusChanged(state.reflectionStatus)
                }
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = UiStateSnapshot(initialUiState(isLoading = true), 0L),
            )

    val uiState: StateFlow<JournalUiState> =
        uiStateSnapshots
            .map { it.state }
            .distinctUntilChanged()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = initialUiState(isLoading = true),
            )

    // Isolated editing-task stream so opening/dismissing TaskEditorBottomSheet never emits
    // JournalUiState or recomposes Feed/Daily Reflection lists.
    val editingTask: StateFlow<Task?> =
        combine(editingTaskId, activeTasksById) { selectedId, tasksById ->
            selectedId?.let(tasksById::get)
        }.distinctUntilChanged()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = null,
            )

    internal suspend fun refreshClockAndAwaitState(): JournalUiState {
        val targetTick = clockRefreshTick.value + 1L
        clockRefreshTick.value = targetTick
        return uiStateSnapshots
            .first { snapshot ->
                !snapshot.state.isLoading &&
                    (snapshot.state.hasLoadError || snapshot.refreshTick >= targetTick)
            }.state
    }

    fun onIntent(intent: JournalIntent) {
        when (intent) {
            is JournalIntent.CaptureTextChanged -> {
                captureDraftController.onTextChanged(intent.value)
            }

            JournalIntent.FlushCaptureDraft -> {
                captureDraftController.flushPendingDraft()
            }

            JournalIntent.SubmitCapture -> {
                mutationController.submitCapture()
            }

            is JournalIntent.ToggleTaskDone -> {
                mutationController.toggleTaskStatus(
                    taskId = intent.taskId,
                    targetStatus = TaskStatus.DONE,
                    setSnackbarKind = SnackbarKind.TASK_DONE,
                    reopenSnackbarKind = SnackbarKind.TASK_REOPENED,
                )
            }

            is JournalIntent.ToggleTaskCrossedOut -> {
                mutationController.toggleTaskStatus(
                    taskId = intent.taskId,
                    targetStatus = TaskStatus.CROSSED_OUT,
                    setSnackbarKind = SnackbarKind.TASK_CROSSED_OUT,
                    reopenSnackbarKind = SnackbarKind.TASK_RESTORED,
                    dismissEditorIfOpen = true,
                )
            }

            is JournalIntent.OpenTaskEditor -> {
                setEditingTaskId(intent.taskId)
            }

            JournalIntent.DismissTaskEditor -> {
                setEditingTaskId(null)
            }

            is JournalIntent.SaveTaskEdits -> {
                mutationController.saveEdits(
                    taskId = intent.taskId,
                    newTitle = intent.newTitle,
                    targetDate = intent.targetDate,
                )
            }

            is JournalIntent.DeleteTask -> {
                mutationController.deleteTask(intent.taskId)
            }

            JournalIntent.CompleteDailyReflection -> {
                mutationController.completeDailyReflection()
            }

            is JournalIntent.PerformUndo -> {
                mutationController.performUndo(intent.action)
            }

            JournalIntent.RefreshClock -> {
                clockRefreshTick.value = clockRefreshTick.value + 1
            }

            JournalIntent.RetryLoad -> {
                retryTrigger.value = retryTrigger.value + 1
            }
        }
    }

    override fun onCleared() {
        savedStateHandle.remove<String>(KEY_EDITING_TASK_ID)
    }

    private fun setEditingTaskId(taskId: String?) {
        savedStateHandle[KEY_EDITING_TASK_ID] = taskId
    }

    private suspend fun currentJournalMeta(): JournalMeta =
        latestJournalMeta ?: taskRepository.observeJournalMeta().first().also { latestJournalMeta = it }

    private data class BuiltFeeds(
        val activeMonth: YearMonth,
        val tasks: List<Task>,
        val priorOpenTasks: List<Task>,
        val feed: MonthFeed,
        val reflectionFeed: MonthFeed,
    )

    private data class ReflectionMetaAndDraft(
        val lastDailyReflectionDate: LocalDate?,
        val rolloverDraft: RolloverDraft,
    )

    private data class UiStateSnapshot(
        val state: JournalUiState,
        val refreshTick: Long,
    )

    internal companion object {
        const val KEY_EDITING_TASK_ID = "editing_task_id"
    }
}
