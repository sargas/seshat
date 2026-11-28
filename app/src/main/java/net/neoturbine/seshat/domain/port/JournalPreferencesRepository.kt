package net.neoturbine.seshat.domain.port

import kotlinx.coroutines.flow.Flow
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import java.time.YearMonth

/**
 * Outbound port for journal-level user preferences such as the active rolling month
 * and appearance settings.
 */
interface JournalPreferencesRepository {
    fun observeActiveYearMonth(): Flow<YearMonth>
    suspend fun setActiveYearMonth(yearMonth: YearMonth)
    fun observeDisplayPreferences(): Flow<DisplayPreferences>
    suspend fun setThemePreference(preference: ThemePreference)
    suspend fun setDynamicColor(enabled: Boolean)
}
