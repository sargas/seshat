package net.neoturbine.seshat.domain.model

/**
 * Signed-in Google user identity exposed to Presentation and Domain without leaking
 * Firebase SDK types across architecture boundaries.
 */
data class UserAccount(
    val uid: String,
    val displayName: String?,
    val email: String?,
)

/**
 * High-level authentication gate state observed at the application root.
 */
sealed interface AuthState {
    data object CheckingSession : AuthState

    data object SignedOut : AuthState

    data class SignedIn(
        val account: UserAccount,
    ) : AuthState
}
