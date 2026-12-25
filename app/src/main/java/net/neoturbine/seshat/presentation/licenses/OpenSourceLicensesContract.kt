package net.neoturbine.seshat.presentation.licenses

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.OpenSourceLibrary

@Immutable
data class OpenSourceLicensesUiState(
    val isLoading: Boolean = true,
    val libraries: List<OpenSourceLibrary> = emptyList(),
    val selectedLibrary: OpenSourceLibrary? = null,
    val hasLoadError: Boolean = false,
)

sealed interface OpenSourceLicensesIntent {
    data class SelectLibrary(
        val libraryId: String,
    ) : OpenSourceLicensesIntent

    data object DismissLicenseDetail : OpenSourceLicensesIntent

    data object RetryLoad : OpenSourceLicensesIntent
}
