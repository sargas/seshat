package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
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
        val openTasks =
            tasks.filter { task ->
                task.activeMonth.isBefore(targetMonth) && task.status == TaskStatus.OPEN
            }

        val spreadTasks =
            openTasks
                .filter { it.isMonthlySpread }
                .sortedWith(
                    compareByDescending<Task> { it.carryoverCount }
                        .thenBy { it.loggedDate }
                        .thenBy { it.createdAt }
                        .thenBy { it.sortOrder }
                        .thenBy { it.id },
                )

        val dailyTasks =
            openTasks
                .filterNot { it.isMonthlySpread }
                .sortedWith(
                    compareBy<Task> { it.loggedDate }
                        .thenBy { it.createdAt }
                        .thenBy { it.sortOrder }
                        .thenBy { it.id },
                )

        return spreadTasks + dailyTasks
    }
}
