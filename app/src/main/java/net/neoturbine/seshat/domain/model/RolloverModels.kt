package net.neoturbine.seshat.domain.model

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

/**
 * Distinguishes a calendar-month rollover that advances `activeYearMonth` from a catch-up
 * review of late-synced prior-month open tasks after `activeYearMonth` is already current.
 */
enum class RolloverMode {
    MONTHLY_ADVANCE,
    LATE_SYNCED_RECOVERY,
}

/**
 * Generates a fixed-length (36-char RFC 4122 UUID) deterministic document ID for a task carried
 * from [parentId] into [targetMonth]. Hashing guarantees at most one carried copy per
 * `(parentId, targetMonth)` across concurrent/retried rollovers without growing ID length across
 * multi-month carryover chains.
 */
private const val UUID_BYTE_LENGTH = 16
private const val UUID_VERSION_BYTE_INDEX = 6
private const val UUID_VARIANT_BYTE_INDEX = 8
private const val UUID_VERSION_CLEAR_MASK = 0x0F
private const val UUID_VERSION_5_BITS = 0x50
private const val UUID_VARIANT_CLEAR_MASK = 0x3F
private const val UUID_VARIANT_RFC4122_BITS = 0x80

fun deterministicCarriedTaskId(
    parentId: String,
    targetMonth: YearMonth,
): String {
    val input = "seshat:rollover:v1:$parentId:$targetMonth".toByteArray(StandardCharsets.UTF_8)
    val digest = MessageDigest.getInstance("SHA-256").digest(input)
    // Set RFC 4122 version 5 (name-based) and variant 2 bits on the first 16 bytes.
    digest[UUID_VERSION_BYTE_INDEX] =
        ((digest[UUID_VERSION_BYTE_INDEX].toInt() and UUID_VERSION_CLEAR_MASK) or UUID_VERSION_5_BITS).toByte()
    digest[UUID_VARIANT_BYTE_INDEX] =
        ((digest[UUID_VARIANT_BYTE_INDEX].toInt() and UUID_VARIANT_CLEAR_MASK) or UUID_VARIANT_RFC4122_BITS).toByte()
    val buffer = ByteBuffer.wrap(digest, 0, UUID_BYTE_LENGTH)
    return UUID(buffer.long, buffer.long).toString()
}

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
 * Summary of a completed atomic monthly rollover or late-synced recovery transaction.
 */
data class RolloverOutcome(
    val closingMonth: YearMonth,
    val targetMonth: YearMonth,
    val carriedOverCount: Int,
    val markedDoneCount: Int,
    val crossedOutCount: Int,
    val mode: RolloverMode = RolloverMode.MONTHLY_ADVANCE,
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
 * Low-level repository result for committing a rollover transaction against Firestore.
 */
sealed interface RolloverCommitResult {
    data object Committed : RolloverCommitResult

    data class AlreadyUpToDate(
        val activeYearMonth: YearMonth,
    ) : RolloverCommitResult

    data object TasksChanged : RolloverCommitResult

    data object Offline : RolloverCommitResult
}

/**
 * Typed outcome for executing a Monthly Reflection rollover, distinguishing normal
 * multi-device sync conflicts and offline blocks from storage/network failures.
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

    data object Offline : RolloverExecutionResult
}

/**
 * Planned mutations and summary tallies computed before committing a rollover transaction.
 */
internal data class RolloverPlan(
    val updatedClosing: List<Task>,
    val insertedTarget: List<Task>,
    val carriedCount: Int,
    val doneCount: Int,
    val crossedOutCount: Int,
)
