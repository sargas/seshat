package net.neoturbine.seshat.presentation.settings

import androidx.compose.runtime.Immutable

enum class AccountDeletionError {
    OFFLINE,
    WRONG_ACCOUNT,
    GENERIC,
}

@Immutable
data class AccountDeletionUiState(
    val isDeleting: Boolean = false,
    val error: AccountDeletionError? = null,
)
