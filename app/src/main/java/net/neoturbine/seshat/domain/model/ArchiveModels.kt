package net.neoturbine.seshat.domain.model

import java.time.YearMonth

/**
 * High-level summary of a closed calendar month displayed in the Past Months Archive list.
 */
data class ArchivedMonthSummary(
    val yearMonth: YearMonth,
    val doneCount: Int,
    val migratedCount: Int,
    val crossedOutCount: Int,
    val totalCount: Int,
)

/**
 * Strictly read-only chronological projection of a closed month's journal snapshot,
 * including completed, crossed-out, and migrated items.
 */
data class ArchivedMonthDetail(
    val yearMonth: YearMonth,
    val monthlySpread: List<Task>,
    val dailyLogs: List<DailyLogSection>,
) {
    val isEmpty: Boolean
        get() = monthlySpread.isEmpty() && dailyLogs.isEmpty()
}
