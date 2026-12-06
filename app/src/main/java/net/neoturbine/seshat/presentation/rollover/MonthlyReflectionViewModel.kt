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
import kotlinx.coroutines.flow.first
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
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.RolloverDraftRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import java.time.LocalDate
import java.time.YearMonth

class MonthlyReflectionViewModel(
    private val taskRepository: TaskRepository,
    private val buildRolloverQueueUseCase: BuildRolloverQueueUseCase,
    private val executeMonthlyReflectionUseCase: ExecuteMonthlyReflectionUseCase,
    private val clockProvider: ClockProvider,
    private val rolloverDraftRepository: RolloverDraftRepository? = null,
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
                )
            },
        )
    val uiState: StateFlow<MonthlyReflectionUiState> = _uiState.asStateFlow()

    private val _effects = Channel<MonthlyReflectionEffect>(Channel.BUFFERED)
    val effects: Flow<MonthlyReflectionEffect> = _effects.receiveAsFlow()

    private val draftWriteMutex = Mutex()
    private var pendingTitleSaveJob: Job? = null

    @Volatile
    private var hasLoadedQueue: Boolean = false

    @Volatile
    private var draftClearedAfterCompletion: Boolean = false

    init {
        loadRolloverQueue()
    }

    private fun loadRolloverQueue() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val activeMonth = taskRepository.observeJournalMeta().first().activeYearMonth
                val today = clockProvider.today()
                val targetMonth = YearMonth.from(today)

                if (!targetMonth.isAfter(activeMonth)) {
                    clearDraftSafely(markCompleted = true)
                    hasLoadedQueue = true
                    _uiState.value =
                        MonthlyReflectionUiState(
                            closingYearMonth = activeMonth,
                            targetYearMonth = targetMonth,
                            today = today,
                            items = emptyList(),
                            isLoading = false,
                            isCommitting = false,
                            error = null,
                            syncNotice = null,
                        )
                    return@launch
                }

                val priorOpenTasks = taskRepository.getOpenTasksBeforeMonth(beforeMonth = targetMonth)
                val queue = buildRolloverQueueUseCase(targetMonth = targetMonth, tasks = priorOpenTasks)
                val savedDraft = loadDraftSafely()
                val mergedItems = mergeQueueWithDraft(queue = queue, draft = savedDraft, today = today)
                val prunedDraft = buildDraftFromItems(mergedItems)

                draftClearedAfterCompletion = false
                hasLoadedQueue = true
                _uiState.value =
                    MonthlyReflectionUiState(
                        closingYearMonth = activeMonth,
                        targetYearMonth = targetMonth,
                        today = today,
                        items = mergedItems,
                        isLoading = false,
                        isCommitting = false,
                        error = null,
                        syncNotice = null,
                    )

                if (prunedDraft != savedDraft) {
                    writeDraftSafely(prunedDraft)
                }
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
                state.syncNotice != null && RolloverTriageSummary.from(updatedItems).allValid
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
                _effects.send(MonthlyReflectionEffect.RolloverCompleted(result.outcome.targetMonth))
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
                clearDraftSafely(markCompleted = true)
                _uiState.update { state ->
                    state.copy(
                        closingYearMonth = result.activeYearMonth,
                        items = emptyList(),
                        isCommitting = false,
                        error = null,
                        syncNotice = null,
                    )
                }
            }
        }
    }

    private fun persistLatestDraftImmediately() {
        if (!hasLoadedQueue || draftClearedAfterCompletion || rolloverDraftRepository == null) return
        pendingTitleSaveJob?.cancel()
        pendingTitleSaveJob = null
        viewModelScope.launch {
            persistLatestUiDraft()
        }
    }

    private fun scheduleDebouncedTitleDraftSave() {
        if (!hasLoadedQueue || draftClearedAfterCompletion || rolloverDraftRepository == null) return
        pendingTitleSaveJob?.cancel()
        pendingTitleSaveJob =
            viewModelScope.launch {
                delay(TITLE_DRAFT_DEBOUNCE_MILLIS)
                persistLatestUiDraft()
            }
    }

    private fun flushPendingTitleDraft() {
        if (!hasLoadedQueue || draftClearedAfterCompletion || rolloverDraftRepository == null) return
        if (pendingTitleSaveJob?.isActive != true) return
        pendingTitleSaveJob?.cancel()
        pendingTitleSaveJob = null
        viewModelScope.launch {
            persistLatestUiDraft()
        }
    }

    private suspend fun persistLatestUiDraft() {
        val repo = rolloverDraftRepository ?: return
        withContext(NonCancellable) {
            draftWriteMutex.withLock {
                if (draftClearedAfterCompletion) return@withLock
                val latestDraft = buildDraftFromItems(_uiState.value.items)
                try {
                    repo.saveDraft(latestDraft)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Ephemeral local draft persistence never blocks or disrupts triage UX.
                }
            }
        }
    }

    private suspend fun writeDraftSafely(draft: RolloverDraft) {
        val repo = rolloverDraftRepository ?: return
        withContext(NonCancellable) {
            draftWriteMutex.withLock {
                if (draftClearedAfterCompletion) return@withLock
                try {
                    repo.saveDraft(draft)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Best-effort draft persistence.
                }
            }
        }
    }

    private suspend fun clearDraftSafely(markCompleted: Boolean) {
        val repo = rolloverDraftRepository ?: return
        pendingTitleSaveJob?.cancel()
        pendingTitleSaveJob = null
        withContext(NonCancellable) {
            draftWriteMutex.withLock {
                if (markCompleted) {
                    draftClearedAfterCompletion = true
                }
                try {
                    repo.clearDraft()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Best-effort draft cleanup.
                }
            }
        }
    }

    private suspend fun loadDraftSafely(): RolloverDraft {
        val repo = rolloverDraftRepository ?: return RolloverDraft.EMPTY
        return try {
            repo.getDraft()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            RolloverDraft.EMPTY
        }
    }

    private fun mergeQueueWithDraft(
        queue: List<Task>,
        draft: RolloverDraft,
        today: LocalDate,
    ): List<RolloverTriageItem> =
        queue.map { task ->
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
