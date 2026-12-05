package net.neoturbine.seshat.domain.usecase

import kotlinx.coroutines.flow.first
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverExecutionResult
import net.neoturbine.seshat.domain.model.RolloverOutcome
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

/**
 * Executes an atomic Monthly Reflection rollover using the append-only monthly snapshot model.
 *
 * - Enforces that [targetMonth] is strictly later than [closingMonth] (no early rollover).
 * - Detects when another device has already advanced `activeYearMonth` ([RolloverExecutionResult.AlreadyUpToDate])
 *   or synced additional prior-month open tasks ([RolloverExecutionResult.QueueOutdated]) before writing.
 * - Triages all OPEN tasks from months strictly before [targetMonth], leaving tasks already
 *   captured in [targetMonth] untouched in Daily Logs (`carryoverCount == 0`).
 * - Advances directly across single or multi-month gaps (e.g., Sep -> Dec or Dec -> Jan) in one pass.
 * - Marks carried-over closing rows as [TaskStatus.MIGRATED] (preserving original title history) and
 *   inserts linked target-month rows with `originTaskId = parent.id` and `carryoverCount + 1`.
 * - Marks completed/dropped closing rows as [TaskStatus.DONE] or [TaskStatus.CROSSED_OUT].
 * - Persists all task mutations AND advances `activeYearMonth` to [targetMonth] in one atomic
 *   repository transaction.
 */
class ExecuteMonthlyReflectionUseCase(
    private val taskRepository: TaskRepository,
    private val buildRolloverQueueUseCase: BuildRolloverQueueUseCase,
    private val clockProvider: ClockProvider,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    suspend operator fun invoke(
        closingMonth: YearMonth,
        targetMonth: YearMonth,
        decisions: Map<String, RolloverDecision>,
    ): RolloverExecutionResult {
        require(targetMonth.isAfter(closingMonth)) {
            "Cannot roll over from $closingMonth into $targetMonth; target month must be later."
        }

        val currentActiveMonth = taskRepository.observeJournalMeta().first().activeYearMonth
        if (!targetMonth.isAfter(currentActiveMonth)) {
            return RolloverExecutionResult.AlreadyUpToDate(activeYearMonth = currentActiveMonth)
        }

        val priorOpenTasks = taskRepository.getOpenTasksBeforeMonth(beforeMonth = targetMonth)
        val openQueue = buildRolloverQueueUseCase(targetMonth = targetMonth, tasks = priorOpenTasks)

        if (openQueue.any { task -> task.id !in decisions }) {
            return RolloverExecutionResult.QueueOutdated(
                refreshedQueue = openQueue,
                closingMonth = currentActiveMonth,
            )
        }

        val now = clockProvider.now()
        val today = clockProvider.today()
        val updatedClosing = mutableListOf<Task>()
        val insertedTarget = mutableListOf<Task>()
        var carriedCount = 0
        var doneCount = 0
        var crossedOutCount = 0

        openQueue.forEach { task ->
            val decision = decisions.getValue(task.id)
            when (
                applyDecision(
                    task = task,
                    decision = decision,
                    targetMonth = targetMonth,
                    today = today,
                    now = now,
                    updatedClosing = updatedClosing,
                    insertedTarget = insertedTarget,
                )
            ) {
                TaskStatus.MIGRATED -> carriedCount++
                TaskStatus.DONE -> doneCount++
                TaskStatus.CROSSED_OUT -> crossedOutCount++
                TaskStatus.OPEN -> Unit
            }
        }

        taskRepository.applyRollover(
            targetMonth = targetMonth,
            updatedClosingTasks = updatedClosing,
            insertedTargetTasks = insertedTarget,
            dailyReflectionDate = today,
        )

        return RolloverExecutionResult.Completed(
            RolloverOutcome(
                closingMonth = currentActiveMonth,
                targetMonth = targetMonth,
                carriedOverCount = carriedCount,
                markedDoneCount = doneCount,
                crossedOutCount = crossedOutCount,
            ),
        )
    }

    private fun applyDecision(
        task: Task,
        decision: RolloverDecision,
        targetMonth: YearMonth,
        today: LocalDate,
        now: Instant,
        updatedClosing: MutableList<Task>,
        insertedTarget: MutableList<Task>,
    ): TaskStatus =
        when (decision) {
            RolloverDecision.CarryOver -> {
                val carriedTargetDate = task.targetDate?.takeUnless { it.isBefore(today) }
                updatedClosing += task.copy(status = TaskStatus.MIGRATED, resolvedAt = now)
                insertedTarget +=
                    buildCarriedTask(
                        parent = task,
                        title = task.title,
                        targetMonth = targetMonth,
                        targetDate = carriedTargetDate,
                        now = now,
                    )
                TaskStatus.MIGRATED
            }

            is RolloverDecision.EditAndCarryOver -> {
                val trimmedTitle = decision.newTitle.trim()
                require(trimmedTitle.isNotEmpty()) {
                    "Edited title for task ${task.id} cannot be blank."
                }
                require(trimmedTitle.length <= Task.MAX_TITLE_LENGTH) {
                    "Edited title for task ${task.id} exceeds maximum length of ${Task.MAX_TITLE_LENGTH}."
                }
                // Keep original wording and target date on the closing-month MIGRATED snapshot for archive fidelity.
                updatedClosing += task.copy(status = TaskStatus.MIGRATED, resolvedAt = now)
                insertedTarget +=
                    buildCarriedTask(
                        parent = task,
                        title = trimmedTitle,
                        targetMonth = targetMonth,
                        targetDate = decision.targetDate,
                        now = now,
                    )
                TaskStatus.MIGRATED
            }

            RolloverDecision.MarkDone -> {
                updatedClosing += task.copy(status = TaskStatus.DONE, resolvedAt = now)
                TaskStatus.DONE
            }

            RolloverDecision.CrossOut -> {
                updatedClosing += task.copy(status = TaskStatus.CROSSED_OUT, resolvedAt = now)
                TaskStatus.CROSSED_OUT
            }
        }

    private fun buildCarriedTask(
        parent: Task,
        title: String,
        targetMonth: YearMonth,
        targetDate: LocalDate?,
        now: Instant,
    ): Task =
        Task(
            id = idGenerator(),
            title = title,
            status = TaskStatus.OPEN,
            loggedDate = parent.loggedDate,
            activeMonth = targetMonth,
            targetDate = targetDate,
            carryoverCount = parent.carryoverCount + 1,
            originTaskId = parent.id,
            resolvedAt = null,
            createdAt = now,
            sortOrder = parent.sortOrder,
        )
}
