package net.neoturbine.seshat.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository

class SettingsViewModel(
    private val preferencesRepository: JournalPreferencesRepository,
    authSessionRepository: AuthSessionRepository,
    connectivityRepository: ConnectivityRepository,
) : ViewModel() {
    val uiState: StateFlow<SettingsUiState> =
        combine(
            preferencesRepository.observeDisplayPreferences(),
            authSessionRepository.observeSignedInAccount(),
            connectivityRepository.observeIsOffline(),
        ) { displayPreferences, account, isOffline ->
            SettingsUiState(
                displayPreferences = displayPreferences,
                userAccount = account,
                isOffline = isOffline,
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
        }
    }
}
