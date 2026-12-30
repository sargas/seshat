package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.Task
import java.time.YearMonth

/**
 * Builds the deterministic oldest-to-newest triage queue of OPEN tasks for Monthly Reflection.
 *
 * Includes all OPEN tasks from months strictly before [targetMonth] so tasks already captured
 * in the new current calendar month are never unnecessarily triaged or marked as carried over.
 *
 * Carried-over Monthly Spread tasks appear first (highest carryoverCount descending,
 * then earliest loggedDate ascending), followed by Daily Log open tasks in ascending
 * chronological order.
 */
class BuildRolloverQueueUseCase {
    operator fun invoke(
        targetMonth: YearMonth,
        tasks: List<Task>,
    ): List<Task> {
        val (spreadTasks, dailyTasks) =
            tasks
                .filter { it.isPriorOpenBefore(targetMonth) }
                .partition { it.isMonthlySpread }

        return spreadTasks.sortedWith(MonthlySpreadTaskComparator) +
            dailyTasks.sortedWith(ChronologicalDailyTaskComparator)
    }
}
