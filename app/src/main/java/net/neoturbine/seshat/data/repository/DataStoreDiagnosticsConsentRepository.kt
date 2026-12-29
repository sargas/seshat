package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.data.remote.CrashDiagnosticsCollectionHook
import net.neoturbine.seshat.domain.model.CrashDiagnosticsDecision
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import net.neoturbine.seshat.domain.port.DiagnosticsConsentRepository

/**
 * Local per-device [DiagnosticsConsentRepository] backed by a dedicated Preferences [DataStore]
 * that is intentionally excluded from `data_extraction_rules.xml` so consent never transfers
 * across Android Auto Backup or device-to-device migration.
 */
class DataStoreDiagnosticsConsentRepository internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val collectionHook: CrashDiagnosticsCollectionHook = CrashDiagnosticsCollectionHook.NoOp,
) : DiagnosticsConsentRepository {
    private val consentMutex = Mutex()
    private var hasUserConsentUpdate = false

    internal constructor(
        context: Context,
        collectionHook: CrashDiagnosticsCollectionHook = CrashDiagnosticsCollectionHook.NoOp,
    ) : this(
        dataStore = context.applicationContext.seshatDiagnosticsConsentDataStore,
        collectionHook = collectionHook,
    )

    override fun observeConsentState(): Flow<DiagnosticsConsentState> =
        dataStore.safeData
            .map { preferences ->
                val decision =
                    preferences.getEnumOrDefault(
                        key = CRASH_DIAGNOSTICS_DECISION_KEY,
                        default = CrashDiagnosticsDecision.UNDECIDED,
                    )
                val hasCompletedOnboarding = preferences[ONBOARDING_COMPLETED_KEY] ?: false
                DiagnosticsConsentState(
                    decision = decision,
                    hasCompletedOnboarding = hasCompletedOnboarding,
                )
            }.distinctUntilChanged()

    override suspend fun setCrashDiagnosticsOptIn(enabled: Boolean) {
        val decision = decisionFor(enabled)
        consentMutex.withLock {
            withContext(NonCancellable) {
                dataStore.edit { preferences ->
                    preferences[CRASH_DIAGNOSTICS_DECISION_KEY] = decision.name
                }
                hasUserConsentUpdate = true
                collectionHook.onUserConsentChanged(enabled)
            }
        }
    }

    override suspend fun completeOnboarding(crashDiagnosticsOptIn: Boolean) {
        val decision = decisionFor(crashDiagnosticsOptIn)
        consentMutex.withLock {
            withContext(NonCancellable) {
                dataStore.edit { preferences ->
                    preferences[CRASH_DIAGNOSTICS_DECISION_KEY] = decision.name
                    preferences[ONBOARDING_COMPLETED_KEY] = true
                }
                hasUserConsentUpdate = true
                collectionHook.onUserConsentChanged(crashDiagnosticsOptIn)
            }
        }
    }

    override suspend fun markOnboardingCompleted() {
        dataStore.edit { preferences ->
            preferences[ONBOARDING_COMPLETED_KEY] = true
        }
    }

    override suspend fun syncPersistedConsent() {
        consentMutex.withLock {
            if (hasUserConsentUpdate) return
            val enabled = observeConsentState().first().isEnabled
            collectionHook.applyPersistedConsent(enabled)
        }
    }

    private fun decisionFor(enabled: Boolean): CrashDiagnosticsDecision =
        if (enabled) {
            CrashDiagnosticsDecision.OPTED_IN
        } else {
            CrashDiagnosticsDecision.OPTED_OUT
        }

    private companion object {
        val CRASH_DIAGNOSTICS_DECISION_KEY = stringPreferencesKey("crash_diagnostics_decision")
        val ONBOARDING_COMPLETED_KEY = booleanPreferencesKey("onboarding_completed")
    }
}
