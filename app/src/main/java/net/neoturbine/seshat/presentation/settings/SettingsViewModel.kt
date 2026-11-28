package net.neoturbine.seshat.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.model.JournalStats
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.TaskRepository

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val preferencesRepository: JournalPreferencesRepository,
    private val taskRepository: TaskRepository
) : ViewModel() {

    private val archivedMonthCountFlow = preferencesRepository.observeActiveYearMonth()
        .flatMapLatest { activeMonth ->
            taskRepository.observeArchivedMonthCount(activeMonth)
        }

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.observeDisplayPreferences(),
        preferencesRepository.observeActiveYearMonth(),
        taskRepository.observeTotalTaskCount(),
        archivedMonthCountFlow
    ) { displayPreferences, activeYearMonth, totalEntries, archivedMonths ->
        SettingsUiState(
            displayPreferences = displayPreferences,
            stats = JournalStats(
                totalEntries = totalEntries,
                archivedMonthsCount = archivedMonths
            ),
            activeYearMonth = activeYearMonth,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState()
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
        }
    }
}
