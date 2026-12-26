package net.neoturbine.seshat.presentation.archive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveViewModel(
    private val taskRepository: TaskRepository,
    private val buildArchiveUseCase: BuildArchiveUseCase,
    private val clockProvider: ClockProvider,
    private val pageSize: Int = DEFAULT_PAGE_SIZE,
) : ViewModel() {
    private val _uiState =
        MutableStateFlow(
            ArchiveUiState(
                activeYearMonth = clockProvider.currentYearMonth(),
                isLoadingList = true,
            ),
        )
    val uiState: StateFlow<ArchiveUiState> = _uiState.asStateFlow()

    private val listRetryTrigger = MutableStateFlow(0L)
    private var loadMoreJob: Job? = null

    init {
        require(pageSize > 0) { "Archive page size must be positive, was $pageSize" }
        observeArchiveHeaderAndFirstPage()
    }

    private fun observeArchiveHeaderAndFirstPage() {
        viewModelScope.launch {
            listRetryTrigger
                .flatMapLatest { _ ->
                    taskRepository
                        .observeJournalMeta()
                        .map { meta -> meta.activeYearMonth }
                        .distinctUntilChanged()
                        .map { Result.success(it) }
                        .catch { error ->
                            if (error is CancellationException) throw error
                            emit(Result.failure(error))
                        }
                }.collectLatest { activeMonthResult ->
                    loadMoreJob?.cancel()
                    loadMoreJob = null
                    val activeMonth =
                        activeMonthResult.getOrElse {
                            _uiState.value =
                                ArchiveUiState(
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
        _uiState.value =
            ArchiveUiState(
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
            _uiState.value =
                ArchiveUiState(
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
            _uiState.value =
                ArchiveUiState(
                    activeYearMonth = activeMonth,
                    isLoadingList = false,
                    hasListLoadError = true,
                )
        }
    }

    fun onIntent(intent: ArchiveIntent) {
        when (intent) {
            ArchiveIntent.RetryLoad -> {
                if (_uiState.value.hasListLoadError) {
                    listRetryTrigger.value = listRetryTrigger.value + 1
                }
            }

            ArchiveIntent.LoadMore -> {
                loadNextPage()
            }
        }
    }

    private fun loadNextPage() {
        val current = _uiState.value
        val canLoadMore =
            !current.isLoadingList &&
                !current.hasListLoadError &&
                !current.isLoadingMore &&
                current.hasMoreMonths
        if (!canLoadMore) return
        val cursor = current.closedMonths.lastOrNull() ?: return
        val expectedActiveMonth = current.activeYearMonth

        _uiState.update {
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
                    _uiState.update { state ->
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
                    _uiState.update { state ->
                        if (state.activeYearMonth != expectedActiveMonth) return@update state
                        state.copy(
                            isLoadingMore = false,
                            hasLoadMoreError = true,
                        )
                    }
                }
            }
    }

    companion object {
        const val DEFAULT_PAGE_SIZE: Int = TaskRepository.DEFAULT_ARCHIVED_MONTHS_PAGE_SIZE
    }
}
