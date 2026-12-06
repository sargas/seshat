package net.neoturbine.seshat.data.repository

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.UserAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito

class FirebaseAuthSessionRepositoryTest {
    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `observeSignedInAccount emits initial and changed accounts then removes auth listener`() =
        runTest {
            val auth = Mockito.mock(FirebaseAuth::class.java)
            val firstUser = firebaseUser("alice_uid_123", "Example User", "example@example.com")
            val secondUser = firebaseUser("bob_uid_456", "Another User", "another@example.com")
            Mockito.`when`(auth.currentUser).thenReturn(firstUser)
            val accounts = mutableListOf<UserAccount?>()
            val collection =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    FirebaseAuthSessionRepository(auth).observeSignedInAccount().take(3).toList(accounts)
                }
            runCurrent()

            val listenerCaptor = ArgumentCaptor.forClass(FirebaseAuth.AuthStateListener::class.java)
            Mockito.verify(auth).addAuthStateListener(listenerCaptor.capture())
            val listener = listenerCaptor.value

            listener.onAuthStateChanged(auth)
            runCurrent()
            Mockito.`when`(auth.currentUser).thenReturn(secondUser)
            listener.onAuthStateChanged(auth)
            runCurrent()
            Mockito.`when`(auth.currentUser).thenReturn(null)
            listener.onAuthStateChanged(auth)
            runCurrent()
            collection.join()

            assertEquals(
                listOf(
                    UserAccount("alice_uid_123", "Example User", "example@example.com"),
                    UserAccount("bob_uid_456", "Another User", "another@example.com"),
                    null,
                ),
                accounts,
            )
            Mockito.verify(auth).removeAuthStateListener(listener)
        }

    @Test
    fun `currentAccount maps identity and omits blank optional profile values`() {
        val auth = Mockito.mock(FirebaseAuth::class.java)
        val user = firebaseUser("alice_uid_123", "  ", "")
        Mockito.`when`(auth.currentUser).thenReturn(user)

        assertEquals(UserAccount("alice_uid_123", null, null), FirebaseAuthSessionRepository(auth).currentAccount())

        Mockito.`when`(auth.currentUser).thenReturn(null)
        assertNull(FirebaseAuthSessionRepository(auth).currentAccount())
    }

    private fun firebaseUser(
        uid: String,
        displayName: String?,
        email: String?,
    ): FirebaseUser =
        Mockito.mock(FirebaseUser::class.java).also { user ->
            Mockito.`when`(user.uid).thenReturn(uid)
            Mockito.`when`(user.displayName).thenReturn(displayName)
            Mockito.`when`(user.email).thenReturn(email)
        }
}
