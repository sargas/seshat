package net.neoturbine.seshat.presentation.settings

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount

@Immutable
data class SettingsUiState(
    val displayPreferences: DisplayPreferences = DisplayPreferences(),
    val userAccount: UserAccount? = null,
    val isOffline: Boolean = false,
    val isLoading: Boolean = true,
)

sealed interface SettingsIntent {
    data class SelectThemePreference(
        val preference: ThemePreference,
    ) : SettingsIntent

    data class SetDynamicColor(
        val enabled: Boolean,
    ) : SettingsIntent
}
