package net.neoturbine.seshat.presentation.archive

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.domain.model.ArchivedMonthSummary
import java.time.YearMonth

@Immutable
data class ArchiveUiState(
    val activeYearMonth: YearMonth,
    val closedMonths: List<ArchivedMonthSummary> = emptyList(),
    val isLoadingList: Boolean = true,
    val hasListLoadError: Boolean = false,
)

sealed interface ArchiveIntent {
    data object RetryLoad : ArchiveIntent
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

sealed interface ArchiveMonthIntent {
    data object RetryLoad : ArchiveMonthIntent
}
