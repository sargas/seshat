package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.ReflectionEligibility
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.LocalDate
import java.time.YearMonth

/**
 * Evaluates whether monthly reflection, daily reflection, or no reflection is currently pending
 * for a journal snapshot on a given calendar day.
 *
 * Rules:
 * - Only non-migrated tasks in `activeMonth >= meta.activeYearMonth` count as active entries;
 *   only open tasks in `activeMonth < meta.activeYearMonth` count as prior-month open tasks.
 * - Monthly reflection takes precedence whenever the calendar month has advanced past
 *   `meta.activeYearMonth` and there is at least one active entry logged outside `today` or any
 *   prior-month open task, OR when late-synced prior-month open tasks exist in the current month.
 * - Daily reflection is pending only when no monthly reflection is pending, at least one active
 *   entry was logged outside `today`, and `meta.lastDailyReflectionDate` is unset or before `today`.
 */
class EvaluateReflectionStatusUseCase {
    operator fun invoke(
        today: LocalDate,
        meta: JournalMeta,
        activeTasks: List<Task>,
        priorOpenTasks: List<Task>,
    ): ReflectionStatus =
        evaluateDetailed(
            today = today,
            meta = meta,
            activeTasks = activeTasks,
            priorOpenTasks = priorOpenTasks,
        ).status

    fun evaluateDetailed(
        today: LocalDate,
        meta: JournalMeta,
        activeTasks: List<Task>,
        priorOpenTasks: List<Task>,
    ): ReflectionEligibility {
        val currentMonth = YearMonth.from(today)
        val hasEntriesOutsideToday =
            activeTasks.any { task ->
                !task.activeMonth.isBefore(meta.activeYearMonth) &&
                    task.status != TaskStatus.MIGRATED &&
                    task.loggedDate != today
            }
        val hasPriorOpenTasks =
            priorOpenTasks.any { task ->
                task.activeMonth.isBefore(meta.activeYearMonth) &&
                    task.status == TaskStatus.OPEN
            }

        val pendingRolloverTarget =
            if (currentMonth.isAfter(meta.activeYearMonth) &&
                (hasEntriesOutsideToday || hasPriorOpenTasks)
            ) {
                currentMonth
            } else {
                null
            }
        val hasLateSyncedPriorOpenTasks =
            pendingRolloverTarget == null && hasPriorOpenTasks

        val lastDailyReflectionDate = meta.lastDailyReflectionDate
        val isDailyPending =
            pendingRolloverTarget == null &&
                !hasLateSyncedPriorOpenTasks &&
                hasEntriesOutsideToday &&
                (lastDailyReflectionDate == null || lastDailyReflectionDate.isBefore(today))

        val status =
            when {
                pendingRolloverTarget != null || hasLateSyncedPriorOpenTasks -> ReflectionStatus.MONTHLY_PENDING
                isDailyPending -> ReflectionStatus.DAILY_PENDING
                else -> ReflectionStatus.CLEAR
            }

        return ReflectionEligibility(
            status = status,
            pendingRolloverTarget = pendingRolloverTarget,
            hasLateSyncedPriorOpenTasks = hasLateSyncedPriorOpenTasks,
        )
    }
}
