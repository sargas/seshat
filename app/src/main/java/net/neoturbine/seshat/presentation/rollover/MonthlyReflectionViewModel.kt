package net.neoturbine.seshat.presentation.rollover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase

class MonthlyReflectionViewModel(
    private val taskRepository: TaskRepository,
    private val preferencesRepository: JournalPreferencesRepository,
    private val buildRolloverQueueUseCase: BuildRolloverQueueUseCase,
    private val executeMonthlyReflectionUseCase: ExecuteMonthlyReflectionUseCase,
    private val clockProvider: ClockProvider
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        MonthlyReflectionUiState(
            closingYearMonth = clockProvider.currentYearMonth(),
            targetYearMonth = clockProvider.currentYearMonth(),
            today = clockProvider.today(),
            items = emptyList(),
            isLoading = true
        )
    )
    val uiState: StateFlow<MonthlyReflectionUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<MonthlyReflectionEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<MonthlyReflectionEffect> = _effects.asSharedFlow()

    init {
        loadRolloverQueue()
    }

    private fun loadRolloverQueue() {
        viewModelScope.launch {
            val activeMonth = preferencesRepository.observeActiveYearMonth().first()
            val targetMonth = clockProvider.currentYearMonth()
            val today = clockProvider.today()

            val queue = if (targetMonth.isAfter(activeMonth)) {
                val closingTasks = taskRepository.getActiveMonthTasks(activeMonth)
                buildRolloverQueueUseCase(closingMonth = activeMonth, tasks = closingTasks)
            } else {
                emptyList()
            }

            _uiState.value = MonthlyReflectionUiState(
                closingYearMonth = activeMonth,
                targetYearMonth = targetMonth,
                today = today,
                items = queue.map { task -> RolloverTriageItem(task = task) },
                isLoading = false,
                isCommitting = false
            )
        }
    }

    fun onIntent(intent: MonthlyReflectionIntent) {
        when (intent) {
            is MonthlyReflectionIntent.SelectChoice -> selectChoice(intent.taskId, intent.choice)
            is MonthlyReflectionIntent.UpdateRewordText -> updateRewordText(intent.taskId, intent.text)
            MonthlyReflectionIntent.CommitRollover -> commitRollover()
        }
    }

    private fun selectChoice(taskId: String, choice: RolloverChoice) {
        _uiState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.task.id == taskId) {
                        item.copy(selectedChoice = choice)
                    } else {
                        item
                    }
                }
            )
        }
    }

    private fun updateRewordText(taskId: String, text: String) {
        _uiState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.task.id == taskId) {
                        item.copy(
                            selectedChoice = RolloverChoice.REWORD_AND_CARRY,
                            rewordText = text
                        )
                    } else {
                        item
                    }
                }
            )
        }
    }

    private fun commitRollover() {
        val current = _uiState.value
        if (!current.canCommit) return

        val decisions = buildMap {
            current.items.forEach { item ->
                val domainDecision = item.toDomainDecision() ?: return
                put(item.task.id, domainDecision)
            }
        }

        _uiState.update { it.copy(isCommitting = true) }

        viewModelScope.launch {
            val outcome = executeMonthlyReflectionUseCase(
                closingMonth = current.closingYearMonth,
                targetMonth = current.targetYearMonth,
                decisions = decisions
            )
            _uiState.update { it.copy(isCommitting = false) }
            _effects.emit(MonthlyReflectionEffect.RolloverCompleted(outcome.targetMonth))
        }
    }
}
