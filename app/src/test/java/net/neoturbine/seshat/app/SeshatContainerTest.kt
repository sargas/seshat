package net.neoturbine.seshat.app

import android.app.Activity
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.ReflectionStatusObserver
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.testutil.FakeQuickCaptureDraftRepository
import net.neoturbine.seshat.testutil.FakeRolloverDraftRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth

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
        val aliceViewModel = createSpyViewModel(aliceSession)

        assertSame(aliceSession, container.activeSession("alice_uid_123"))
        assertFalse(aliceViewModel.cleared)

        val bobSession = container.activeSession("bob_uid_456")
        val bobViewModel = createSpyViewModel(bobSession)
        assertTrue(aliceViewModel.cleared)
        assertFalse(bobViewModel.cleared)
        assertNotSame(aliceSession, bobSession)

        container.clearActiveSession()
        assertTrue(bobViewModel.cleared)
        val reloggedAlice = container.activeSession("alice_uid_123")
        assertNotSame(aliceSession, reloggedAlice)
        assertEquals("alice_uid_123", reloggedAlice.userId)
    }

    @Test
    fun `session retains account deletion state across reuse and clears coordinator state on clear`() {
        val alice = UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com")
        val authFlow = MutableStateFlow<UserAccount?>(alice)
        val deleteGate = CompletableDeferred<AccountDeletionOutcome>()
        val container =
            SeshatContainer(
                context = ApplicationProvider.getApplicationContext<Context>(),
                overrides =
                    SeshatContainerOverrides(
                        authSessionRepository =
                            object : AuthSessionRepository {
                                override fun observeSignedInAccount(): Flow<UserAccount?> = authFlow

                                override fun currentAccount(): UserAccount? = authFlow.value
                            },
                        connectivityRepository =
                            object : ConnectivityRepository {
                                override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                                override fun isCurrentlyOffline(): Boolean = false
                            },
                        taskRepositoryFactory = { FakeTaskRepository(YearMonth.of(2026, 11)) },
                        authController =
                            object : GoogleCredentialAuthController() {
                                override suspend fun deleteAccount(
                                    activity: Activity,
                                    taskRepository: TaskRepository,
                                    isOffline: () -> Boolean,
                                    onAccountDeleted: () -> Unit,
                                ): AccountDeletionOutcome = deleteGate.await()
                            },
                    ),
            )
        val session = container.activeSession("alice_uid_123")
        val coordinator = container.authSessionCoordinator

        coordinator.deleteAccount(activity = mock(Activity::class.java), userId = session.userId)
        assertTrue(coordinator.accountDeletionState.value.isDeleting)

        val reused = container.activeSession("alice_uid_123")
        assertSame(session, reused)
        assertTrue(coordinator.accountDeletionState.value.isDeleting)

        coordinator.markAccountDeleted()
        assertTrue(coordinator.accountDeletedConfirmation.value)

        container.clearActiveSession()
        assertFalse(coordinator.accountDeletionState.value.isDeleting)
        assertTrue(coordinator.accountDeletedConfirmation.value)

        coordinator.dismissAccountDeletedConfirmation()
        assertFalse(coordinator.accountDeletedConfirmation.value)
        deleteGate.complete(AccountDeletionOutcome.CANCELLED)
    }

    @Test
    fun `taskRepositoryForUser and cleanup work without creating an active session`() =
        runTest {
            val aliceRepo = FakeTaskRepository(YearMonth.of(2026, 11))
            val rolloverDrafts = FakeRolloverDraftRepository()
            val captureDrafts = FakeQuickCaptureDraftRepository()
            var firestoreCleared = false
            val authFlow = MutableStateFlow<UserAccount?>(null)
            val container =
                SeshatContainer(
                    context = ApplicationProvider.getApplicationContext<Context>(),
                    overrides =
                        SeshatContainerOverrides(
                            authSessionRepository =
                                object : AuthSessionRepository {
                                    override fun observeSignedInAccount(): Flow<UserAccount?> = authFlow

                                    override fun currentAccount(): UserAccount? = authFlow.value
                                },
                            taskRepositoryFactory = { aliceRepo },
                            rolloverDraftRepositoryFactory = { rolloverDrafts },
                            quickCaptureDraftRepositoryFactory = { captureDrafts },
                            firestoreManager =
                                object : FirestoreInstanceManager {
                                    override fun getOrCreate(): FirebaseFirestore =
                                        error("Unexpected Firestore creation")

                                    override suspend fun clearPersistence() {
                                        firestoreCleared = true
                                    }
                                },
                        ),
                )

            assertSame(aliceRepo, container.taskRepositoryForUser("alice_uid_123"))
            assertNull(container.activeSessionUserId)

            val cleanup = container.createAuthSessionCleanup()
            cleanup.onAccountChanged("alice_uid_123")
            cleanup.onAccountChanged(null)

            assertTrue(firestoreCleared)
            assertNull(container.activeSessionUserId)
        }

    @Test
    fun `reflectionStatusObserverForUser fans out only when additional observers are configured`() {
        val observed = mutableListOf<ReflectionStatus>()
        val extraObserver = ReflectionStatusObserver { status -> observed += status }
        val baseContainer =
            SeshatContainer(
                context = ApplicationProvider.getApplicationContext<Context>(),
                overrides =
                    SeshatContainerOverrides(
                        authSessionRepository =
                            object : AuthSessionRepository {
                                override fun observeSignedInAccount(): Flow<UserAccount?> = flowOf(null)

                                override fun currentAccount(): UserAccount? = null
                            },
                    ),
            )
        val fanOutContainer =
            SeshatContainer(
                context = ApplicationProvider.getApplicationContext<Context>(),
                overrides =
                    SeshatContainerOverrides(
                        authSessionRepository =
                            object : AuthSessionRepository {
                                override fun observeSignedInAccount(): Flow<UserAccount?> = flowOf(null)

                                override fun currentAccount(): UserAccount? = null
                            },
                        additionalReflectionStatusObservers = listOf(extraObserver),
                    ),
            )

        val directObserver = baseContainer.reflectionStatusObserverForUser("alice_uid_123")
        val fanOutObserver = fanOutContainer.reflectionStatusObserverForUser("alice_uid_123")
        assertNotSame(directObserver, fanOutObserver)

        fanOutObserver.onReflectionStatusChanged(ReflectionStatus.CLEAR)
        assertEquals(listOf(ReflectionStatus.CLEAR), observed)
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
