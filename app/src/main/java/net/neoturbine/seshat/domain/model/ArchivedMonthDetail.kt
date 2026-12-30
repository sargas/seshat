package net.neoturbine.seshat.domain.model

import java.time.YearMonth

/**
 * Strictly read-only chronological projection of a closed month's journal snapshot,
 * including completed, crossed-out, and migrated items.
 */
typealias ArchivedMonthDetail = MonthFeed

/**
 * One bounded, reverse-chronological page of closed months from the synced archive index.
 */
data class ArchivedMonthsPage(
    val months: List<YearMonth>,
    val hasMore: Boolean,
)
