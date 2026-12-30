package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.DailyLogSection
import net.neoturbine.seshat.domain.model.FeedOrdering
import net.neoturbine.seshat.domain.model.MonthFeed
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.YearMonth

/**
 * Projects a flat list of active-window tasks into structured [MonthFeed] sections.
 *
 * - Includes tasks belonging to [activeMonth] or any newer calendar month (`activeMonth >= activeMonth`)
 *   so tasks captured after a new month begins remain immediately visible prior to rollover.
 * - Excludes [TaskStatus.MIGRATED] rows defensively.
 * - Separates carried-over Monthly Spread entries (`carryoverCount >= 1`) from Daily Logs (`carryoverCount == 0`).
 * - Omits dates with zero logged entries (guilt-free off days).
 * - Orders Monthly Spread by highest carryoverCount descending, then earliest loggedDate ascending.
 * - Orders Daily Logs newest-first for daytime Feed or oldest-first for Daily Reflection.
 */
class BuildMonthFeedUseCase {
    operator fun invoke(
        activeMonth: YearMonth,
        tasks: List<Task>,
        ordering: FeedOrdering,
    ): MonthFeed =
        projectMonthFeed(
            month = activeMonth,
            tasks = tasks.filter { it.isVisibleInActiveWindow(activeMonth) },
            ordering = ordering,
        )
}

internal fun projectMonthFeed(
    month: YearMonth,
    tasks: List<Task>,
    ordering: FeedOrdering,
): MonthFeed {
    val (spreadTasks, dailyTasks) = tasks.partition { it.isMonthlySpread }
    val monthlySpread = spreadTasks.sortedWith(MonthlySpreadTaskComparator)
    val dailyGroups = dailyTasks.groupBy { it.loggedDate }
    val sortedDates =
        when (ordering) {
            FeedOrdering.NEWEST_FIRST -> dailyGroups.keys.sortedDescending()
            FeedOrdering.OLDEST_FIRST -> dailyGroups.keys.sorted()
        }
    val taskComparator =
        when (ordering) {
            FeedOrdering.NEWEST_FIRST -> ReverseChronologicalDailyTaskComparator
            FeedOrdering.OLDEST_FIRST -> ChronologicalDailyTaskComparator
        }
    val dailyLogs =
        sortedDates.map { date ->
            DailyLogSection(
                date = date,
                tasks = dailyGroups.getValue(date).sortedWith(taskComparator),
            )
        }
    return MonthFeed(
        activeMonth = month,
        dailyLogs = dailyLogs,
        monthlySpread = monthlySpread,
    )
}
