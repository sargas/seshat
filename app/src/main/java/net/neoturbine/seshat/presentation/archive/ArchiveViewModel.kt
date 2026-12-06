package net.neoturbine.seshat.presentation.archive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.domain.model.ArchivedMonthSummary
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.DefaultDispatcherProvider
import net.neoturbine.seshat.domain.port.DispatcherProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveViewModel(
    taskRepository: TaskRepository,
    buildArchiveUseCase: BuildArchiveUseCase,
    clockProvider: ClockProvider,
    dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
) : ViewModel() {
    private val selectedMonthFlow = MutableStateFlow<YearMonth?>(null)
    private val listRetryTrigger = MutableStateFlow(0L)
    private val detailRetryTrigger = MutableStateFlow(0L)

    private val closedMonthsFlow: Flow<ListLoadState> =
        listRetryTrigger
            .flatMapLatest { _ ->
                taskRepository
                    .observeJournalMeta()
                    .map { meta -> meta.activeYearMonth }
                    .distinctUntilChanged()
                    .flatMapLatest { activeMonth ->
                        taskRepository
                            .observeClosedMonthsTasks(beforeMonth = activeMonth)
                            .map<List<net.neoturbine.seshat.domain.model.Task>, ListLoadState> { closedTasks ->
                                ListLoadState.Loaded(
                                    activeMonth = activeMonth,
                                    summaries =
                                        buildArchiveUseCase.buildClosedMonthSummaries(
                                            activeMonth = activeMonth,
                                            closedTasks = closedTasks,
                                        ),
                                )
                            }
                    }.flowOn(dispatcherProvider.default)
                    .onStart { emit(ListLoadState.Loading) }
                    .catch { error ->
                        rethrowIfPureCancellation(error)
                        emit(ListLoadState.Error)
                    }
            }

    private val selectedDetailFlow: Flow<DetailLoadState> =
        combine(
            selectedMonthFlow,
            detailRetryTrigger,
        ) { month, retryCount ->
            month to retryCount
        }.flatMapLatest { (month, _) ->
            if (month == null) {
                flowOf(DetailLoadState.Idle)
            } else {
                taskRepository
                    .observeAllTasksForMonth(month)
                    .map<List<net.neoturbine.seshat.domain.model.Task>, DetailLoadState> { tasks ->
                        DetailLoadState.Loaded(
                            yearMonth = month,
                            detail =
                                buildArchiveUseCase.buildArchivedMonthDetail(
                                    yearMonth = month,
                                    tasks = tasks,
                                ),
                        )
                    }.flowOn(dispatcherProvider.default)
                    .onStart { emit(DetailLoadState.Loading(month)) }
                    .catch { error ->
                        rethrowIfPureCancellation(error)
                        emit(DetailLoadState.Error(month))
                    }
            }
        }

    val uiState: StateFlow<ArchiveUiState> =
        combine(
            closedMonthsFlow,
            selectedDetailFlow,
        ) { listState, detailState ->
            val activeMonth =
                when (listState) {
                    is ListLoadState.Loaded -> listState.activeMonth
                    ListLoadState.Loading, ListLoadState.Error -> clockProvider.currentYearMonth()
                }
            val summaries =
                when (listState) {
                    is ListLoadState.Loaded -> listState.summaries
                    ListLoadState.Loading, ListLoadState.Error -> emptyList()
                }
            ArchiveUiState(
                activeYearMonth = activeMonth,
                closedMonths = summaries,
                selectedMonthDetail = (detailState as? DetailLoadState.Loaded)?.detail,
                isLoadingList = listState is ListLoadState.Loading,
                isLoadingDetail = detailState is DetailLoadState.Loading,
                hasListLoadError = listState is ListLoadState.Error,
                hasDetailLoadError = detailState is DetailLoadState.Error,
            )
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
            is ArchiveIntent.SelectMonth -> {
                selectedMonthFlow.value = intent.yearMonth
            }

            ArchiveIntent.ClearSelectedMonth -> {
                selectedMonthFlow.value = null
            }

            ArchiveIntent.RetryLoad -> {
                val state = uiState.value
                if (state.hasListLoadError) {
                    listRetryTrigger.value = listRetryTrigger.value + 1
                }
                if (state.hasDetailLoadError) {
                    detailRetryTrigger.value = detailRetryTrigger.value + 1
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

    private sealed interface ListLoadState {
        data object Loading : ListLoadState

        data class Loaded(
            val activeMonth: YearMonth,
            val summaries: List<ArchivedMonthSummary>,
        ) : ListLoadState

        data object Error : ListLoadState
    }

    private sealed interface DetailLoadState {
        data object Idle : DetailLoadState

        data class Loading(
            val yearMonth: YearMonth,
        ) : DetailLoadState

        data class Loaded(
            val yearMonth: YearMonth,
            val detail: ArchivedMonthDetail,
        ) : DetailLoadState

        data class Error(
            val yearMonth: YearMonth,
        ) : DetailLoadState
    }
}
