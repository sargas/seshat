package net.neoturbine.seshat.presentation.archive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.presentation.RetryableSharedStream
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveViewModel(
    private val taskRepository: TaskRepository,
    private val buildArchiveUseCase: BuildArchiveUseCase,
    private val clockProvider: ClockProvider,
    private val pageSize: Int = DEFAULT_PAGE_SIZE,
) : ViewModel() {
    private val listState =
        MutableStateFlow(
            ArchiveListState(
                activeYearMonth = clockProvider.currentYearMonth(),
            ),
        )
    private val selectedMonth = MutableStateFlow<YearMonth?>(null)
    private val detailRetryTrigger = MutableStateFlow(0L)
    private val activeMonthStream =
        RetryableSharedStream(scope = viewModelScope) {
            taskRepository
                .observeJournalMeta()
                .map { meta -> meta.activeYearMonth }
                .distinctUntilChanged()
        }
    private var loadMoreJob: Job? = null

    private val selectedMonthDetailFlow: Flow<ArchiveMonthUiState?> =
        combine(selectedMonth, detailRetryTrigger) { month, tick -> month to tick }
            .distinctUntilChanged()
            .flatMapLatest { (month, _) ->
                if (month == null) {
                    flowOf(null)
                } else {
                    taskRepository
                        .observeAllTasksForMonth(month)
                        .map { tasks ->
                            ArchiveMonthUiState(
                                yearMonth = month,
                                detail =
                                    buildArchiveUseCase.buildArchivedMonthDetail(
                                        yearMonth = month,
                                        tasks = tasks,
                                    ),
                                isLoading = false,
                                hasLoadError = false,
                            )
                        }.onStart {
                            emit(
                                ArchiveMonthUiState(
                                    yearMonth = month,
                                    isLoading = true,
                                    hasLoadError = false,
                                ),
                            )
                        }.catch { error ->
                            if (error is CancellationException) throw error
                            emit(
                                ArchiveMonthUiState(
                                    yearMonth = month,
                                    isLoading = false,
                                    hasLoadError = true,
                                ),
                            )
                        }
                }
            }

    val uiState: StateFlow<ArchiveUiState> =
        combine(listState, selectedMonthDetailFlow) { list, detail ->
            ArchiveUiState(
                activeYearMonth = list.activeYearMonth,
                closedMonths = list.closedMonths,
                isLoadingList = list.isLoadingList,
                hasListLoadError = list.hasListLoadError,
                hasMoreMonths = list.hasMoreMonths,
                isLoadingMore = list.isLoadingMore,
                hasLoadMoreError = list.hasLoadMoreError,
                selectedMonthDetail = detail,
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

    init {
        require(pageSize > 0) { "Archive page size must be positive, was $pageSize" }
        observeArchiveHeaderAndFirstPage()
    }

    private fun observeArchiveHeaderAndFirstPage() {
        viewModelScope.launch {
            activeMonthStream.values.collectLatest { activeMonthResult ->
                loadMoreJob?.cancel()
                loadMoreJob = null
                val activeMonth =
                    activeMonthResult.getOrElse {
                        listState.value =
                            ArchiveListState(
                                activeYearMonth = clockProvider.currentYearMonth(),
                                isLoadingList = false,
                                hasListLoadError = true,
                            )
                        return@collectLatest
                    }
                loadFirstPage(activeMonth)
            }
        }
    }

    private suspend fun loadFirstPage(activeMonth: YearMonth) {
        listState.value =
            ArchiveListState(
                activeYearMonth = activeMonth,
                isLoadingList = true,
                hasListLoadError = false,
            )
        try {
            val firstPage =
                taskRepository.getArchivedMonthsPage(
                    beforeMonth = activeMonth,
                    pageSize = pageSize,
                )
            listState.value =
                ArchiveListState(
                    activeYearMonth = activeMonth,
                    closedMonths =
                        buildArchiveUseCase.mergeClosedMonths(
                            activeMonth = activeMonth,
                            existingMonths = emptyList(),
                            nextPageMonths = firstPage.months,
                        ),
                    isLoadingList = false,
                    hasListLoadError = false,
                    hasMoreMonths = firstPage.hasMore,
                    isLoadingMore = false,
                    hasLoadMoreError = false,
                )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            listState.value =
                ArchiveListState(
                    activeYearMonth = activeMonth,
                    isLoadingList = false,
                    hasListLoadError = true,
                )
        }
    }

    fun onIntent(intent: ArchiveIntent) {
        when (intent) {
            ArchiveIntent.RetryLoad -> {
                if (listState.value.hasListLoadError) {
                    activeMonthStream.retry()
                }
            }

            ArchiveIntent.LoadMore -> {
                loadNextPage()
            }

            is ArchiveIntent.SelectMonth -> {
                selectedMonth.value = intent.yearMonth
            }

            ArchiveIntent.RetryMonthDetail -> {
                if (uiState.value.selectedMonthDetail?.hasLoadError == true) {
                    detailRetryTrigger.update { it + 1L }
                }
            }
        }
    }

    private fun loadNextPage() {
        val current = listState.value
        val canLoadMore =
            !current.isLoadingList &&
                !current.hasListLoadError &&
                !current.isLoadingMore &&
                current.hasMoreMonths
        if (!canLoadMore) return
        val cursor = current.closedMonths.lastOrNull() ?: return
        val expectedActiveMonth = current.activeYearMonth

        listState.update {
            it.copy(
                isLoadingMore = true,
                hasLoadMoreError = false,
            )
        }

        loadMoreJob?.cancel()
        loadMoreJob =
            viewModelScope.launch {
                try {
                    val page =
                        taskRepository.getArchivedMonthsPage(
                            beforeMonth = cursor,
                            pageSize = pageSize,
                        )
                    listState.update { state ->
                        if (state.activeYearMonth != expectedActiveMonth) return@update state
                        state.copy(
                            closedMonths =
                                buildArchiveUseCase.mergeClosedMonths(
                                    activeMonth = expectedActiveMonth,
                                    existingMonths = state.closedMonths,
                                    nextPageMonths = page.months,
                                ),
                            hasMoreMonths = page.hasMore,
                            isLoadingMore = false,
                            hasLoadMoreError = false,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    listState.update { state ->
                        if (state.activeYearMonth != expectedActiveMonth) return@update state
                        state.copy(
                            isLoadingMore = false,
                            hasLoadMoreError = true,
                        )
                    }
                }
            }
    }

    private data class ArchiveListState(
        val activeYearMonth: YearMonth,
        val closedMonths: List<YearMonth> = emptyList(),
        val isLoadingList: Boolean = true,
        val hasListLoadError: Boolean = false,
        val hasMoreMonths: Boolean = false,
        val isLoadingMore: Boolean = false,
        val hasLoadMoreError: Boolean = false,
    )

    companion object {
        const val DEFAULT_PAGE_SIZE: Int = TaskRepository.DEFAULT_ARCHIVED_MONTHS_PAGE_SIZE
    }
}
