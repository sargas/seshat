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
