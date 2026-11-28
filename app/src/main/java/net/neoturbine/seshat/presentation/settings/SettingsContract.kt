package net.neoturbine.seshat.presentation.settings

import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.JournalStats
import net.neoturbine.seshat.domain.model.ThemePreference
import java.time.YearMonth

data class SettingsUiState(
    val displayPreferences: DisplayPreferences = DisplayPreferences(),
    val stats: JournalStats = JournalStats(),
    val activeYearMonth: YearMonth? = null,
    val isLoading: Boolean = true
)

sealed interface SettingsIntent {
    data class SelectThemePreference(val preference: ThemePreference) : SettingsIntent
    data class SetDynamicColor(val enabled: Boolean) : SettingsIntent
}
