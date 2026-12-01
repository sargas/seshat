package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.domain.model.ArchivedMonthSummary
import net.neoturbine.seshat.domain.model.DailyLogSection
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.YearMonth

/**
 * Pure-Kotlin projections for the read-only Past Months Archive.
 *
 * Includes DONE, CROSSED_OUT, and MIGRATED records to preserve full paper-journal fidelity.
 */
class BuildArchiveUseCase {
    fun buildClosedMonthSummaries(
        activeMonth: YearMonth,
        closedTasks: List<Task>,
    ): List<ArchivedMonthSummary> =
        closedTasks
            .filter { it.activeMonth.isBefore(activeMonth) }
            .groupBy { it.activeMonth }
            .entries
            .sortedByDescending { it.key }
            .map { (month, tasks) ->
                ArchivedMonthSummary(
                    yearMonth = month,
                    doneCount = tasks.count { it.status == TaskStatus.DONE },
                    migratedCount = tasks.count { it.status == TaskStatus.MIGRATED },
                    crossedOutCount = tasks.count { it.status == TaskStatus.CROSSED_OUT },
                    totalCount = tasks.size,
                )
            }

    fun buildArchivedMonthDetail(
        yearMonth: YearMonth,
        tasks: List<Task>,
    ): ArchivedMonthDetail {
        val monthTasks = tasks.filter { it.activeMonth == yearMonth }

        val monthlySpread =
            monthTasks
                .filter { it.isMonthlySpread }
                .sortedWith(
                    compareByDescending<Task> { it.carryoverCount }
                        .thenBy { it.loggedDate }
                        .thenBy { it.createdAt }
                        .thenBy { it.sortOrder }
                        .thenBy { it.id },
                )

        val dailyGroups =
            monthTasks
                .filterNot { it.isMonthlySpread }
                .groupBy { it.loggedDate }

        val dailyLogs =
            dailyGroups.keys
                .sorted()
                .map { date ->
                    DailyLogSection(
                        date = date,
                        tasks =
                            dailyGroups.getValue(date).sortedWith(
                                compareBy<Task> { it.createdAt }
                                    .thenBy { it.sortOrder }
                                    .thenBy { it.id },
                            ),
                    )
                }

        return ArchivedMonthDetail(
            yearMonth = yearMonth,
            monthlySpread = monthlySpread,
            dailyLogs = dailyLogs,
        )
    }
}
