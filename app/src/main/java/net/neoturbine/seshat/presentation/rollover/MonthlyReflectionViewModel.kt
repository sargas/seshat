package net.neoturbine.seshat.presentation.rollover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.RolloverDraftChoice
import net.neoturbine.seshat.domain.model.RolloverDraftEntry
import net.neoturbine.seshat.domain.model.RolloverExecutionResult
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.RolloverDraftRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.presentation.runDraftIo
import java.time.LocalDate
import java.time.YearMonth
import kotlin.coroutines.coroutineContext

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

    private val draftWriteMutex = Mutex()
    private var pendingTitleSaveJob: Job? = null
    private var loadQueueJob: Job? = null
    private var metaObserverJob: Job? = null
    private var recoveryTasksObserverJob: Job? = null

    @Volatile
    private var hasLoadedQueue: Boolean = false

    @Volatile
    private var draftClearedAfterCompletion: Boolean = false

    @Volatile
    private var hasEmittedExternalCompletion: Boolean = false

    @Volatile
    private var latestObservedActiveMonth: YearMonth? = null

    init {
        observeConnectivity()
        ensureMetaObserverActive()
        loadRolloverQueue()
    }

    private fun ensureMetaObserverActive() {
        if (metaObserverJob?.isActive == true) return
        metaObserverJob =
            viewModelScope.launch {
                taskRepository
                    .observeJournalMeta()
                    .catch { /* Initial and retry load failures are handled by loadRolloverQueue. */ }
                    .collect { meta ->
                        latestObservedActiveMonth = meta.activeYearMonth
                        if (isExternallyCompletedInAdvanceMode(_uiState.value, meta.activeYearMonth)) {
                            completeExternally(
                                activeYearMonth = meta.activeYearMonth,
                                completedMode = RolloverMode.MONTHLY_ADVANCE,
                            )
                        }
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
                    completeExternally(
                        activeYearMonth = _uiState.value.closingYearMonth,
                        completedMode = RolloverMode.LATE_SYNCED_RECOVERY,
                    )
                }
            }
    }

    private fun isReadyForExternalSync(state: MonthlyReflectionUiState): Boolean =
        hasLoadedQueue && !state.isCommitting && state.error != RolloverError.LOAD_FAILED

    private fun isExternallyCompletedInAdvanceMode(
        state: MonthlyReflectionUiState,
        activeYearMonth: YearMonth,
    ): Boolean {
        if (!isReadyForExternalSync(state)) return false
        if (state.mode != RolloverMode.MONTHLY_ADVANCE || !state.isRolloverEligible) return false
        return !state.targetYearMonth.isAfter(activeYearMonth)
    }

    private fun isExternallyCompletedInRecoveryMode(
        state: MonthlyReflectionUiState,
        openTasks: List<Task>,
    ): Boolean {
        if (!isReadyForExternalSync(state)) return false
        if (state.mode != RolloverMode.LATE_SYNCED_RECOVERY) return false
        return state.items.isNotEmpty() && openTasks.isEmpty()
    }

    private fun observeConnectivity() {
        viewModelScope.launch {
            var wasOffline = connectivityRepository.isCurrentlyOffline()
            connectivityRepository.observeIsOffline().collect { isOffline ->
                _uiState.update { it.copy(isOffline = isOffline) }
                if (shouldRefreshOnReconnect(wasOffline = wasOffline, isOffline = isOffline)) {
                    loadRolloverQueue(showLoading = false)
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

    private fun loadRolloverQueue(showLoading: Boolean = true) {
        loadQueueJob?.cancel()
        recoveryTasksObserverJob?.cancel()
        recoveryTasksObserverJob = null
        ensureMetaObserverActive()
        if (showLoading) {
            _uiState.update { it.copy(isLoading = true, error = null) }
        }
        loadQueueJob =
            viewModelScope.launch {
                try {
                    loadRolloverQueueInternal(showLoading = showLoading)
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

    private suspend fun loadRolloverQueueInternal(showLoading: Boolean) {
        val previousState = _uiState.value
        val wasEligibleBeforeRefresh = hasLoadedQueue && previousState.isRolloverEligible
        val activeMonth = taskRepository.observeJournalMeta().first().activeYearMonth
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
                completeExternally(
                    activeYearMonth = activeMonth,
                    completedMode = previousState.mode,
                )
                return
            }
            if (!isOffline) {
                clearDraftSafely(markCompleted = true)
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

        val observedMonth = latestObservedActiveMonth
        if (observedMonth != null && isExternallyCompletedInAdvanceMode(_uiState.value, observedMonth)) {
            completeExternally(
                activeYearMonth = observedMonth,
                completedMode = RolloverMode.MONTHLY_ADVANCE,
            )
            return
        }

        if (mode == RolloverMode.LATE_SYNCED_RECOVERY && mergedItems.isNotEmpty()) {
            observeRecoveryExternalCompletion(targetMonth = targetMonth)
        }

        if (prunedDraft != savedDraft) {
            writeDraftSafely(prunedDraft)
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
                loadRolloverQueue()
            }

            MonthlyReflectionIntent.DismissError -> {
                _uiState.update { it.copy(error = null) }
            }

            MonthlyReflectionIntent.DismissSyncNotice -> {
                _uiState.update { it.copy(syncNotice = null) }
            }

            MonthlyReflectionIntent.FlushDraft -> {
                flushPendingTitleDraft()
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
        persistLatestDraftImmediately()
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
        scheduleDebouncedTitleDraftSave()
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
        persistLatestDraftImmediately()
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
                state.syncNotice != null && updatedItems.all { it.isValidDecision }
            state.copy(
                items = updatedItems,
                syncNotice = if (shouldClearNotice) null else state.syncNotice,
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

        pendingTitleSaveJob?.cancel()
        pendingTitleSaveJob = null
        _uiState.update { it.copy(isCommitting = true, error = null, syncNotice = null) }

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
                clearDraftSafely(markCompleted = true)
                _uiState.update { state ->
                    state.copy(
                        closingYearMonth = result.outcome.targetMonth,
                        items = emptyList(),
                        isCommitting = false,
                        error = null,
                        syncNotice = null,
                    )
                }
                _effects.send(
                    MonthlyReflectionEffect.RolloverCompleted(
                        targetMonth = result.outcome.targetMonth,
                        mode = result.outcome.mode,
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
                        syncNotice = RolloverSyncNotice.NEW_TASKS_SYNCED,
                    )
                }
                writeDraftSafely(buildDraftFromItems(refreshedItems))
            }

            is RolloverExecutionResult.AlreadyUpToDate -> {
                completeExternally(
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

    private suspend fun completeExternally(
        activeYearMonth: YearMonth,
        completedMode: RolloverMode,
    ) {
        if (hasEmittedExternalCompletion) return
        hasEmittedExternalCompletion = true
        val currentJob = coroutineContext[Job]
        if (loadQueueJob != currentJob) {
            loadQueueJob?.cancel()
            loadQueueJob = null
        }
        if (recoveryTasksObserverJob != currentJob) {
            recoveryTasksObserverJob?.cancel()
            recoveryTasksObserverJob = null
        }
        clearDraftSafely(markCompleted = true)
        _uiState.update { state ->
            state.copy(
                closingYearMonth = activeYearMonth,
                mode = RolloverMode.LATE_SYNCED_RECOVERY,
                items = emptyList(),
                isCommitting = false,
                error = null,
                syncNotice = null,
            )
        }
        _effects.send(MonthlyReflectionEffect.AlreadyCompletedExternally(mode = completedMode))
    }

    private fun persistLatestDraftImmediately() {
        if (!hasLoadedQueue || draftClearedAfterCompletion) return
        pendingTitleSaveJob?.cancel()
        pendingTitleSaveJob = null
        viewModelScope.launch {
            persistLatestUiDraft()
        }
    }

    private fun scheduleDebouncedTitleDraftSave() {
        if (!hasLoadedQueue || draftClearedAfterCompletion) return
        pendingTitleSaveJob?.cancel()
        pendingTitleSaveJob =
            viewModelScope.launch {
                delay(TITLE_DRAFT_DEBOUNCE_MILLIS)
                persistLatestUiDraft()
            }
    }

    private fun flushPendingTitleDraft() {
        if (!hasLoadedQueue || draftClearedAfterCompletion) return
        if (pendingTitleSaveJob?.isActive != true) return
        pendingTitleSaveJob?.cancel()
        pendingTitleSaveJob = null
        viewModelScope.launch {
            persistLatestUiDraft()
        }
    }

    private suspend fun persistLatestUiDraft() {
        withContext(NonCancellable) {
            draftWriteMutex.withLock {
                if (draftClearedAfterCompletion) return@withLock
                val latestDraft = buildDraftFromItems(_uiState.value.items)
                runDraftIo {
                    rolloverDraftRepository.saveDraft(latestDraft)
                }
            }
        }
    }

    private suspend fun writeDraftSafely(draft: RolloverDraft) {
        withContext(NonCancellable) {
            draftWriteMutex.withLock {
                if (draftClearedAfterCompletion) return@withLock
                runDraftIo {
                    rolloverDraftRepository.saveDraft(draft)
                }
            }
        }
    }

    private suspend fun clearDraftSafely(markCompleted: Boolean) {
        pendingTitleSaveJob?.cancel()
        pendingTitleSaveJob = null
        withContext(NonCancellable) {
            draftWriteMutex.withLock {
                if (markCompleted) {
                    draftClearedAfterCompletion = true
                }
                runDraftIo {
                    rolloverDraftRepository.clearDraft()
                }
            }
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
            val savedEntry = draft.entries[task.id]
            if (savedEntry == null) {
                RolloverTriageItem(
                    task = task,
                    editedTargetDate = defaultTargetDate,
                )
            } else {
                RolloverTriageItem(
                    task = task,
                    selectedChoice = savedEntry.choice,
                    editedTitle =
                        if (savedEntry.choice == RolloverDraftChoice.EDIT_AND_CARRY) {
                            (savedEntry.editedTitle ?: task.title).take(Task.MAX_TITLE_LENGTH)
                        } else {
                            task.title
                        },
                    editedTargetDate =
                        if (savedEntry.choice == RolloverDraftChoice.EDIT_AND_CARRY) {
                            savedEntry.editedTargetDate
                        } else {
                            defaultTargetDate
                        },
                )
            }
        }

    private fun buildDraftFromItems(items: List<RolloverTriageItem>): RolloverDraft {
        val entries =
            buildMap {
                items.forEach { item ->
                    val choice = item.selectedChoice ?: return@forEach
                    val entry =
                        if (choice == RolloverDraftChoice.EDIT_AND_CARRY) {
                            RolloverDraftEntry(
                                choice = choice,
                                editedTitle = item.editedTitle.take(Task.MAX_TITLE_LENGTH),
                                editedTargetDate = item.editedTargetDate,
                            )
                        } else {
                            RolloverDraftEntry(choice = choice)
                        }
                    put(item.task.id, entry)
                }
            }
        return if (entries.isEmpty()) RolloverDraft.EMPTY else RolloverDraft(entries = entries)
    }

    private companion object {
        const val TITLE_DRAFT_DEBOUNCE_MILLIS = 200L
    }
}
