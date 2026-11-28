package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverOutcome
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import java.time.YearMonth
import java.util.UUID

/**
 * Executes an atomic Monthly Reflection rollover using the append-only monthly snapshot model.
 *
 * - Enforces that [targetMonth] is strictly later than [closingMonth] (no early rollover).
 * - Advances directly across single or multi-month gaps (e.g., Sep -> Dec or Dec -> Jan) in one pass.
 * - Marks carried-over closing rows as [TaskStatus.MIGRATED] (preserving original title history) and
 *   inserts linked target-month rows with `originTaskId = parent.id` and `carryoverCount + 1`.
 * - Marks completed/dropped closing rows as [TaskStatus.DONE] or [TaskStatus.CROSSED_OUT].
 * - Advances `activeYearMonth` to [targetMonth] after persisting mutations.
 */
class ExecuteMonthlyReflectionUseCase(
    private val taskRepository: TaskRepository,
    private val preferencesRepository: JournalPreferencesRepository,
    private val buildRolloverQueueUseCase: BuildRolloverQueueUseCase,
    private val clockProvider: ClockProvider,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {

    suspend operator fun invoke(
        closingMonth: YearMonth,
        targetMonth: YearMonth,
        decisions: Map<String, RolloverDecision>
    ): RolloverOutcome {
        require(targetMonth.isAfter(closingMonth)) {
            "Cannot roll over from $closingMonth into $targetMonth; target month must be later."
        }

        val closingTasks = taskRepository.getActiveMonthTasks(closingMonth)
        val openQueue = buildRolloverQueueUseCase(closingMonth = closingMonth, tasks = closingTasks)

        val now = clockProvider.now()
        val today = clockProvider.today()
        val updatedClosing = mutableListOf<Task>()
        val insertedTarget = mutableListOf<Task>()
        var carriedCount = 0
        var doneCount = 0
        var crossedOutCount = 0

        openQueue.forEach { task ->
            val decision = requireNotNull(decisions[task.id]) {
                "Missing rollover decision for open task ${task.id}."
            }

            when (decision) {
                RolloverDecision.CarryOver -> {
                    val carriedTargetDate = task.targetDate?.takeUnless { it.isBefore(today) }
                    updatedClosing += task.copy(
                        status = TaskStatus.MIGRATED,
                        resolvedAt = now
                    )
                    insertedTarget += Task(
                        id = idGenerator(),
                        title = task.title,
                        status = TaskStatus.OPEN,
                        loggedDate = task.loggedDate,
                        activeMonth = targetMonth,
                        targetDate = carriedTargetDate,
                        carryoverCount = task.carryoverCount + 1,
                        originTaskId = task.id,
                        resolvedAt = null,
                        createdAt = now,
                        sortOrder = task.sortOrder
                    )
                    carriedCount++
                }

                is RolloverDecision.EditAndCarryOver -> {
                    val trimmedTitle = decision.newTitle.trim()
                    require(trimmedTitle.isNotEmpty()) {
                        "Edited title for task ${task.id} cannot be blank."
                    }
                    // Keep original wording and target date on the closing-month MIGRATED snapshot for archive fidelity.
                    updatedClosing += task.copy(
                        status = TaskStatus.MIGRATED,
                        resolvedAt = now
                    )
                    insertedTarget += Task(
                        id = idGenerator(),
                        title = trimmedTitle,
                        status = TaskStatus.OPEN,
                        loggedDate = task.loggedDate,
                        activeMonth = targetMonth,
                        targetDate = decision.targetDate,
                        carryoverCount = task.carryoverCount + 1,
                        originTaskId = task.id,
                        resolvedAt = null,
                        createdAt = now,
                        sortOrder = task.sortOrder
                    )
                    carriedCount++
                }

                RolloverDecision.MarkDone -> {
                    updatedClosing += task.copy(
                        status = TaskStatus.DONE,
                        resolvedAt = now
                    )
                    doneCount++
                }

                RolloverDecision.CrossOut -> {
                    updatedClosing += task.copy(
                        status = TaskStatus.CROSSED_OUT,
                        resolvedAt = now
                    )
                    crossedOutCount++
                }
            }
        }

        if (updatedClosing.isNotEmpty() || insertedTarget.isNotEmpty()) {
            taskRepository.applyRollover(
                updatedClosingTasks = updatedClosing,
                insertedTargetTasks = insertedTarget
            )
        }

        preferencesRepository.setActiveYearMonth(targetMonth)

        return RolloverOutcome(
            closingMonth = closingMonth,
            targetMonth = targetMonth,
            carriedOverCount = carriedCount,
            markedDoneCount = doneCount,
            crossedOutCount = crossedOutCount
        )
    }
}
