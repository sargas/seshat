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

    suspend fun markOnboardingCompleted()
}
