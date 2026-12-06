package net.neoturbine.seshat.presentation.archive

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.domain.model.ArchivedMonthSummary
import java.time.YearMonth

@Immutable
data class ArchiveUiState(
    val activeYearMonth: YearMonth,
    val closedMonths: List<ArchivedMonthSummary> = emptyList(),
    val selectedMonthDetail: ArchivedMonthDetail? = null,
    val isLoadingList: Boolean = true,
    val isLoadingDetail: Boolean = false,
    val hasListLoadError: Boolean = false,
    val hasDetailLoadError: Boolean = false,
)

sealed interface ArchiveIntent {
    data class SelectMonth(
        val yearMonth: YearMonth,
    ) : ArchiveIntent

    data object ClearSelectedMonth : ArchiveIntent

    data object RetryLoad : ArchiveIntent
}
