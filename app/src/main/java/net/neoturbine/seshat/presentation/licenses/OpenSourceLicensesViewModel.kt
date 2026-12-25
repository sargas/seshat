package net.neoturbine.seshat.presentation.licenses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.port.OpenSourceLicensesRepository

class OpenSourceLicensesViewModel(
    private val licensesRepository: OpenSourceLicensesRepository,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(OpenSourceLicensesUiState())
    val uiState: StateFlow<OpenSourceLicensesUiState> = mutableUiState.asStateFlow()

    init {
        loadLibraries()
    }

    fun onIntent(intent: OpenSourceLicensesIntent) {
        when (intent) {
            is OpenSourceLicensesIntent.SelectLibrary -> {
                mutableUiState.update { state ->
                    state.copy(
                        selectedLibrary = state.libraries.firstOrNull { it.id == intent.libraryId },
                    )
                }
            }

            OpenSourceLicensesIntent.DismissLicenseDetail -> {
                mutableUiState.update { it.copy(selectedLibrary = null) }
            }

            OpenSourceLicensesIntent.RetryLoad -> {
                loadLibraries()
            }
        }
    }

    private fun loadLibraries() {
        mutableUiState.update { it.copy(isLoading = true, hasLoadError = false, selectedLibrary = null) }
        viewModelScope.launch {
            try {
                val libraries = licensesRepository.loadLibraries()
                mutableUiState.update {
                    it.copy(
                        isLoading = false,
                        libraries = libraries,
                        hasLoadError = false,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableUiState.update {
                    it.copy(
                        isLoading = false,
                        hasLoadError = true,
                    )
                }
            }
        }
    }
}
