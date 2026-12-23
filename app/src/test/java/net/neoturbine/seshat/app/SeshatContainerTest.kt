package net.neoturbine.seshat.app

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SeshatContainerTest {
    private class SpyViewModel : ViewModel() {
        var cleared: Boolean = false
            private set

        override fun onCleared() {
            cleared = true
        }
    }

    private fun createSpyViewModel(owner: ViewModelStoreOwner): SpyViewModel {
        val factory =
            viewModelFactory {
                initializer { SpyViewModel() }
            }
        return ViewModelProvider(owner, factory)[SpyViewModel::class.java]
    }

    @Test
    fun `container reuses same user session and clears stores on switch and sign out`() {
        val container = SeshatContainer(ApplicationProvider.getApplicationContext<Context>())
        val aliceSession = container.activeSession("alice_uid_123")
        val aliceViewModel = createSpyViewModel(aliceSession.viewModelStoreOwner)

        assertSame(aliceSession, container.activeSession("alice_uid_123"))
        assertFalse(aliceViewModel.cleared)

        val bobSession = container.activeSession("bob_uid_456")
        val bobViewModel = createSpyViewModel(bobSession.viewModelStoreOwner)
        assertTrue(aliceViewModel.cleared)
        assertFalse(bobViewModel.cleared)
        assertNotSame(aliceSession.viewModelStoreOwner, bobSession.viewModelStoreOwner)

        container.clearActiveSession()
        assertTrue(bobViewModel.cleared)
        val reloggedAlice = container.activeSession("alice_uid_123")
        assertNotSame(aliceSession, reloggedAlice)
        assertEquals("alice_uid_123", reloggedAlice.userId)
    }

    @Test
    fun `session retains account deletion state across reuse and cancels scope on clear`() {
        val container = SeshatContainer(ApplicationProvider.getApplicationContext<Context>())
        val session = container.activeSession("alice_uid_123")
        val scope = session.scope

        assertTrue(scope.isSigningOut.compareAndSet(false, true))
        assertFalse(scope.isSigningOut.compareAndSet(false, true))
        scope.updateAccountDeletionState(AccountDeletionUiState(isDeleting = true))
        assertTrue(scope.sessionCoroutineScope.isActive)

        val reused = container.activeSession("alice_uid_123")
        assertTrue(reused.scope.accountDeletionState.value.isDeleting)
        assertFalse(reused.scope.isSigningOut.compareAndSet(false, true))

        container.markAccountDeleted()
        assertTrue(container.accountDeletedConfirmation.value)

        container.clearActiveSession()
        assertFalse(scope.sessionCoroutineScope.isActive)
        assertTrue(container.accountDeletedConfirmation.value)

        container.dismissAccountDeletedConfirmation()
        assertFalse(container.accountDeletedConfirmation.value)
    }

    @Test
    fun `container accepts overridden authController`() {
        val customController = object : GoogleCredentialAuthController() {}
        val container =
            SeshatContainer(
                context = ApplicationProvider.getApplicationContext<Context>(),
                overrides = SeshatContainerOverrides(authController = customController),
            )
        assertSame(customController, container.authController)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `clearFirestorePersistence blocks repository creation until termination finishes`() =
        runTest {
            val firstFirestore = mock(FirebaseFirestore::class.java)
            val secondFirestore = mock(FirebaseFirestore::class.java)
            val provided = ArrayDeque(listOf(firstFirestore, secondFirestore))
            var providerCalls = 0
            val terminateStarted = CompletableDeferred<FirebaseFirestore>()
            val allowTerminateFinish = CompletableDeferred<Unit>()

            val container =
                SeshatContainer(
                    context = ApplicationProvider.getApplicationContext<Context>(),
                    overrides =
                        SeshatContainerOverrides(
                            firestoreManager =
                                DefaultFirestoreInstanceManager(
                                    firestoreProvider = {
                                        providerCalls++
                                        provided.removeFirst()
                                    },
                                    terminateAndClear = { instance ->
                                        terminateStarted.complete(instance)
                                        allowTerminateFinish.await()
                                    },
                                ),
                        ),
                )

            // Seed cached Firestore instance
            assertSame(firstFirestore, container.getOrCreateFirestore())
            assertEquals(1, providerCalls)

            // Start cleanup and suspend while terminate/clearPersistence is in flight
            val cleanupJob = launch { container.clearFirestorePersistence() }
            runCurrent()
            assertSame(firstFirestore, terminateStarted.await())

            // Concurrent acquisition during cleanup must fail instead of re-caching a terminating instance
            try {
                container.getOrCreateFirestore()
                fail("Expected IllegalStateException while Firestore cleanup is in flight")
            } catch (_: IllegalStateException) {
                // Expected
            }
            assertEquals(1, providerCalls)

            // Finish cleanup -> subsequent sign-in acquires a fresh Firestore instance
            allowTerminateFinish.complete(Unit)
            advanceUntilIdle()
            cleanupJob.join()

            assertSame(secondFirestore, container.getOrCreateFirestore())
            assertEquals(2, providerCalls)
        }
}
