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

/**
 * Lightweight local journal counts surfaced in Settings for quiet backup reassurance.
 */
data class JournalStats(
    val totalEntries: Int = 0,
    val archivedMonthsCount: Int = 0,
)
