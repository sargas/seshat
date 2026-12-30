package net.neoturbine.seshat.presentation.rollover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.RolloverExecutionResult
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.port.UserDraftsRepository
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.presentation.RetryableSharedStream
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class MonthlyReflectionViewModel(
    private val taskRepository: TaskRepository,
    private val buildRolloverQueueUseCase: BuildRolloverQueueUseCase,
    private val executeMonthlyReflectionUseCase: ExecuteMonthlyReflectionUseCase,
    private val clockProvider: ClockProvider,
    private val connectivityRepository: ConnectivityRepository,
    userDraftsRepository: UserDraftsRepository,
) : ViewModel() {
    private val _uiState =
        MutableStateFlow(
            run {
                val initialToday = clockProvider.today()
                val initialMonth = YearMonth.from(initialToday)
                MonthlyReflectionUiState(
                    closingYearMonth = initialMonth,
                    targetYearMonth = initialMonth,
                    today = initialToday,
                    items = emptyList(),
                    isLoading = true,
                    isOffline = connectivityRepository.isCurrentlyOffline(),
                )
            },
        )
    val uiState: StateFlow<MonthlyReflectionUiState> = _uiState.asStateFlow()

    private val _effects = Channel<MonthlyReflectionEffect>(Channel.BUFFERED)
    val effects: Flow<MonthlyReflectionEffect> = _effects.receiveAsFlow()

    private val draftController =
        RolloverDraftController(
            scope = viewModelScope,
            userDraftsRepository = userDraftsRepository,
            readCurrentItems = { _uiState.value.items },
        )

    private enum class Phase { LOADING, LOAD_FAILED, READY, COMMITTING, COMPLETED }

    private data class LoadRequest(
        val id: Long,
        val showLoading: Boolean,
        val retryFailedMeta: Boolean,
    )

    private sealed interface ExternalCompletionWatch {
        data class Advance(
            val targetYearMonth: YearMonth,
        ) : ExternalCompletionWatch

        data class Recovery(
            val targetYearMonth: YearMonth,
        ) : ExternalCompletionWatch
    }

    private val metaStream =
        RetryableSharedStream(scope = viewModelScope, started = SharingStarted.Eagerly) {
            taskRepository.observeJournalMeta()
        }

    private val phase = MutableStateFlow(Phase.LOADING)
    private val loadRequests =
        MutableStateFlow<LoadRequest?>(
            LoadRequest(id = 0L, showLoading = true, retryFailedMeta = false),
        )

    init {
        observeConnectivity()
        observeExternalCompletion()
        viewModelScope.launch {
            loadRequests.collectLatest { request ->
                if (request != null) {
                    runLoadRequest(request)
                }
            }
        }
    }

    private fun externalCompletionWatch(
        currentPhase: Phase,
        state: MonthlyReflectionUiState,
    ): ExternalCompletionWatch? =
        when {
            currentPhase != Phase.READY -> null
            state.isLoading || state.isCommitting || state.error == RolloverError.LOAD_FAILED -> null
            !state.isRolloverEligible -> null
            state.mode == RolloverMode.MONTHLY_ADVANCE -> ExternalCompletionWatch.Advance(state.targetYearMonth)
            state.items.isNotEmpty() -> ExternalCompletionWatch.Recovery(state.targetYearMonth)
            else -> null
        }

    private fun observeExternalCompletion() {
        viewModelScope.launch {
            combine(phase, _uiState, ::externalCompletionWatch)
                .distinctUntilChanged()
                .flatMapLatest { watch ->
                    when (watch) {
                        null -> {
                            emptyFlow()
                        }

                        is ExternalCompletionWatch.Advance -> {
                            metaStream.values.mapNotNull { metaResult ->
                                metaResult
                                    .getOrNull()
                                    ?.activeYearMonth
                                    ?.takeIf { activeMonth -> !watch.targetYearMonth.isAfter(activeMonth) }
                                    ?.let { activeMonth -> activeMonth to RolloverMode.MONTHLY_ADVANCE }
                            }
                        }

                        is ExternalCompletionWatch.Recovery -> {
                            taskRepository
                                .observeOpenTasksBeforeMonth(beforeMonth = watch.targetYearMonth)
                                .catch { error ->
                                    if (error is CancellationException) throw error
                                }.filter { it.isEmpty() }
                                .map { _uiState.value.closingYearMonth to RolloverMode.LATE_SYNCED_RECOVERY }
                        }
                    }
                }.collect { (activeYearMonth, completedMode) ->
                    if (phase.value == Phase.READY) {
                        triggerExternalCompletion(
                            activeYearMonth = activeYearMonth,
                            completedMode = completedMode,
                        )
                    }
                }
        }
    }

    private fun observeConnectivity() {
        viewModelScope.launch {
            var wasOffline = connectivityRepository.isCurrentlyOffline()
            connectivityRepository.observeIsOffline().collect { isOffline ->
                _uiState.update { it.copy(isOffline = isOffline) }
                val reconnected = wasOffline && !isOffline
                if (reconnected && phase.value == Phase.READY) {
                    requestLoad(showLoading = false, retryFailedMeta = true)
                }
                wasOffline = isOffline
            }
        }
    }

    private fun isLoadBlocked(): Boolean = phase.value == Phase.COMMITTING || phase.value == Phase.COMPLETED

    private fun requestLoad(
        showLoading: Boolean = true,
        retryFailedMeta: Boolean = false,
    ) {
        if (isLoadBlocked()) return
        if (showLoading) {
            phase.value = Phase.LOADING
            _uiState.update { it.copy(isLoading = true, error = null) }
        }
        loadRequests.update { current ->
            LoadRequest(
                id = (current?.id ?: 0L) + 1L,
                showLoading = showLoading,
                retryFailedMeta = retryFailedMeta,
            )
        }
    }

    private suspend fun runLoadRequest(request: LoadRequest) {
        try {
            loadRolloverQueue(request)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (isLoadBlocked()) return
            phase.value = Phase.LOAD_FAILED
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isCommitting = false,
                    error = RolloverError.LOAD_FAILED,
                )
            }
        }
    }

    private suspend fun loadRolloverQueue(request: LoadRequest) {
        val previousState = _uiState.value
        val wasEligibleBeforeRefresh = previousState.isRolloverEligible
        val activeMonth = metaStream.awaitLatest(retryIfFailed = request.retryFailedMeta).activeYearMonth
        if (isLoadBlocked()) return
        val today = clockProvider.today()
        val currentCalendarMonth = YearMonth.from(today)
        val isOffline = connectivityRepository.isCurrentlyOffline()

        val mode =
            if (currentCalendarMonth.isAfter(activeMonth)) {
                RolloverMode.MONTHLY_ADVANCE
            } else {
                RolloverMode.LATE_SYNCED_RECOVERY
            }
        val targetMonth = if (mode == RolloverMode.MONTHLY_ADVANCE) currentCalendarMonth else activeMonth

        val priorOpenTasks = taskRepository.getOpenTasksBeforeMonth(beforeMonth = targetMonth)
        if (isLoadBlocked()) return
        val queue = buildRolloverQueueUseCase(targetMonth = targetMonth, tasks = priorOpenTasks)

        if (mode == RolloverMode.LATE_SYNCED_RECOVERY && queue.isEmpty()) {
            handleEmptyRecoveryQueue(
                activeMonth = activeMonth,
                targetMonth = targetMonth,
                today = today,
                isOffline = isOffline,
                wasEligibleBeforeRefresh = wasEligibleBeforeRefresh,
                previousMode = previousState.mode,
            )
            return
        }

        val inMemoryItems = if (!request.showLoading && phase.value == Phase.READY) _uiState.value.items else null
        val savedDraft = draftController.loadDraftForMerge(inMemoryItems = inMemoryItems)
        if (isLoadBlocked()) return
        val mergedItems = mergeQueueWithDraft(queue = queue, draft = savedDraft, today = today)
        val prunedDraft = RolloverDraftController.buildDraftFromItems(mergedItems)

        _uiState.value =
            MonthlyReflectionUiState(
                closingYearMonth = activeMonth,
                targetYearMonth = targetMonth,
                today = today,
                mode = mode,
                items = mergedItems,
                isLoading = false,
                isOffline = isOffline,
            )
        draftController.unlockAfterLoad(persistIfChanged = prunedDraft != savedDraft)
        if (isLoadBlocked()) return
        phase.value = Phase.READY
    }

    private suspend fun handleEmptyRecoveryQueue(
        activeMonth: YearMonth,
        targetMonth: YearMonth,
        today: LocalDate,
        isOffline: Boolean,
        wasEligibleBeforeRefresh: Boolean,
        previousMode: RolloverMode,
    ) {
        if (wasEligibleBeforeRefresh) {
            triggerExternalCompletion(activeYearMonth = activeMonth, completedMode = previousMode)
            return
        }
        if (!isOffline) draftController.clearAfterCompletion()
        if (isLoadBlocked()) return
        _uiState.value =
            MonthlyReflectionUiState(
                closingYearMonth = activeMonth,
                targetYearMonth = targetMonth,
                today = today,
                mode = RolloverMode.LATE_SYNCED_RECOVERY,
                items = emptyList(),
                isLoading = false,
                isOffline = isOffline,
            )
        phase.value = Phase.READY
    }

    fun onIntent(intent: MonthlyReflectionIntent) {
        when (intent) {
            is MonthlyReflectionIntent.SelectChoice -> {
                updateItemAndState(intent.taskId) { it.copy(selectedChoice = intent.choice) }
                draftController.saveNow()
            }

            is MonthlyReflectionIntent.UpdateEditedTitle -> {
                val clamped = intent.text.take(Task.MAX_TITLE_LENGTH)
                updateItemAndState(intent.taskId) {
                    it.copy(selectedChoice = RolloverDraftChoice.EDIT_AND_CARRY, editedTitle = clamped)
                }
                draftController.scheduleSave()
            }

            is MonthlyReflectionIntent.UpdateEditedTargetDate -> {
                updateItemAndState(intent.taskId) {
                    it.copy(selectedChoice = RolloverDraftChoice.EDIT_AND_CARRY, editedTargetDate = intent.targetDate)
                }
                draftController.saveNow()
            }

            MonthlyReflectionIntent.CommitRollover -> {
                commitRollover()
            }

            MonthlyReflectionIntent.RetryLoad -> {
                requestLoad(retryFailedMeta = true)
            }

            MonthlyReflectionIntent.DismissError -> {
                _uiState.update { it.copy(error = null) }
            }

            MonthlyReflectionIntent.DismissSyncNotice -> {
                _uiState.update { it.copy(hasNewSyncedTasks = false) }
            }

            MonthlyReflectionIntent.FlushDraft -> {
                draftController.flush()
            }

            MonthlyReflectionIntent.RefreshClock -> {
                refreshClockIfNeeded()
            }
        }
    }

    private fun refreshClockIfNeeded() {
        if (phase.value != Phase.READY) return
        val current = _uiState.value
        val today = clockProvider.today()
        if (YearMonth.from(today).isAfter(current.targetYearMonth)) {
            requestLoad(showLoading = false)
        } else if (today != current.today) {
            _uiState.update { it.copy(today = today) }
        }
    }

    private fun updateItemAndState(
        taskId: String,
        transform: (RolloverTriageItem) -> RolloverTriageItem,
    ) {
        _uiState.update { state ->
            val updatedItems = state.items.map { if (it.task.id == taskId) transform(it) else it }
            val clearNotice = state.hasNewSyncedTasks && updatedItems.all { it.isValidDecision }
            state.copy(items = updatedItems, hasNewSyncedTasks = state.hasNewSyncedTasks && !clearNotice)
        }
    }

    private fun commitRollover() {
        val current = _uiState.value
        if (phase.value != Phase.READY || !current.canCommit) return

        val decisions =
            buildMap {
                current.items.forEach { item ->
                    val domainDecision = item.toDomainDecision() ?: return
                    put(item.task.id, domainDecision)
                }
            }

        draftController.cancelPending()
        phase.value = Phase.COMMITTING
        loadRequests.value = null
        _uiState.update { it.copy(isCommitting = true, error = null, hasNewSyncedTasks = false) }

        viewModelScope.launch {
            val result =
                try {
                    executeMonthlyReflectionUseCase(
                        closingMonth = current.closingYearMonth,
                        targetMonth = current.targetYearMonth,
                        decisions = decisions,
                        mode = current.mode,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _uiState.update { it.copy(isCommitting = false, error = RolloverError.COMMIT_FAILED) }
                    phase.value = Phase.READY
                    return@launch
                }

            handleExecutionResult(result = result, previousItems = current.items)
        }
    }

    private suspend fun handleExecutionResult(
        result: RolloverExecutionResult,
        previousItems: List<RolloverTriageItem>,
    ) {
        when (result) {
            is RolloverExecutionResult.Completed -> {
                phase.value = Phase.COMPLETED
                loadRequests.value = null
                draftController.clearAfterCompletion()
                _uiState.update {
                    it.copy(
                        closingYearMonth = result.targetMonth,
                        items = emptyList(),
                        isCommitting = false,
                        error = null,
                        hasNewSyncedTasks = false,
                    )
                }
                _effects.send(MonthlyReflectionEffect.RolloverCompleted(result.targetMonth, result.mode))
            }

            is RolloverExecutionResult.QueueOutdated -> {
                val today = clockProvider.today()
                val refreshedItems =
                    mergeQueueWithDraft(
                        queue = result.refreshedQueue,
                        draft = RolloverDraftController.buildDraftFromItems(previousItems),
                        today = today,
                    )
                _uiState.update {
                    it.copy(
                        closingYearMonth = result.closingMonth,
                        today = today,
                        items = refreshedItems,
                        isCommitting = false,
                        error = null,
                        hasNewSyncedTasks = true,
                    )
                }
                phase.value = Phase.READY
                draftController.persistNow()
            }

            is RolloverExecutionResult.AlreadyUpToDate -> {
                triggerExternalCompletion(activeYearMonth = result.activeYearMonth, completedMode = _uiState.value.mode)
            }

            RolloverExecutionResult.Offline -> {
                _uiState.update { it.copy(isCommitting = false, isOffline = true, error = null) }
                phase.value = Phase.READY
            }
        }
    }

    private fun triggerExternalCompletion(
        activeYearMonth: YearMonth,
        completedMode: RolloverMode,
    ) {
        if (phase.getAndUpdate { Phase.COMPLETED } == Phase.COMPLETED) return
        loadRequests.value = null
        _uiState.update {
            it.copy(
                closingYearMonth = activeYearMonth,
                mode = RolloverMode.LATE_SYNCED_RECOVERY,
                items = emptyList(),
                isLoading = false,
                isCommitting = false,
                error = null,
                hasNewSyncedTasks = false,
            )
        }
        viewModelScope.launch {
            draftController.clearAfterCompletion()
            _effects.send(MonthlyReflectionEffect.AlreadyCompletedExternally(mode = completedMode))
        }
    }

    private fun mergeQueueWithDraft(
        queue: List<Task>,
        draft: RolloverDraft,
        today: LocalDate,
    ): List<RolloverTriageItem> =
        queue.map { task ->
            val defaultTargetDate = task.carryoverTargetDate(today)
            when (val saved = draft.entries[task.id]) {
                is RolloverDecision.EditAndCarryOver -> {
                    RolloverTriageItem(
                        task = task,
                        selectedChoice = RolloverDraftChoice.EDIT_AND_CARRY,
                        editedTitle = saved.newTitle.take(Task.MAX_TITLE_LENGTH),
                        editedTargetDate = saved.targetDate,
                    )
                }

                else -> {
                    RolloverTriageItem(
                        task = task,
                        selectedChoice =
                            when (saved) {
                                RolloverDecision.CarryOver -> RolloverDraftChoice.CARRY_OVER
                                RolloverDecision.MarkDone -> RolloverDraftChoice.MARK_DONE
                                RolloverDecision.CrossOut -> RolloverDraftChoice.CROSS_OUT
                                null -> null
                            },
                        editedTargetDate = defaultTargetDate,
                    )
                }
            }
        }
}
