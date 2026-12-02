package net.neoturbine.seshat.domain.model

/**
 * User-selected appearance mode for Seshat.
 */
enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK,
}

/**
 * Persisted display and theme preferences.
 */
data class DisplayPreferences(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val dynamicColor: Boolean = false,
)
