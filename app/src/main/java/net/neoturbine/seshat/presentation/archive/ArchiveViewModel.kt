package net.neoturbine.seshat.presentation.archive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.DefaultDispatcherProvider
import net.neoturbine.seshat.domain.port.DispatcherProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveViewModel(
    private val taskRepository: TaskRepository,
    private val buildArchiveUseCase: BuildArchiveUseCase,
    private val clockProvider: ClockProvider,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
) : ViewModel() {
    private val selectedMonthFlow = MutableStateFlow<YearMonth?>(null)

    private val closedMonthsFlow =
        taskRepository
            .observeActiveYearMonth()
            .flatMapLatest { activeMonth ->
                taskRepository
                    .observeClosedMonthsTasks(beforeMonth = activeMonth)
                    .map { closedTasks ->
                        activeMonth to
                            buildArchiveUseCase.buildClosedMonthSummaries(
                                activeMonth = activeMonth,
                                closedTasks = closedTasks,
                            )
                    }
            }.flowOn(dispatcherProvider.default)

    private val selectedDetailFlow =
        selectedMonthFlow
            .flatMapLatest { month ->
                if (month == null) {
                    flowOf<Pair<YearMonth?, ArchivedMonthDetail?>>(null to null)
                } else {
                    taskRepository
                        .observeAllTasksForMonth(month)
                        .map { tasks ->
                            month to
                                buildArchiveUseCase.buildArchivedMonthDetail(
                                    yearMonth = month,
                                    tasks = tasks,
                                )
                        }
                }
            }.flowOn(dispatcherProvider.default)

    val uiState: StateFlow<ArchiveUiState> =
        combine(
            closedMonthsFlow,
            selectedMonthFlow,
            selectedDetailFlow,
        ) { (activeMonth, summaries), requestedMonth, (loadedMonth, detail) ->
            ArchiveUiState(
                activeYearMonth = activeMonth,
                closedMonths = summaries,
                selectedMonth = requestedMonth,
                selectedMonthDetail = if (requestedMonth == loadedMonth) detail else null,
                isLoadingList = false,
                isLoadingDetail = requestedMonth != null && requestedMonth != loadedMonth,
            )
        }.catch { error ->
            val nonCancellationCause =
                generateSequence(error) { it.cause }
                    .firstOrNull { it !is CancellationException }
            if (nonCancellationCause == null && error is CancellationException) throw error
            emit(
                ArchiveUiState(
                    activeYearMonth = clockProvider.currentYearMonth(),
                    isLoadingList = false,
                    isLoadingDetail = false,
                ),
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
        }
    }
}
