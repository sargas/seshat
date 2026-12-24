package net.neoturbine.seshat.presentation.rollover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.RolloverExecutionResult
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.RolloverDraftRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.presentation.DebouncedDraftSaver
import net.neoturbine.seshat.presentation.runDraftIo
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class MonthlyReflectionViewModel(
    private val taskRepository: TaskRepository,
    private val buildRolloverQueueUseCase: BuildRolloverQueueUseCase,
    private val executeMonthlyReflectionUseCase: ExecuteMonthlyReflectionUseCase,
    private val clockProvider: ClockProvider,
    private val connectivityRepository: ConnectivityRepository,
    private val rolloverDraftRepository: RolloverDraftRepository,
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

    private val draftSaver =
        DebouncedDraftSaver(
            scope = viewModelScope,
            readLatest = { buildDraftFromItems(_uiState.value.items) },
            persist = rolloverDraftRepository::saveDraft,
            clearStore = rolloverDraftRepository::clearDraft,
            isEmpty = RolloverDraft::isEmpty,
            emptyValue = RolloverDraft.EMPTY,
        )

    private val metaRetryTrigger = MutableStateFlow(0L)
    private val sharedMetaFlow: SharedFlow<Pair<Long, Result<JournalMeta>>> =
        metaRetryTrigger
            .flatMapLatest { attempt ->
                taskRepository
                    .observeJournalMeta()
                    .map { attempt to Result.success(it) }
                    .catch { emit(attempt to Result.failure(it)) }
            }.shareIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                replay = 1,
            )

    private var loadQueueJob: Job? = null
    private var recoveryTasksObserverJob: Job? = null

    @Volatile
    private var hasLoadedQueue: Boolean = false

    @Volatile
    private var hasEmittedExternalCompletion: Boolean = false

    init {
        observeConnectivity()
        observeExternalAdvanceCompletion()
        loadRolloverQueue()
    }

    private fun observeExternalAdvanceCompletion() {
        viewModelScope.launch {
            val advanceCheckFlow =
                _uiState
                    .map { state ->
                        ExternalAdvanceCheckState(
                            mode = state.mode,
                            isRolloverEligible = state.isRolloverEligible,
                            targetYearMonth = state.targetYearMonth,
                            isLoading = state.isLoading,
                            isCommitting = state.isCommitting,
                            hasLoadFailed = state.error == RolloverError.LOAD_FAILED,
                        )
                    }.distinctUntilChanged()

            combine(sharedMetaFlow, advanceCheckFlow) { (_, metaResult), check ->
                metaResult.getOrNull()?.activeYearMonth?.takeIf { activeMonth ->
                    hasLoadedQueue &&
                        !check.isLoading &&
                        !check.isCommitting &&
                        !check.hasLoadFailed &&
                        check.mode == RolloverMode.MONTHLY_ADVANCE &&
                        check.isRolloverEligible &&
                        !check.targetYearMonth.isAfter(activeMonth)
                }
            }.filterNotNull()
                .collect { activeMonth ->
                    triggerExternalCompletion(
                        activeYearMonth = activeMonth,
                        completedMode = RolloverMode.MONTHLY_ADVANCE,
                    )
                }
        }
    }

    private fun observeRecoveryExternalCompletion(targetMonth: YearMonth) {
        recoveryTasksObserverJob?.cancel()
        recoveryTasksObserverJob =
            viewModelScope.launch {
                val isCommittingFlow = _uiState.map { it.isCommitting }.distinctUntilChanged()
                val cleared =
                    combine(
                        taskRepository.observeOpenTasksBeforeMonth(beforeMonth = targetMonth),
                        isCommittingFlow,
                    ) { openTasks, _ -> openTasks }
                        .catch { /* Stream errors leave the screen interactive without crashing. */ }
                        .firstOrNull { openTasks ->
                            isExternallyCompletedInRecoveryMode(_uiState.value, openTasks)
                        }
                if (cleared != null && cleared.isEmpty()) {
                    triggerExternalCompletion(
                        activeYearMonth = _uiState.value.closingYearMonth,
                        completedMode = RolloverMode.LATE_SYNCED_RECOVERY,
                    )
                }
            }
    }

    private fun isExternallyCompletedInRecoveryMode(
        state: MonthlyReflectionUiState,
        openTasks: List<Task>,
    ): Boolean {
        val ready = hasLoadedQueue && !state.isCommitting && state.error != RolloverError.LOAD_FAILED
        return ready && state.mode == RolloverMode.LATE_SYNCED_RECOVERY && state.items.isNotEmpty() &&
            openTasks.isEmpty()
    }

    private fun observeConnectivity() {
        viewModelScope.launch {
            var wasOffline = connectivityRepository.isCurrentlyOffline()
            connectivityRepository.observeIsOffline().collect { isOffline ->
                _uiState.update { it.copy(isOffline = isOffline) }
                if (shouldRefreshOnReconnect(wasOffline = wasOffline, isOffline = isOffline)) {
                    loadRolloverQueue(showLoading = false, retryFailedMeta = true)
                }
                wasOffline = isOffline
            }
        }
    }

    private fun shouldRefreshOnReconnect(
        wasOffline: Boolean,
        isOffline: Boolean,
    ): Boolean {
        val reconnected = wasOffline && !isOffline
        return reconnected && hasLoadedQueue && !_uiState.value.isCommitting
    }

    private fun loadRolloverQueue(
        showLoading: Boolean = true,
        retryFailedMeta: Boolean = false,
    ) {
        loadQueueJob?.cancel()
        recoveryTasksObserverJob?.cancel()
        recoveryTasksObserverJob = null
        val requiredMetaAttempt =
            if (retryFailedMeta && sharedMetaFlow.replayCache
                    .firstOrNull()
                    ?.second
                    ?.isFailure == true
            ) {
                (metaRetryTrigger.value + 1L).also { metaRetryTrigger.value = it }
            } else {
                metaRetryTrigger.value
            }
        if (showLoading) {
            _uiState.update { it.copy(isLoading = true, error = null) }
        }
        loadQueueJob =
            viewModelScope.launch {
                try {
                    loadRolloverQueueInternal(
                        showLoading = showLoading,
                        requiredMetaAttempt = requiredMetaAttempt,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isCommitting = false,
                            error = RolloverError.LOAD_FAILED,
                        )
                    }
                }
            }
    }

    private suspend fun loadRolloverQueueInternal(
        showLoading: Boolean,
        requiredMetaAttempt: Long,
    ) {
        val previousState = _uiState.value
        val wasEligibleBeforeRefresh = hasLoadedQueue && previousState.isRolloverEligible
        val activeMonth =
            sharedMetaFlow
                .first { (attempt, _) -> attempt >= requiredMetaAttempt }
                .second
                .getOrThrow()
                .activeYearMonth
        val today = clockProvider.today()
        val currentCalendarMonth = YearMonth.from(today)
        val isOffline = connectivityRepository.isCurrentlyOffline()

        val mode =
            if (currentCalendarMonth.isAfter(activeMonth)) {
                RolloverMode.MONTHLY_ADVANCE
            } else {
                RolloverMode.LATE_SYNCED_RECOVERY
            }
        val targetMonth =
            if (mode == RolloverMode.MONTHLY_ADVANCE) currentCalendarMonth else activeMonth

        val priorOpenTasks = taskRepository.getOpenTasksBeforeMonth(beforeMonth = targetMonth)
        val queue = buildRolloverQueueUseCase(targetMonth = targetMonth, tasks = priorOpenTasks)

        if (mode == RolloverMode.LATE_SYNCED_RECOVERY && queue.isEmpty()) {
            if (wasEligibleBeforeRefresh) {
                hasLoadedQueue = true
                triggerExternalCompletion(
                    activeYearMonth = activeMonth,
                    completedMode = previousState.mode,
                )
                return
            }
            if (!isOffline) {
                draftSaver.clear(lockWrites = true)
            }
            hasLoadedQueue = true
            _uiState.value =
                MonthlyReflectionUiState(
                    closingYearMonth = activeMonth,
                    targetYearMonth = targetMonth,
                    today = today,
                    mode = mode,
                    items = emptyList(),
                    isLoading = false,
                    isOffline = isOffline,
                )
            return
        }

        val inMemoryDraft =
            if (!showLoading && hasLoadedQueue) buildDraftFromItems(_uiState.value.items) else null
        val savedDraft = inMemoryDraft ?: loadDraftSafely()
        val mergedItems = mergeQueueWithDraft(queue = queue, draft = savedDraft, today = today)
        val prunedDraft = buildDraftFromItems(mergedItems)

        draftSaver.unlock()
        hasEmittedExternalCompletion = false
        hasLoadedQueue = true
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

        if (mode == RolloverMode.LATE_SYNCED_RECOVERY && mergedItems.isNotEmpty()) {
            observeRecoveryExternalCompletion(targetMonth = targetMonth)
        }

        if (prunedDraft != savedDraft) {
            draftSaver.saveNow()
        }
    }

    fun onIntent(intent: MonthlyReflectionIntent) {
        when (intent) {
            is MonthlyReflectionIntent.SelectChoice -> {
                selectChoice(intent.taskId, intent.choice)
            }

            is MonthlyReflectionIntent.UpdateEditedTitle -> {
                updateEditedTitle(intent.taskId, intent.text)
            }

            is MonthlyReflectionIntent.UpdateEditedTargetDate -> {
                updateEditedTargetDate(
                    intent.taskId,
                    intent.targetDate,
                )
            }

            MonthlyReflectionIntent.CommitRollover -> {
                commitRollover()
            }

            MonthlyReflectionIntent.RetryLoad -> {
                loadRolloverQueue(retryFailedMeta = true)
            }

            MonthlyReflectionIntent.DismissError -> {
                _uiState.update { it.copy(error = null) }
            }

            MonthlyReflectionIntent.DismissSyncNotice -> {
                _uiState.update { it.copy(hasNewSyncedTasks = false) }
            }

            MonthlyReflectionIntent.FlushDraft -> {
                if (hasLoadedQueue) draftSaver.flush()
            }

            MonthlyReflectionIntent.RefreshClock -> {
                refreshClockIfNeeded()
            }
        }
    }

    private fun refreshClockIfNeeded() {
        val current = _uiState.value
        if (current.isLoading || current.isCommitting) return
        val today = clockProvider.today()
        val currentMonth = YearMonth.from(today)
        if (currentMonth.isAfter(current.targetYearMonth)) {
            loadRolloverQueue(showLoading = false)
        } else if (today != current.today) {
            _uiState.update { it.copy(today = today) }
        }
    }

    private fun selectChoice(
        taskId: String,
        choice: RolloverDraftChoice,
    ) {
        updateItemAndState(taskId) { item ->
            item.copy(selectedChoice = choice)
        }
        if (hasLoadedQueue) draftSaver.launchSaveNow()
    }

    private fun updateEditedTitle(
        taskId: String,
        text: String,
    ) {
        val clamped = text.take(Task.MAX_TITLE_LENGTH)
        updateItemAndState(taskId) { item ->
            item.copy(
                selectedChoice = RolloverDraftChoice.EDIT_AND_CARRY,
                editedTitle = clamped,
            )
        }
        if (hasLoadedQueue) draftSaver.scheduleSave()
    }

    private fun updateEditedTargetDate(
        taskId: String,
        targetDate: LocalDate?,
    ) {
        updateItemAndState(taskId) { item ->
            item.copy(
                selectedChoice = RolloverDraftChoice.EDIT_AND_CARRY,
                editedTargetDate = targetDate,
            )
        }
        if (hasLoadedQueue) draftSaver.launchSaveNow()
    }

    private fun updateItemAndState(
        taskId: String,
        transform: (RolloverTriageItem) -> RolloverTriageItem,
    ) {
        _uiState.update { state ->
            val updatedItems =
                state.items.map { item ->
                    if (item.task.id == taskId) transform(item) else item
                }
            val shouldClearNotice =
                state.hasNewSyncedTasks && updatedItems.all { it.isValidDecision }
            state.copy(
                items = updatedItems,
                hasNewSyncedTasks = state.hasNewSyncedTasks && !shouldClearNotice,
            )
        }
    }

    private fun commitRollover() {
        val current = _uiState.value
        if (!current.canCommit) return

        val decisions =
            buildMap {
                current.items.forEach { item ->
                    val domainDecision = item.toDomainDecision() ?: return
                    put(item.task.id, domainDecision)
                }
            }

        draftSaver.cancelPending()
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
                    _uiState.update {
                        it.copy(
                            isCommitting = false,
                            error = RolloverError.COMMIT_FAILED,
                        )
                    }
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
                recoveryTasksObserverJob?.cancel()
                recoveryTasksObserverJob = null
                hasEmittedExternalCompletion = true
                draftSaver.clear(lockWrites = true)
                _uiState.update { state ->
                    state.copy(
                        closingYearMonth = result.targetMonth,
                        items = emptyList(),
                        isCommitting = false,
                        error = null,
                        hasNewSyncedTasks = false,
                    )
                }
                _effects.send(
                    MonthlyReflectionEffect.RolloverCompleted(
                        targetMonth = result.targetMonth,
                        mode = result.mode,
                    ),
                )
            }

            is RolloverExecutionResult.QueueOutdated -> {
                val today = clockProvider.today()
                val currentDraft = buildDraftFromItems(previousItems)
                val refreshedItems =
                    mergeQueueWithDraft(
                        queue = result.refreshedQueue,
                        draft = currentDraft,
                        today = today,
                    )
                _uiState.update { state ->
                    state.copy(
                        closingYearMonth = result.closingMonth,
                        today = today,
                        items = refreshedItems,
                        isCommitting = false,
                        error = null,
                        hasNewSyncedTasks = true,
                    )
                }
                draftSaver.saveNow()
            }

            is RolloverExecutionResult.AlreadyUpToDate -> {
                triggerExternalCompletion(
                    activeYearMonth = result.activeYearMonth,
                    completedMode = _uiState.value.mode,
                )
            }

            RolloverExecutionResult.Offline -> {
                _uiState.update { state ->
                    state.copy(
                        isCommitting = false,
                        isOffline = true,
                        error = null,
                    )
                }
            }
        }
    }

    private fun triggerExternalCompletion(
        activeYearMonth: YearMonth,
        completedMode: RolloverMode,
    ) {
        if (hasEmittedExternalCompletion) return
        hasEmittedExternalCompletion = true
        loadQueueJob?.cancel()
        loadQueueJob = null
        recoveryTasksObserverJob?.cancel()
        recoveryTasksObserverJob = null
        _uiState.update { state ->
            state.copy(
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
            draftSaver.clear(lockWrites = true)
            _effects.send(MonthlyReflectionEffect.AlreadyCompletedExternally(mode = completedMode))
        }
    }

    private suspend fun loadDraftSafely(): RolloverDraft =
        runDraftIo(fallback = RolloverDraft.EMPTY) {
            rolloverDraftRepository.getDraft()
        }

    private fun mergeQueueWithDraft(
        queue: List<Task>,
        draft: RolloverDraft,
        today: LocalDate,
    ): List<RolloverTriageItem> =
        queue.map { task ->
            // Deliberately drop past target dates during monthly reflection so slipped dates do not shame the user.
            val defaultTargetDate = task.targetDate?.takeUnless { it.isBefore(today) }
            when (val savedDecision = draft.entries[task.id]) {
                null -> {
                    RolloverTriageItem(
                        task = task,
                        editedTargetDate = defaultTargetDate,
                    )
                }

                RolloverDecision.CarryOver -> {
                    RolloverTriageItem(
                        task = task,
                        selectedChoice = RolloverDraftChoice.CARRY_OVER,
                        editedTargetDate = defaultTargetDate,
                    )
                }

                RolloverDecision.MarkDone -> {
                    RolloverTriageItem(
                        task = task,
                        selectedChoice = RolloverDraftChoice.MARK_DONE,
                        editedTargetDate = defaultTargetDate,
                    )
                }

                RolloverDecision.CrossOut -> {
                    RolloverTriageItem(
                        task = task,
                        selectedChoice = RolloverDraftChoice.CROSS_OUT,
                        editedTargetDate = defaultTargetDate,
                    )
                }

                is RolloverDecision.EditAndCarryOver -> {
                    RolloverTriageItem(
                        task = task,
                        selectedChoice = RolloverDraftChoice.EDIT_AND_CARRY,
                        editedTitle = savedDecision.newTitle.take(Task.MAX_TITLE_LENGTH),
                        editedTargetDate = savedDecision.targetDate,
                    )
                }
            }
        }

    private fun buildDraftFromItems(items: List<RolloverTriageItem>): RolloverDraft {
        val entries =
            buildMap {
                items.forEach { item ->
                    item.toDomainDecision()?.let { decision -> put(item.task.id, decision) }
                }
            }
        return if (entries.isEmpty()) RolloverDraft.EMPTY else RolloverDraft(entries = entries)
    }

    private data class ExternalAdvanceCheckState(
        val mode: RolloverMode,
        val isRolloverEligible: Boolean,
        val targetYearMonth: YearMonth,
        val isLoading: Boolean,
        val isCommitting: Boolean,
        val hasLoadFailed: Boolean,
    )
}
