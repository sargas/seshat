package net.neoturbine.seshat.presentation.settings

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount

enum class JournalExportError {
    OFFLINE,
    WRITE_FAILED,
    GENERIC,
}

@Immutable
data class SettingsUiState(
    val displayPreferences: DisplayPreferences = DisplayPreferences(),
    val crashDiagnosticsEnabled: Boolean = false,
    val userAccount: UserAccount? = null,
    val isOffline: Boolean = false,
    val isExporting: Boolean = false,
    val exportError: JournalExportError? = null,
)

sealed interface ExportSaveResult {
    data class Write(
        val writeContent: suspend (String) -> Unit,
    ) : ExportSaveResult

    data object Cancelled : ExportSaveResult

    data object Failed : ExportSaveResult
}

sealed interface SettingsIntent {
    data class SelectThemePreference(
        val preference: ThemePreference,
    ) : SettingsIntent

    data class SetDynamicColor(
        val enabled: Boolean,
    ) : SettingsIntent

    data class SetCrashDiagnosticsEnabled(
        val enabled: Boolean,
    ) : SettingsIntent

    data object RequestExportJournal : SettingsIntent

    data class CompleteExportSave(
        val result: ExportSaveResult,
    ) : SettingsIntent

    data object DismissExportError : SettingsIntent
}

sealed interface SettingsEffect {
    data class PromptExportSave(
        val suggestedFileName: String,
    ) : SettingsEffect

    data object ExportSucceeded : SettingsEffect
}
