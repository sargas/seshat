package net.neoturbine.seshat.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Core journal task entry belonging to a single [activeMonth].
 *
 * A [carryoverCount] of 0 places the task in a Daily Log under [loggedDate];
 * a [carryoverCount] >= 1 places the task in the month's carried-over Monthly Spread.
 */
data class Task(
    val id: String,
    val title: String,
    val status: TaskStatus,
    val loggedDate: LocalDate,
    val activeMonth: YearMonth,
    val targetDate: LocalDate? = null,
    val carryoverCount: Int = 0,
    val originTaskId: String? = null,
    val resolvedAt: Instant? = null,
    val createdAt: Instant,
    val sortOrder: Int = 0,
) {
    init {
        require(isValidId(id)) {
            "Task IDs must contain 1-128 letters, digits, underscores, or hyphens"
        }
        require(title.isNotBlank()) { "Task title must not be blank" }
        require(title.length <= MAX_TITLE_LENGTH) { "Task title must not exceed $MAX_TITLE_LENGTH characters" }
        require(carryoverCount in 0..MAX_CARRYOVER_COUNT) {
            "Task carryoverCount must be between 0 and $MAX_CARRYOVER_COUNT"
        }
        if (carryoverCount == 0) {
            require(originTaskId == null) { "Tasks with carryoverCount == 0 must not set originTaskId" }
        } else {
            val originId = requireNotNull(originTaskId) { "Carried-over tasks must include an originTaskId" }
            require(isValidId(originId)) {
                "Task originTaskId must contain 1-128 letters, digits, underscores, or hyphens"
            }
            require(originId != id) { "Task originTaskId must differ from task id" }
        }
        require(sortOrder in 0..MAX_SORT_ORDER) { "Task sortOrder must be between 0 and $MAX_SORT_ORDER" }
    }

    val isMonthlySpread: Boolean
        get() = carryoverCount >= 1

    val isOpen: Boolean
        get() = status == TaskStatus.OPEN

    val isResolved: Boolean
        get() = status == TaskStatus.DONE || status == TaskStatus.CROSSED_OUT

    fun isVisibleInActiveWindow(activeYearMonth: YearMonth): Boolean =
        !activeMonth.isBefore(activeYearMonth) && status != TaskStatus.MIGRATED

    fun isPriorOpenBefore(beforeMonth: YearMonth): Boolean = activeMonth.isBefore(beforeMonth) && isOpen

    // Deliberately drop past target dates during monthly reflection so slipped dates do not shame the user.
    fun carryoverTargetDate(today: LocalDate): LocalDate? = targetDate?.takeUnless { it.isBefore(today) }

    companion object {
        const val MAX_TITLE_LENGTH: Int = 500
        const val MAX_CARRYOVER_COUNT: Int = 1000
        const val MAX_SORT_ORDER: Int = 1_000_000

        private val DOCUMENT_ID_PATTERN = Regex("""^[a-zA-Z0-9_-]{1,128}$""")

        fun isValidId(id: String): Boolean = DOCUMENT_ID_PATTERN.matches(id)
    }
}
