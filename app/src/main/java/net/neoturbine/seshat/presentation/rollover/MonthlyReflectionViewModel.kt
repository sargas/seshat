package net.neoturbine.seshat.presentation.rollover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import java.time.LocalDate

class MonthlyReflectionViewModel(
    private val taskRepository: TaskRepository,
    private val buildRolloverQueueUseCase: BuildRolloverQueueUseCase,
    private val executeMonthlyReflectionUseCase: ExecuteMonthlyReflectionUseCase,
    private val clockProvider: ClockProvider,
) : ViewModel() {
    private val _uiState =
        MutableStateFlow(
            MonthlyReflectionUiState(
                closingYearMonth = clockProvider.currentYearMonth(),
                targetYearMonth = clockProvider.currentYearMonth(),
                today = clockProvider.today(),
                items = emptyList(),
                isLoading = true,
            ),
        )
    val uiState: StateFlow<MonthlyReflectionUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<MonthlyReflectionEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<MonthlyReflectionEffect> = _effects.asSharedFlow()

    init {
        loadRolloverQueue()
    }

    private fun loadRolloverQueue() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val activeMonth = taskRepository.observeJournalMeta().first().activeYearMonth
                val targetMonth = clockProvider.currentYearMonth()
                val today = clockProvider.today()

                val queue =
                    if (targetMonth.isAfter(activeMonth)) {
                        val priorOpenTasks = taskRepository.getOpenTasksBeforeMonth(beforeMonth = targetMonth)
                        buildRolloverQueueUseCase(targetMonth = targetMonth, tasks = priorOpenTasks)
                    } else {
                        emptyList()
                    }

                _uiState.value =
                    MonthlyReflectionUiState(
                        closingYearMonth = activeMonth,
                        targetYearMonth = targetMonth,
                        today = today,
                        items =
                            queue.map { task ->
                                RolloverTriageItem(
                                    task = task,
                                    editedTargetDate = task.targetDate?.takeUnless { it.isBefore(today) },
                                )
                            },
                        isLoading = false,
                        isCommitting = false,
                        error = null,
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
        }
    }

    private fun selectChoice(
        taskId: String,
        choice: RolloverChoice,
    ) {
        _uiState.update { state ->
            state.copy(
                items =
                    state.items.map { item ->
                        if (item.task.id == taskId) {
                            item.copy(selectedChoice = choice)
                        } else {
                            item
                        }
                    },
            )
        }
    }

    private fun updateEditedTitle(
        taskId: String,
        text: String,
    ) {
        val clamped = text.take(Task.MAX_TITLE_LENGTH)
        _uiState.update { state ->
            state.copy(
                items =
                    state.items.map { item ->
                        if (item.task.id == taskId) {
                            item.copy(
                                selectedChoice = RolloverChoice.EDIT_AND_CARRY,
                                editedTitle = clamped,
                            )
                        } else {
                            item
                        }
                    },
            )
        }
    }

    private fun updateEditedTargetDate(
        taskId: String,
        targetDate: LocalDate?,
    ) {
        _uiState.update { state ->
            state.copy(
                items =
                    state.items.map { item ->
                        if (item.task.id == taskId) {
                            item.copy(
                                selectedChoice = RolloverChoice.EDIT_AND_CARRY,
                                editedTargetDate = targetDate,
                            )
                        } else {
                            item
                        }
                    },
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

        _uiState.update { it.copy(isCommitting = true, error = null) }

        viewModelScope.launch {
            val outcome =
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

            _uiState.update { it.copy(isCommitting = false, error = null) }
            _effects.emit(MonthlyReflectionEffect.RolloverCompleted(outcome.targetMonth))
        }
    }
}
