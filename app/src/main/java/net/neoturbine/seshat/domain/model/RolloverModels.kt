package net.neoturbine.seshat.domain.model

import java.time.LocalDate
import java.time.YearMonth

/**
 * Explicit user decision for a single open task during Monthly Reflection (Rollover Gate).
 */
sealed interface RolloverDecision {
    /** Carry forward into the new month's Monthly Spread with original title intact. */
    data object CarryOver : RolloverDecision

    /** Edit title and/or optional target date for the new month while keeping original history archived. */
    data class EditAndCarryOver(
        val newTitle: String,
        val targetDate: LocalDate? = null,
    ) : RolloverDecision

    /** Mark DONE in the closing month (does not move into the new month). */
    data object MarkDone : RolloverDecision

    /** Mark CROSSED_OUT in the closing month (dropped cleanly without moving forward). */
    data object CrossOut : RolloverDecision
}

/**
 * Summary of a completed atomic monthly rollover transaction.
 */
data class RolloverOutcome(
    val closingMonth: YearMonth,
    val targetMonth: YearMonth,
    val carriedOverCount: Int,
    val markedDoneCount: Int,
    val crossedOutCount: Int,
)

/**
 * Uncommitted triage selection stored quietly while Monthly Reflection is in progress.
 */
enum class RolloverDraftChoice {
    CARRY_OVER,
    EDIT_AND_CARRY,
    MARK_DONE,
    CROSS_OUT,
}

/**
 * Saved draft state for a single prior-month task during Monthly Reflection.
 *
 * When [choice] is [RolloverDraftChoice.EDIT_AND_CARRY], [editedTargetDate] is authoritative
 * even when null so an explicitly cleared target date stays cleared on resume.
 */
data class RolloverDraftEntry(
    val choice: RolloverDraftChoice,
    val editedTitle: String? = null,
    val editedTargetDate: LocalDate? = null,
)

/**
 * Per-user collection of uncommitted Monthly Reflection triage decisions keyed by task ID.
 *
 * Intentionally decoupled from a single target calendar month so decisions survive across
 * month boundaries for tasks that remain open.
 */
data class RolloverDraft(
    val entries: Map<String, RolloverDraftEntry> = emptyMap(),
) {
    val isEmpty: Boolean
        get() = entries.isEmpty()

    companion object {
        val EMPTY: RolloverDraft = RolloverDraft()
    }
}

/**
 * Typed outcome for executing a Monthly Reflection rollover, distinguishing normal
 * multi-device sync conflicts from storage/network failures.
 */
sealed interface RolloverExecutionResult {
    data class Completed(
        val outcome: RolloverOutcome,
    ) : RolloverExecutionResult

    data class QueueOutdated(
        val refreshedQueue: List<Task>,
        val closingMonth: YearMonth,
    ) : RolloverExecutionResult

    data class AlreadyUpToDate(
        val activeYearMonth: YearMonth,
    ) : RolloverExecutionResult
}
