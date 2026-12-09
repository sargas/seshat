package net.neoturbine.seshat.domain.model

import java.time.LocalDate
import java.time.YearMonth

enum class FeedOrdering {
    NEWEST_FIRST,
    OLDEST_FIRST,
}

data class DailyLogSection(
    val date: LocalDate,
    val tasks: List<Task>,
)

data class MonthFeed(
    val activeMonth: YearMonth,
    val dailyLogs: List<DailyLogSection>,
    val monthlySpread: List<Task>,
    val openTaskCount: Int,
) {
    val isEmpty: Boolean
        get() = dailyLogs.isEmpty() && monthlySpread.isEmpty()

    fun hasEntriesOutsideDate(date: LocalDate): Boolean =
        monthlySpread.any { it.loggedDate != date } ||
            dailyLogs.any { it.date != date && it.tasks.isNotEmpty() }
}
