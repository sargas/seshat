package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.domain.model.DailyLogSection
import net.neoturbine.seshat.domain.model.Task
import java.time.YearMonth

/**
 * Pure-Kotlin projections for the read-only Past Months Archive.
 *
 * Includes DONE, CROSSED_OUT, and MIGRATED records to preserve full paper-journal fidelity.
 */
class BuildArchiveUseCase {
    fun mergeClosedMonths(
        activeMonth: YearMonth,
        existingMonths: List<YearMonth>,
        nextPageMonths: List<YearMonth>,
    ): List<YearMonth> =
        (existingMonths.asSequence() + nextPageMonths.asSequence())
            .filter { it.isBefore(activeMonth) }
            .distinct()
            .sortedDescending()
            .toList()

    fun buildArchivedMonthDetail(
        yearMonth: YearMonth,
        tasks: List<Task>,
    ): ArchivedMonthDetail {
        val monthTasks = tasks.filter { it.activeMonth == yearMonth }

        val monthlySpread =
            monthTasks
                .filter { it.isMonthlySpread }
                .sortedWith(MonthlySpreadTaskComparator)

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
                        tasks = dailyGroups.getValue(date).sortedWith(ChronologicalDailyTaskComparator),
                    )
                }

        return ArchivedMonthDetail(
            yearMonth = yearMonth,
            monthlySpread = monthlySpread,
            dailyLogs = dailyLogs,
        )
    }
}
