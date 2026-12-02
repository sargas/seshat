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
