package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.port.CrashDiagnosticsCollectionController
import net.neoturbine.seshat.domain.port.DiagnosticsConsentRepository

/**
 * Persists an explicit user opt-in/opt-out choice for error and crash diagnostics
 * and immediately applies it to the runtime telemetry controller.
 */
class UpdateCrashDiagnosticsConsentUseCase(
    private val consentRepository: DiagnosticsConsentRepository,
    private val collectionController: CrashDiagnosticsCollectionController,
) {
    suspend operator fun invoke(enabled: Boolean) {
        consentRepository.setCrashDiagnosticsOptIn(enabled)
        collectionController.onUserConsentChanged(enabled)
    }
}
