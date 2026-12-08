package net.neoturbine.seshat.presentation.archive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveMonthViewModel(
    yearMonth: YearMonth,
    taskRepository: TaskRepository,
    buildArchiveUseCase: BuildArchiveUseCase,
) : ViewModel() {
    private val retryTrigger = MutableStateFlow(0L)

    val uiState: StateFlow<ArchiveMonthUiState> =
        retryTrigger
            .flatMapLatest { _ ->
                taskRepository
                    .observeAllTasksForMonth(yearMonth)
                    .map { tasks ->
                        ArchiveMonthUiState(
                            yearMonth = yearMonth,
                            detail =
                                buildArchiveUseCase.buildArchivedMonthDetail(
                                    yearMonth = yearMonth,
                                    tasks = tasks,
                                ),
                            isLoading = false,
                            hasLoadError = false,
                        )
                    }.onStart {
                        emit(
                            ArchiveMonthUiState(
                                yearMonth = yearMonth,
                                isLoading = true,
                                hasLoadError = false,
                            ),
                        )
                    }.catch { error ->
                        rethrowIfPureCancellation(error)
                        emit(
                            ArchiveMonthUiState(
                                yearMonth = yearMonth,
                                isLoading = false,
                                hasLoadError = true,
                            ),
                        )
                    }
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue =
                    ArchiveMonthUiState(
                        yearMonth = yearMonth,
                        isLoading = true,
                    ),
            )

    fun onIntent(intent: ArchiveMonthIntent) {
        when (intent) {
            ArchiveMonthIntent.RetryLoad -> {
                if (uiState.value.hasLoadError) {
                    retryTrigger.value = retryTrigger.value + 1
                }
            }
        }
    }

    private fun rethrowIfPureCancellation(error: Throwable) {
        val nonCancellationCause =
            generateSequence(error) { it.cause }
                .firstOrNull { it !is CancellationException }
        if (nonCancellationCause == null && error is CancellationException) throw error
    }
}
