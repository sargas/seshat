package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository

class DataStorePreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) : JournalPreferencesRepository {
    constructor(context: Context) : this(
        dataStore = context.applicationContext.seshatPreferencesDataStore,
    )

    override fun observeDisplayPreferences(): Flow<DisplayPreferences> =
        dataStore.safeData
            .map { preferences ->
                DisplayPreferences(
                    themePreference =
                        preferences.getEnumOrDefault(
                            key = THEME_PREFERENCE_KEY,
                            default = ThemePreference.SYSTEM,
                        ),
                    dynamicColor = preferences[DYNAMIC_COLOR_KEY] ?: false,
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

    private companion object {
        val THEME_PREFERENCE_KEY = stringPreferencesKey("theme_preference")
        val DYNAMIC_COLOR_KEY = booleanPreferencesKey("dynamic_color")
    }
}
