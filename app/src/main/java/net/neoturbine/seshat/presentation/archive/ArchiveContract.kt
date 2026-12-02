package net.neoturbine.seshat.presentation.archive

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.domain.model.ArchivedMonthSummary
import java.time.YearMonth

@Immutable
data class ArchiveUiState(
    val activeYearMonth: YearMonth,
    val closedMonths: List<ArchivedMonthSummary> = emptyList(),
    val selectedMonth: YearMonth? = null,
    val selectedMonthDetail: ArchivedMonthDetail? = null,
    val isLoadingList: Boolean = true,
    val isLoadingDetail: Boolean = false,
)

sealed interface ArchiveIntent {
    data class SelectMonth(
        val yearMonth: YearMonth,
    ) : ArchiveIntent

    data object ClearSelectedMonth : ArchiveIntent
}
