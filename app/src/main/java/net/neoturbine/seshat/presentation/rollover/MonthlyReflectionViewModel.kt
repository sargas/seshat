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
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.port.UserDraftsRepository
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.presentation.DebouncedDraftWriter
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
    private val userDraftsRepository: UserDraftsRepository,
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

    private val draftWriter =
        DebouncedDraftWriter(scope = viewModelScope, onPersistLocked = ::persistLatestDraftLocked)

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
    private var draftClearedAfterCompletion: Boolean = false

    @Volatile
    private var hasEmittedExternalCompletion: Boolean = false

    init {
        observeConnectivity()
        observeExternalAdvanceCompletion()
        loadRolloverQueue()
    }

    private fun observeExternalAdvanceCompletion() {
        viewModelScope.launch {
            val busyFlow = _uiState.map { it.isLoading || it.isCommitting }.distinctUntilChanged()
            combine(sharedMetaFlow, busyFlow) { (_, metaResult), isBusy ->
                val state = _uiState.value
                metaResult.getOrNull()?.activeYearMonth?.takeIf { activeMonth ->
                    hasLoadedQueue &&
                        !isBusy &&
                        state.error != RolloverError.LOAD_FAILED &&
                        state.mode == RolloverMode.MONTHLY_ADVANCE &&
                        state.isRolloverEligible &&
                        !state.targetYearMonth.isAfter(activeMonth)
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
    ): Boolean =
        hasLoadedQueue &&
            !state.isCommitting &&
            state.error != RolloverError.LOAD_FAILED &&
            state.mode == RolloverMode.LATE_SYNCED_RECOVERY &&
            state.items.isNotEmpty() &&
            openTasks.isEmpty()

    private fun observeConnectivity() {
        viewModelScope.launch {
            var wasOffline = connectivityRepository.isCurrentlyOffline()
            connectivityRepository.observeIsOffline().collect { isOffline ->
                _uiState.update { it.copy(isOffline = isOffline) }
                val reconnected = wasOffline && !isOffline
                if (reconnected && hasLoadedQueue && !_uiState.value.isCommitting) {
                    loadRolloverQueue(showLoading = false, retryFailedMeta = true)
                }
                wasOffline = isOffline
            }
        }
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
                    loadRolloverQueueInternal(showLoading = showLoading, requiredMetaAttempt = requiredMetaAttempt)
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
        val targetMonth = if (mode == RolloverMode.MONTHLY_ADVANCE) currentCalendarMonth else activeMonth

        val priorOpenTasks = taskRepository.getOpenTasksBeforeMonth(beforeMonth = targetMonth)
        val queue = buildRolloverQueueUseCase(targetMonth = targetMonth, tasks = priorOpenTasks)

        if (mode == RolloverMode.LATE_SYNCED_RECOVERY && queue.isEmpty()) {
            if (wasEligibleBeforeRefresh) {
                hasLoadedQueue = true
                triggerExternalCompletion(activeYearMonth = activeMonth, completedMode = previousState.mode)
                return
            }
            if (!isOffline) clearDraftAfterCompletion()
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

        val inMemoryDraft = if (!showLoading && hasLoadedQueue) buildDraftFromItems(_uiState.value.items) else null
        val savedDraft =
            inMemoryDraft ?: runDraftIo(fallback = RolloverDraft.EMPTY) { userDraftsRepository.getRolloverDraft() }
        val mergedItems = mergeQueueWithDraft(queue = queue, draft = savedDraft, today = today)
        val prunedDraft = buildDraftFromItems(mergedItems)

        draftClearedAfterCompletion = false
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
            draftWriter.persistNow()
        }
    }

    fun onIntent(intent: MonthlyReflectionIntent) {
        when (intent) {
            is MonthlyReflectionIntent.SelectChoice -> {
                updateItemAndState(intent.taskId) { it.copy(selectedChoice = intent.choice) }
                if (canWriteDraft()) draftWriter.launchSaveNow()
            }

            is MonthlyReflectionIntent.UpdateEditedTitle -> {
                val clamped = intent.text.take(Task.MAX_TITLE_LENGTH)
                updateItemAndState(intent.taskId) {
                    it.copy(selectedChoice = RolloverDraftChoice.EDIT_AND_CARRY, editedTitle = clamped)
                }
                if (canWriteDraft()) draftWriter.scheduleSave()
            }

            is MonthlyReflectionIntent.UpdateEditedTargetDate -> {
                updateItemAndState(intent.taskId) {
                    it.copy(selectedChoice = RolloverDraftChoice.EDIT_AND_CARRY, editedTargetDate = intent.targetDate)
                }
                if (canWriteDraft()) draftWriter.launchSaveNow()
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
                if (canWriteDraft()) draftWriter.flush()
            }

            MonthlyReflectionIntent.RefreshClock -> {
                refreshClockIfNeeded()
            }
        }
    }

    private fun canWriteDraft(): Boolean = hasLoadedQueue && !draftClearedAfterCompletion

    private fun refreshClockIfNeeded() {
        val current = _uiState.value
        if (current.isLoading || current.isCommitting) return
        val today = clockProvider.today()
        if (YearMonth.from(today).isAfter(current.targetYearMonth)) {
            loadRolloverQueue(showLoading = false)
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
        if (!current.canCommit) return

        val decisions =
            buildMap {
                current.items.forEach { item ->
                    val domainDecision = item.toDomainDecision() ?: return
                    put(item.task.id, domainDecision)
                }
            }

        draftWriter.cancelPending()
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
                clearDraftAfterCompletion()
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
                        draft = buildDraftFromItems(previousItems),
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
                draftWriter.persistNow()
            }

            is RolloverExecutionResult.AlreadyUpToDate -> {
                triggerExternalCompletion(activeYearMonth = result.activeYearMonth, completedMode = _uiState.value.mode)
            }

            RolloverExecutionResult.Offline -> {
                _uiState.update { it.copy(isCommitting = false, isOffline = true, error = null) }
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
            clearDraftAfterCompletion()
            _effects.send(MonthlyReflectionEffect.AlreadyCompletedExternally(mode = completedMode))
        }
    }

    private suspend fun persistLatestDraftLocked() {
        if (draftClearedAfterCompletion) return
        val draft = buildDraftFromItems(_uiState.value.items)
        runDraftIo {
            if (draft.isEmpty) {
                userDraftsRepository.clearRolloverDraft()
            } else {
                userDraftsRepository.saveRolloverDraft(draft)
            }
        }
    }

    private suspend fun clearDraftAfterCompletion() {
        draftWriter.cancelPending()
        draftWriter.withWriteLock {
            draftClearedAfterCompletion = true
            runDraftIo { userDraftsRepository.clearRolloverDraft() }
        }
    }

    private fun mergeQueueWithDraft(
        queue: List<Task>,
        draft: RolloverDraft,
        today: LocalDate,
    ): List<RolloverTriageItem> =
        queue.map { task ->
            // Deliberately drop past target dates during monthly reflection so slipped dates do not shame the user.
            val defaultTargetDate = task.targetDate?.takeUnless { it.isBefore(today) }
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

    private fun buildDraftFromItems(items: List<RolloverTriageItem>): RolloverDraft {
        val entries =
            buildMap {
                items.forEach { item -> item.toDomainDecision()?.let { put(item.task.id, it) } }
            }
        return if (entries.isEmpty()) RolloverDraft.EMPTY else RolloverDraft(entries = entries)
    }
}
