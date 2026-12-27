package net.neoturbine.seshat.domain.model

/**
 * Recorded per-device opt-in decision for optional error and crash diagnostics.
 */
enum class CrashDiagnosticsDecision {
    UNDECIDED,
    OPTED_IN,
    OPTED_OUT,
}

/**
 * Per-device diagnostic consent and pre-login onboarding completion state.
 *
 * Stored separately from backed-up appearance preferences so consent stays strictly
 * per-device across backups and device transfers, and [CrashDiagnosticsDecision.UNDECIDED]
 * always evaluates to opted out ([isEnabled] == false).
 */
data class DiagnosticsConsentState(
    val decision: CrashDiagnosticsDecision = CrashDiagnosticsDecision.UNDECIDED,
    val hasCompletedOnboarding: Boolean = false,
) {
    val isEnabled: Boolean
        get() = decision == CrashDiagnosticsDecision.OPTED_IN
}
