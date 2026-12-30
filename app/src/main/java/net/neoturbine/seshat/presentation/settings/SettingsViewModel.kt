package net.neoturbine.seshat.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.domain.model.JournalExportResult
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.domain.port.DiagnosticsConsentRepository
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.usecase.BuildJournalExportUseCase
import java.io.IOException

class SettingsViewModel(
    private val preferencesRepository: JournalPreferencesRepository,
    authSessionRepository: AuthSessionRepository,
    connectivityRepository: ConnectivityRepository,
    private val buildJournalExportUseCase: BuildJournalExportUseCase,
    private val diagnosticsConsentRepository: DiagnosticsConsentRepository,
    private val diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val exportActionState = MutableStateFlow(ExportActionState())
    private var pendingExportJson: String? = null

    private val _effects = Channel<SettingsEffect>(Channel.BUFFERED)
    val effects: Flow<SettingsEffect> = _effects.receiveAsFlow()

    val uiState: StateFlow<SettingsUiState> =
        combine(
            preferencesRepository.observeDisplayPreferences(),
            diagnosticsConsentRepository.observeConsentState(),
            authSessionRepository.observeSignedInAccount(),
            connectivityRepository.observeIsOffline(),
            exportActionState,
        ) { displayPreferences, consentState, account, isOffline, exportState ->
            SettingsUiState(
                displayPreferences = displayPreferences,
                crashDiagnosticsEnabled = consentState.isEnabled,
                userAccount = account,
                isOffline = isOffline,
                isExporting = exportState.isExporting,
                exportError = exportState.error,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue =
                SettingsUiState(
                    userAccount = authSessionRepository.currentAccount(),
                    isOffline = connectivityRepository.isCurrentlyOffline(),
                ),
        )

    fun onIntent(intent: SettingsIntent) {
        when (intent) {
            is SettingsIntent.SelectThemePreference -> {
                viewModelScope.launch {
                    preferencesRepository.setThemePreference(intent.preference)
                }
            }

            is SettingsIntent.SetDynamicColor -> {
                viewModelScope.launch {
                    preferencesRepository.setDynamicColor(intent.enabled)
                }
            }

            is SettingsIntent.SetCrashDiagnosticsEnabled -> {
                viewModelScope.launch {
                    diagnosticsConsentRepository.setCrashDiagnosticsOptIn(intent.enabled)
                }
            }

            SettingsIntent.RequestExportJournal -> {
                startJournalExport()
            }

            is SettingsIntent.CompleteExportSave -> {
                when (val result = intent.result) {
                    is ExportSaveResult.Write -> {
                        savePendingExport(result.writeContent)
                    }

                    ExportSaveResult.Cancelled -> {
                        pendingExportJson = null
                        exportActionState.value = ExportActionState()
                    }

                    ExportSaveResult.Failed -> {
                        pendingExportJson = null
                        exportActionState.value = ExportActionState(error = JournalExportError.WRITE_FAILED)
                    }
                }
            }

            SettingsIntent.DismissExportError -> {
                exportActionState.update { it.copy(error = null) }
            }
        }
    }

    private fun startJournalExport() {
        if (exportActionState.value.isExporting || pendingExportJson != null) return
        exportActionState.value = ExportActionState(isExporting = true)
        viewModelScope.launch {
            when (val result = buildJournalExportUseCase()) {
                is JournalExportResult.Success -> {
                    pendingExportJson = result.jsonContent
                    _effects.send(SettingsEffect.PromptExportSave(result.suggestedFileName))
                }

                JournalExportResult.Offline -> {
                    exportActionState.value = ExportActionState(error = JournalExportError.OFFLINE)
                }

                JournalExportResult.Failure -> {
                    exportActionState.value = ExportActionState(error = JournalExportError.GENERIC)
                }
            }
        }
    }

    private fun savePendingExport(writeContent: suspend (String) -> Unit) {
        val payload = pendingExportJson
        pendingExportJson = null
        if (payload == null) {
            exportActionState.value = ExportActionState()
            return
        }
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    writeContent(payload)
                }
                exportActionState.value = ExportActionState()
                _effects.send(SettingsEffect.ExportSucceeded)
            } catch (e: CancellationException) {
                exportActionState.value = ExportActionState()
                throw e
            } catch (e: IOException) {
                reportExportWriteError(e)
                exportActionState.value = ExportActionState(error = JournalExportError.WRITE_FAILED)
            } catch (e: SecurityException) {
                reportExportWriteError(e)
                exportActionState.value = ExportActionState(error = JournalExportError.WRITE_FAILED)
            }
        }
    }

    private fun reportExportWriteError(error: Throwable) {
        diagnosticReporter.recordNonFatal(
            category = DIAGNOSTIC_CATEGORY_EXPORT,
            message = "Journal export write failed (${error::class.java.simpleName})",
            error = error,
            attributes = mapOf("error_type" to error::class.java.simpleName),
        )
    }

    private data class ExportActionState(
        val isExporting: Boolean = false,
        val error: JournalExportError? = null,
    )

    private companion object {
        const val DIAGNOSTIC_CATEGORY_EXPORT = "export"
    }
}
