package net.neoturbine.seshat.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Core bullet-journal task entry belonging to a single [activeMonth].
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
    val isMonthlySpread: Boolean
        get() = carryoverCount >= 1

    val isOpen: Boolean
        get() = status == TaskStatus.OPEN

    val isResolved: Boolean
        get() = status == TaskStatus.DONE || status == TaskStatus.CROSSED_OUT

    companion object {
        const val MAX_TITLE_LENGTH: Int = 500
    }
}
