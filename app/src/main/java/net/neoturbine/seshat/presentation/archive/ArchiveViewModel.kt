package net.neoturbine.seshat.presentation.archive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase

@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveViewModel(
    taskRepository: TaskRepository,
    buildArchiveUseCase: BuildArchiveUseCase,
    clockProvider: ClockProvider,
) : ViewModel() {
    private val listRetryTrigger = MutableStateFlow(0L)

    val uiState: StateFlow<ArchiveUiState> =
        listRetryTrigger
            .flatMapLatest { _ ->
                taskRepository
                    .observeJournalMeta()
                    .map { meta -> meta.activeYearMonth }
                    .distinctUntilChanged()
                    .flatMapLatest { activeMonth ->
                        taskRepository
                            .observeClosedMonthsTasks(beforeMonth = activeMonth)
                            .map { closedTasks ->
                                ArchiveUiState(
                                    activeYearMonth = activeMonth,
                                    closedMonths =
                                        buildArchiveUseCase.buildClosedMonthSummaries(
                                            activeMonth = activeMonth,
                                            closedTasks = closedTasks,
                                        ),
                                    isLoadingList = false,
                                    hasListLoadError = false,
                                )
                            }
                    }.onStart {
                        emit(
                            ArchiveUiState(
                                activeYearMonth = clockProvider.currentYearMonth(),
                                isLoadingList = true,
                                hasListLoadError = false,
                            ),
                        )
                    }.catch { error ->
                        rethrowIfPureCancellation(error)
                        emit(
                            ArchiveUiState(
                                activeYearMonth = clockProvider.currentYearMonth(),
                                isLoadingList = false,
                                hasListLoadError = true,
                            ),
                        )
                    }
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue =
                    ArchiveUiState(
                        activeYearMonth = clockProvider.currentYearMonth(),
                        isLoadingList = true,
                    ),
            )

    fun onIntent(intent: ArchiveIntent) {
        when (intent) {
            ArchiveIntent.RetryLoad -> {
                if (uiState.value.hasListLoadError) {
                    listRetryTrigger.value = listRetryTrigger.value + 1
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
