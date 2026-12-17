package net.neoturbine.seshat.domain.model

import java.time.YearMonth

/**
 * Prioritized reflection attention state shared across the journal feed and external surfaces.
 *
 * [MONTHLY_PENDING] always takes precedence over [DAILY_PENDING], including when late-synced
 * open tasks from earlier months require triage.
 */
enum class ReflectionStatus {
    MONTHLY_PENDING,
    DAILY_PENDING,
    CLEAR,
}

/**
 * Detailed eligibility evaluation for a journal snapshot on a given calendar day.
 */
data class ReflectionEligibility(
    val status: ReflectionStatus,
    val pendingRolloverTarget: YearMonth?,
    val hasLateSyncedPriorOpenTasks: Boolean,
)
