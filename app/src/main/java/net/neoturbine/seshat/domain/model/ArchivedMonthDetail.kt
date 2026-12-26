package net.neoturbine.seshat.domain.model

import java.time.YearMonth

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

/**
 * One bounded, reverse-chronological page of closed months from the synced archive index.
 */
data class ArchivedMonthsPage(
    val months: List<YearMonth>,
    val hasMore: Boolean,
) {
    val nextCursor: YearMonth?
        get() = months.lastOrNull()
}
