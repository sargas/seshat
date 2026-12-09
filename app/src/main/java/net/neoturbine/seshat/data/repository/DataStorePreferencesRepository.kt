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
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import java.io.IOException

private val Context.seshatDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "seshat_preferences",
    // Appearance preferences are non-destructive UI settings; reset cleanly to defaults if corrupted.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

internal fun Flow<Preferences>.catchIoAsEmpty(): Flow<Preferences> =
    catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

class DataStorePreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) : JournalPreferencesRepository,
    SilentSignInSuppressionStore {
    constructor(context: Context) : this(
        dataStore = context.applicationContext.seshatDataStore,
    )

    private val safePreferencesFlow: Flow<Preferences> = dataStore.data.catchIoAsEmpty()

    override fun observeDisplayPreferences(): Flow<DisplayPreferences> =
        safePreferencesFlow
            .map { preferences ->
                val theme =
                    preferences[THEME_PREFERENCE_KEY]
                        ?.let { raw -> runCatching { ThemePreference.valueOf(raw) }.getOrNull() }
                        ?: ThemePreference.SYSTEM
                val dynamicColor = preferences[DYNAMIC_COLOR_KEY] ?: false
                DisplayPreferences(
                    themePreference = theme,
                    dynamicColor = dynamicColor,
                )
            }.distinctUntilChanged()

    override suspend fun setThemePreference(preference: ThemePreference) {
        dataStore.edit { preferences ->
            preferences[THEME_PREFERENCE_KEY] = preference.name
        }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[DYNAMIC_COLOR_KEY] = enabled
        }
    }

    override suspend fun isSilentSignInSuppressed(): Boolean =
        safePreferencesFlow
            .map { preferences -> preferences[SILENT_SIGN_IN_SUPPRESSED_KEY] ?: false }
            .first()

    override suspend fun setSilentSignInSuppressed(suppressed: Boolean) {
        dataStore.edit { preferences ->
            if (suppressed) {
                preferences[SILENT_SIGN_IN_SUPPRESSED_KEY] = true
            } else {
                preferences.remove(SILENT_SIGN_IN_SUPPRESSED_KEY)
            }
        }
    }

    private companion object {
        val THEME_PREFERENCE_KEY = stringPreferencesKey("theme_preference")
        val DYNAMIC_COLOR_KEY = booleanPreferencesKey("dynamic_color")
        val SILENT_SIGN_IN_SUPPRESSED_KEY = booleanPreferencesKey("silent_sign_in_suppressed")
    }
}

interface SilentSignInSuppressionStore {
    suspend fun isSilentSignInSuppressed(): Boolean

    suspend fun setSilentSignInSuppressed(suppressed: Boolean)
}
