package net.neoturbine.seshat.domain.usecase

import kotlinx.coroutines.flow.first
import net.neoturbine.seshat.domain.model.RolloverCommitResult
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverExecutionResult
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.domain.model.RolloverOutcome
import net.neoturbine.seshat.domain.model.RolloverPlan
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.deterministicCarriedTaskId
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Executes an atomic, idempotent Monthly Reflection rollover or late-synced recovery pass using
 * the append-only monthly snapshot model.
 *
 * - Validates [targetMonth] against `clockProvider.currentYearMonth()` (no future-month rollover).
 * - Requires online connectivity before committing so server-side preconditions protect against
 *   empty-cache rollovers and cross-device races.
 * - Generates deterministic fixed-length carried-task IDs per `(parentId, targetMonth)` so
 *   concurrent or retried rollovers never create duplicate carried tasks.
 * - Supports both [RolloverMode.MONTHLY_ADVANCE] (advances `activeYearMonth` and covers today's
 *   daily reflection) and [RolloverMode.LATE_SYNCED_RECOVERY] (triages prior-month OPEN tasks
 *   without advancing `activeYearMonth` or modifying `lastDailyReflectionDate`).
 */
class ExecuteMonthlyReflectionUseCase(
    private val taskRepository: TaskRepository,
    private val buildRolloverQueueUseCase: BuildRolloverQueueUseCase,
    private val clockProvider: ClockProvider,
    private val connectivityRepository: ConnectivityRepository,
    private val idGenerator: (parentId: String, targetMonth: YearMonth) -> String = ::deterministicCarriedTaskId,
) {
    suspend operator fun invoke(
        closingMonth: YearMonth,
        targetMonth: YearMonth,
        decisions: Map<String, RolloverDecision>,
        mode: RolloverMode = RolloverMode.MONTHLY_ADVANCE,
    ): RolloverExecutionResult {
        validateRequest(closingMonth = closingMonth, targetMonth = targetMonth, mode = mode)
        if (connectivityRepository.isCurrentlyOffline()) {
            return RolloverExecutionResult.Offline
        }

        val currentActiveMonth = taskRepository.observeJournalMeta().first().activeYearMonth
        if (isAlreadyUpToDate(mode = mode, targetMonth = targetMonth, currentActiveMonth = currentActiveMonth)) {
            return RolloverExecutionResult.AlreadyUpToDate(activeYearMonth = currentActiveMonth)
        }

        val priorOpenTasks = taskRepository.getOpenTasksBeforeMonth(beforeMonth = targetMonth)
        val openQueue = buildRolloverQueueUseCase(targetMonth = targetMonth, tasks = priorOpenTasks)
        val preflightBlock =
            checkQueuePreflight(
                mode = mode,
                openQueue = openQueue,
                decisions = decisions,
                currentActiveMonth = currentActiveMonth,
            )
        if (preflightBlock != null) return preflightBlock

        val today = clockProvider.today()
        val plan =
            buildRolloverPlan(openQueue = openQueue, decisions = decisions, targetMonth = targetMonth, today = today)
        val advanceActiveMonth = mode == RolloverMode.MONTHLY_ADVANCE
        val commitResult =
            taskRepository.applyRollover(
                targetMonth = targetMonth,
                updatedClosingTasks = plan.updatedClosing,
                insertedTargetTasks = plan.insertedTarget,
                dailyReflectionDate = if (advanceActiveMonth) today else null,
                advanceActiveMonth = advanceActiveMonth,
            )

        return mapCommitResult(
            commitResult = commitResult,
            currentActiveMonth = currentActiveMonth,
            targetMonth = targetMonth,
            mode = mode,
            plan = plan,
        )
    }

    private fun validateRequest(
        closingMonth: YearMonth,
        targetMonth: YearMonth,
        mode: RolloverMode,
    ) {
        val currentCalendarMonth = clockProvider.currentYearMonth()
        require(!targetMonth.isAfter(currentCalendarMonth)) {
            "Cannot roll over into future month $targetMonth (current calendar month is $currentCalendarMonth)."
        }
        when (mode) {
            RolloverMode.MONTHLY_ADVANCE -> {
                require(targetMonth.isAfter(closingMonth)) {
                    "Cannot roll over from $closingMonth into $targetMonth; target month must be later."
                }
            }

            RolloverMode.LATE_SYNCED_RECOVERY -> {
                require(targetMonth == closingMonth) {
                    "Late-synced recovery must target the active month ($closingMonth), not $targetMonth."
                }
            }
        }
    }

    private fun checkQueuePreflight(
        mode: RolloverMode,
        openQueue: List<Task>,
        decisions: Map<String, RolloverDecision>,
        currentActiveMonth: YearMonth,
    ): RolloverExecutionResult? =
        when {
            mode == RolloverMode.LATE_SYNCED_RECOVERY && openQueue.isEmpty() -> {
                RolloverExecutionResult.AlreadyUpToDate(activeYearMonth = currentActiveMonth)
            }

            openQueue.any { task -> task.id !in decisions } -> {
                RolloverExecutionResult.QueueOutdated(
                    refreshedQueue = openQueue,
                    closingMonth = currentActiveMonth,
                )
            }

            else -> {
                null
            }
        }

    private fun buildRolloverPlan(
        openQueue: List<Task>,
        decisions: Map<String, RolloverDecision>,
        targetMonth: YearMonth,
        today: LocalDate,
    ): RolloverPlan {
        val now = clockProvider.now()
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
        return RolloverPlan(
            updatedClosing = updatedClosing,
            insertedTarget = insertedTarget,
            carriedCount = carriedCount,
            doneCount = doneCount,
            crossedOutCount = crossedOutCount,
        )
    }

    private suspend fun mapCommitResult(
        commitResult: RolloverCommitResult,
        currentActiveMonth: YearMonth,
        targetMonth: YearMonth,
        mode: RolloverMode,
        plan: RolloverPlan,
    ): RolloverExecutionResult =
        when (commitResult) {
            RolloverCommitResult.Committed -> {
                RolloverExecutionResult.Completed(
                    RolloverOutcome(
                        closingMonth = currentActiveMonth,
                        targetMonth = targetMonth,
                        carriedOverCount = plan.carriedCount,
                        markedDoneCount = plan.doneCount,
                        crossedOutCount = plan.crossedOutCount,
                        mode = mode,
                    ),
                )
            }

            is RolloverCommitResult.AlreadyUpToDate -> {
                RolloverExecutionResult.AlreadyUpToDate(activeYearMonth = commitResult.activeYearMonth)
            }

            RolloverCommitResult.TasksChanged -> {
                val refreshedActiveMonth = taskRepository.observeJournalMeta().first().activeYearMonth
                val refreshedTasks = taskRepository.getOpenTasksBeforeMonth(beforeMonth = targetMonth)
                val refreshedQueue = buildRolloverQueueUseCase(targetMonth = targetMonth, tasks = refreshedTasks)
                if (mode == RolloverMode.LATE_SYNCED_RECOVERY && refreshedQueue.isEmpty()) {
                    RolloverExecutionResult.AlreadyUpToDate(activeYearMonth = refreshedActiveMonth)
                } else {
                    RolloverExecutionResult.QueueOutdated(
                        refreshedQueue = refreshedQueue,
                        closingMonth = refreshedActiveMonth,
                    )
                }
            }

            RolloverCommitResult.Offline -> {
                RolloverExecutionResult.Offline
            }
        }

    private fun isAlreadyUpToDate(
        mode: RolloverMode,
        targetMonth: YearMonth,
        currentActiveMonth: YearMonth,
    ): Boolean =
        when (mode) {
            RolloverMode.MONTHLY_ADVANCE -> !targetMonth.isAfter(currentActiveMonth)
            RolloverMode.LATE_SYNCED_RECOVERY -> targetMonth.isBefore(currentActiveMonth)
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
                // Deliberately drop past target dates during monthly reflection so slipped dates do not shame the user.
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
            id = idGenerator(parent.id, targetMonth),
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
