package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import java.time.YearMonth

private val Context.seshatDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "seshat_preferences"
)

class DataStorePreferencesRepository(
    private val dataStore: DataStore<Preferences>,
    private val clockProvider: ClockProvider
) : JournalPreferencesRepository {

    constructor(context: Context, clockProvider: ClockProvider) : this(
        dataStore = context.applicationContext.seshatDataStore,
        clockProvider = clockProvider
    )

    override fun observeActiveYearMonth(): Flow<YearMonth> =
        dataStore.data.map { preferences ->
            preferences[ACTIVE_YEAR_MONTH_KEY]
                ?.let { raw -> runCatching { YearMonth.parse(raw) }.getOrNull() }
                ?: clockProvider.currentYearMonth()
        }

    override suspend fun setActiveYearMonth(yearMonth: YearMonth) {
        dataStore.edit { preferences ->
            preferences[ACTIVE_YEAR_MONTH_KEY] = yearMonth.toString()
        }
    }

    override fun observeDisplayPreferences(): Flow<DisplayPreferences> =
        dataStore.data.map { preferences ->
            val theme = preferences[THEME_PREFERENCE_KEY]
                ?.let { raw -> runCatching { ThemePreference.valueOf(raw) }.getOrNull() }
                ?: ThemePreference.SYSTEM
            val dynamicColor = preferences[DYNAMIC_COLOR_KEY] ?: false
            DisplayPreferences(
                themePreference = theme,
                dynamicColor = dynamicColor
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
        val ACTIVE_YEAR_MONTH_KEY = stringPreferencesKey("active_year_month")
        val THEME_PREFERENCE_KEY = stringPreferencesKey("theme_preference")
        val DYNAMIC_COLOR_KEY = booleanPreferencesKey("dynamic_color")
    }
}
