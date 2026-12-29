package net.neoturbine.seshat.domain.port

import kotlinx.coroutines.flow.Flow
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState

/**
 * Outbound port for non-backed-up, per-device error/crash diagnostics consent
 * and pre-login onboarding completion state.
 */
interface DiagnosticsConsentRepository {
    fun observeConsentState(): Flow<DiagnosticsConsentState>

    suspend fun setCrashDiagnosticsOptIn(enabled: Boolean)

    /**
     * Atomically records the user's diagnostics choice and marks onboarding complete,
     * applying the consent change to telemetry collection only after persistence succeeds.
     */
    suspend fun completeOnboarding(crashDiagnosticsOptIn: Boolean)

    suspend fun markOnboardingCompleted()

    /**
     * Reads the persisted consent decision and forwards it to runtime telemetry
     * collection without treating startup restoration as a new user consent change.
     */
    suspend fun syncPersistedConsent()
}
