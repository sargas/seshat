package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import java.io.IOException
import kotlin.properties.ReadOnlyProperty

internal fun resilientPreferencesDataStore(name: String): ReadOnlyProperty<Context, DataStore<Preferences>> =
    preferencesDataStore(
        name = name,
        // Reset cleanly to defaults if a local Preferences DataStore file is corrupted.
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    )

// Backed up via data_extraction_rules.xml (appearance preferences only).
internal val Context.seshatPreferencesDataStore: DataStore<Preferences> by resilientPreferencesDataStore(
    name = "seshat_preferences",
)

// Device-local auth state, excluded from Android Auto Backup and device-to-device transfers.
internal val Context.seshatAuthStateDataStore: DataStore<Preferences> by resilientPreferencesDataStore(
    name = "seshat_auth_state",
)

// Device-local uncommitted drafts, excluded from Android Auto Backup and device-to-device transfers.
internal val Context.seshatDraftsDataStore: DataStore<Preferences> by resilientPreferencesDataStore(
    name = "seshat_drafts",
)

// Device-local crash-diagnostics consent, excluded from Android Auto Backup and device-to-device transfers.
internal val Context.seshatDiagnosticsConsentDataStore: DataStore<Preferences> by resilientPreferencesDataStore(
    name = "seshat_diagnostics_consent",
)

internal fun Flow<Preferences>.catchIoAsEmpty(): Flow<Preferences> =
    catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

internal val DataStore<Preferences>.safeData: Flow<Preferences>
    get() = data.catchIoAsEmpty()

internal inline fun <reified E : Enum<E>> Preferences.getEnumOrDefault(
    key: Preferences.Key<String>,
    default: E,
): E {
    val raw = this[key] ?: return default
    return enumValues<E>().firstOrNull { it.name == raw } ?: default
}
