package net.neoturbine.seshat.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository

class SettingsViewModel(
    private val preferencesRepository: JournalPreferencesRepository,
    private val authSessionRepository: AuthSessionRepository? = null,
    private val connectivityRepository: ConnectivityRepository? = null,
) : ViewModel() {
    private val accountFlow: Flow<UserAccount?> =
        authSessionRepository?.observeSignedInAccount() ?: flowOf(null)

    private val offlineFlow: Flow<Boolean> =
        connectivityRepository?.observeIsOffline() ?: flowOf(false)

    val uiState: StateFlow<SettingsUiState> =
        combine(
            preferencesRepository.observeDisplayPreferences(),
            accountFlow,
            offlineFlow,
        ) { displayPreferences, account, isOffline ->
            SettingsUiState(
                displayPreferences = displayPreferences,
                userAccount = account,
                isOffline = isOffline,
                isLoading = false,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue =
                SettingsUiState(
                    userAccount = authSessionRepository?.currentAccount(),
                    isOffline = connectivityRepository?.isCurrentlyOffline() ?: false,
                ),
        )

    fun onIntent(intent: SettingsIntent) {
        when (intent) {
            is SettingsIntent.SelectThemePreference -> {
                viewModelScope.launch {
                    try {
                        preferencesRepository.setThemePreference(intent.preference)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // DataStore IO failures keep current preference active rather than crashing.
                    }
                }
            }

            is SettingsIntent.SetDynamicColor -> {
                viewModelScope.launch {
                    try {
                        preferencesRepository.setDynamicColor(intent.enabled)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // DataStore IO failures keep current preference active rather than crashing.
                    }
                }
            }
        }
    }
}
