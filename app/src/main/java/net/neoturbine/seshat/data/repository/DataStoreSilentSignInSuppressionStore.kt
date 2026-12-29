package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Device-local silent sign-in suppression store backed by `seshat_auth_state`, which is
 * excluded from Android Auto Backup and device-to-device transfers by `data_extraction_rules.xml`.
 */
class DataStoreSilentSignInSuppressionStore(
    private val dataStore: DataStore<Preferences>,
) {
    constructor(context: Context) : this(
        dataStore = context.applicationContext.seshatAuthStateDataStore,
    )

    suspend fun isSilentSignInSuppressed(): Boolean =
        dataStore.safeData
            .map { preferences -> preferences[SILENT_SIGN_IN_SUPPRESSED_KEY] ?: false }
            .first()

    suspend fun setSilentSignInSuppressed(suppressed: Boolean) {
        dataStore.edit { preferences ->
            if (suppressed) {
                preferences[SILENT_SIGN_IN_SUPPRESSED_KEY] = true
            } else {
                preferences.remove(SILENT_SIGN_IN_SUPPRESSED_KEY)
            }
        }
    }

    private companion object {
        val SILENT_SIGN_IN_SUPPRESSED_KEY = booleanPreferencesKey("silent_sign_in_suppressed")
    }
}
