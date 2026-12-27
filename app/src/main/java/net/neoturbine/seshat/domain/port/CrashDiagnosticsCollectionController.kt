package net.neoturbine.seshat.domain.port

/**
 * Outbound port for controlling runtime crash and diagnostic telemetry collection.
 */
interface CrashDiagnosticsCollectionController {
    /**
     * Restores the persisted consent state on startup without discarding unsent
     * reports from a prior opted-in session.
     */
    fun applyPersistedConsent(enabled: Boolean)

    /**
     * Applies an explicit user opt-in/opt-out change, clearing any pre-consent
     * or unsent local reports before enabling or after disabling collection.
     */
    fun onUserConsentChanged(enabled: Boolean)

    companion object {
        val NoOp: CrashDiagnosticsCollectionController =
            object : CrashDiagnosticsCollectionController {
                override fun applyPersistedConsent(enabled: Boolean) = Unit

                override fun onUserConsentChanged(enabled: Boolean) = Unit
            }
    }
}
