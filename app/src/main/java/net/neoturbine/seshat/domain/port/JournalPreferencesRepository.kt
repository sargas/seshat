package net.neoturbine.seshat.domain.port

import kotlinx.coroutines.flow.Flow
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference

/**
 * Outbound port for client-side appearance preferences (theme mode and Dynamic Color).
 *
 * Journal domain state such as the active rolling month lives atomically in [TaskRepository].
 */
interface JournalPreferencesRepository {
    fun observeDisplayPreferences(): Flow<DisplayPreferences>

    suspend fun setThemePreference(preference: ThemePreference)

    suspend fun setDynamicColor(enabled: Boolean)
}
