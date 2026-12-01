package net.neoturbine.seshat.data.repository

import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository

/**
 * Firebase Authentication adapter implementing [AuthSessionRepository] via [FirebaseAuth.AuthStateListener].
 */
class FirebaseAuthSessionRepository(
    private val auth: FirebaseAuth = Firebase.auth,
) : AuthSessionRepository {
    override fun observeSignedInAccount(): Flow<UserAccount?> =
        callbackFlow {
            val listener =
                FirebaseAuth.AuthStateListener { firebaseAuth ->
                    trySend(firebaseAuth.currentUser?.toUserAccount())
                }
            trySend(auth.currentUser?.toUserAccount())
            auth.addAuthStateListener(listener)
            awaitClose { auth.removeAuthStateListener(listener) }
        }.distinctUntilChanged()

    override fun currentAccount(): UserAccount? = auth.currentUser?.toUserAccount()

    private fun FirebaseUser.toUserAccount(): UserAccount =
        UserAccount(
            uid = uid,
            displayName = displayName?.takeIf { it.isNotBlank() },
            email = email?.takeIf { it.isNotBlank() },
        )
}
