package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.domain.model.FeedOrdering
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
    ): ArchivedMonthDetail =
        projectMonthFeed(
            month = yearMonth,
            tasks = tasks.filter { it.activeMonth == yearMonth },
            ordering = FeedOrdering.OLDEST_FIRST,
        )
}
