package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import net.neoturbine.seshat.domain.model.CrashDiagnosticsDecision
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import net.neoturbine.seshat.domain.port.DiagnosticsConsentRepository

private val Context.seshatDiagnosticsConsentDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "seshat_diagnostics_consent",
    // Failing closed to emptyPreferences() ensures corrupted files default to opted out.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * Local per-device [DiagnosticsConsentRepository] backed by a dedicated Preferences [DataStore]
 * that is intentionally excluded from `data_extraction_rules.xml` so consent never transfers
 * across Android Auto Backup or device-to-device migration.
 */
class DataStoreDiagnosticsConsentRepository(
    private val dataStore: DataStore<Preferences>,
) : DiagnosticsConsentRepository {
    constructor(context: Context) : this(
        dataStore = context.applicationContext.seshatDiagnosticsConsentDataStore,
    )

    private val safePreferencesFlow: Flow<Preferences> = dataStore.data.catchIoAsEmpty()

    override fun observeConsentState(): Flow<DiagnosticsConsentState> =
        safePreferencesFlow
            .map { preferences ->
                val decision =
                    preferences[CRASH_DIAGNOSTICS_DECISION_KEY]
                        ?.let { raw -> runCatching { CrashDiagnosticsDecision.valueOf(raw) }.getOrNull() }
                        ?: CrashDiagnosticsDecision.UNDECIDED
                val hasCompletedOnboarding = preferences[ONBOARDING_COMPLETED_KEY] ?: false
                DiagnosticsConsentState(
                    decision = decision,
                    hasCompletedOnboarding = hasCompletedOnboarding,
                )
            }.distinctUntilChanged()

    override suspend fun setCrashDiagnosticsOptIn(enabled: Boolean) {
        val decision =
            if (enabled) {
                CrashDiagnosticsDecision.OPTED_IN
            } else {
                CrashDiagnosticsDecision.OPTED_OUT
            }
        dataStore.edit { preferences ->
            preferences[CRASH_DIAGNOSTICS_DECISION_KEY] = decision.name
        }
    }

    override suspend fun markOnboardingCompleted() {
        dataStore.edit { preferences ->
            preferences[ONBOARDING_COMPLETED_KEY] = true
        }
    }

    private companion object {
        val CRASH_DIAGNOSTICS_DECISION_KEY = stringPreferencesKey("crash_diagnostics_decision")
        val ONBOARDING_COMPLETED_KEY = booleanPreferencesKey("onboarding_completed")
    }
}
