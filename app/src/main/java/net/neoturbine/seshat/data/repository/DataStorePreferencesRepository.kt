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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import java.io.IOException
import java.time.YearMonth

private val Context.seshatDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "seshat_preferences",
    // Appearance preferences are non-destructive UI settings; reset cleanly to defaults if corrupted.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class DataStorePreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) : JournalPreferencesRepository {
    constructor(context: Context) : this(
        dataStore = context.applicationContext.seshatDataStore,
    )

    private val safePreferencesFlow: Flow<Preferences> =
        dataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }

    /**
     * One-time read helper used by Room's `journal_meta` table to seamlessly migrate the
     * active rolling month from v1 DataStore installs without losing rollover state.
     */
    suspend fun readLegacyActiveYearMonth(): YearMonth? =
        safePreferencesFlow
            .first()[LEGACY_ACTIVE_YEAR_MONTH_KEY]
            ?.let { raw -> runCatching { YearMonth.parse(raw) }.getOrNull() }

    override fun observeDisplayPreferences(): Flow<DisplayPreferences> =
        safePreferencesFlow.map { preferences ->
            val theme =
                preferences[THEME_PREFERENCE_KEY]
                    ?.let { raw -> runCatching { ThemePreference.valueOf(raw) }.getOrNull() }
                    ?: ThemePreference.SYSTEM
            val dynamicColor = preferences[DYNAMIC_COLOR_KEY] ?: false
            DisplayPreferences(
                themePreference = theme,
                dynamicColor = dynamicColor,
            )
        }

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

    private companion object {
        val LEGACY_ACTIVE_YEAR_MONTH_KEY = stringPreferencesKey("active_year_month")
        val THEME_PREFERENCE_KEY = stringPreferencesKey("theme_preference")
        val DYNAMIC_COLOR_KEY = booleanPreferencesKey("dynamic_color")
    }
}
