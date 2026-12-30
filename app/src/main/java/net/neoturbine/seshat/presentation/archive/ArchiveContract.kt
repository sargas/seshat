package net.neoturbine.seshat.presentation.archive

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import java.time.YearMonth

@Immutable
data class ArchiveUiState(
    val activeYearMonth: YearMonth,
    val closedMonths: List<YearMonth> = emptyList(),
    val isLoadingList: Boolean = true,
    val hasListLoadError: Boolean = false,
    val hasMoreMonths: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasLoadMoreError: Boolean = false,
    val selectedMonthDetail: ArchiveMonthUiState? = null,
)

sealed interface ArchiveIntent {
    data object RetryLoad : ArchiveIntent

    data object LoadMore : ArchiveIntent

    data class SelectMonth(
        val yearMonth: YearMonth?,
    ) : ArchiveIntent

    data object RetryMonthDetail : ArchiveIntent
}

@Immutable
data class ArchiveMonthUiState(
    val yearMonth: YearMonth,
    val detail: ArchivedMonthDetail? = null,
    val isLoading: Boolean = true,
    val hasLoadError: Boolean = false,
) {
    val hasOpenTasks: Boolean
        get() =
            detail?.let { archived ->
                archived.monthlySpread.any { it.isOpen } ||
                    archived.dailyLogs.any { section -> section.tasks.any { it.isOpen } }
            } == true
}
