package net.neoturbine.seshat.app

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.presentation.settings.AccountDeletionError
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import net.neoturbine.seshat.testutil.FakeTaskRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class AuthSessionCoordinatorTest {
    private val alice = UserAccount(uid = "alice_uid_123", displayName = "Example Alice", email = "alice@example.com")
    private val appContext = mock(Context::class.java)
    private val activity = mock(Activity::class.java)

    private class RootCollectorHarness(
        val states: MutableList<AuthRootState>,
        val job: Job,
        val isAttempted: () -> Boolean,
    )

    private fun TestScope.startRootCollector(
        coordinator: AuthSessionCoordinator,
        initialAttempted: Boolean = false,
    ): RootCollectorHarness {
        val states = mutableListOf<AuthRootState>()
        var attempted = initialAttempted
        val job =
            launch {
                coordinator.collectAuthRootState(
                    activity = activity,
                    hasAttemptedAutoSignIn = { attempted },
                    onAutoSignInAttempted = { attempted = true },
                    onStateChanged = { states += it },
                )
            }
        return RootCollectorHarness(states, job) { attempted }
    }

    @Test
    fun `collectAuthRootState observes once and stays Checking on auto sign-in until account emits`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(null)
            var observeCount = 0
            val gate = CompletableDeferred<Unit>()
            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    onObserve = { observeCount++ },
                    authController =
                        fakeAuthController(
                            onAttemptAutoSignIn = {
                                gate.await()
                                authFlow.value = alice
                                true
                            },
                        ),
                )

            assertEquals(AuthRootState.Checking, coordinator.initialAuthRootState(hasAttemptedAutoSignIn = false))
            val harness = startRootCollector(coordinator)
            runCurrent()
            assertEquals(1, observeCount)
            assertEquals(listOf(AuthRootState.Checking), harness.states)

            gate.complete(Unit)
            advanceUntilIdle()

            assertTrue(harness.isAttempted())
            assertEquals(1, observeCount)
            assertFalse(harness.states.contains(AuthRootState.Unauthenticated))
            assertEquals(AuthRootState.SignedIn(alice), harness.states.last())
            harness.job.cancel()
        }

    @Test
    fun `collectAuthRootState transitions Checking to Unauthenticated when auto sign-in returns false`() =
        runTest {
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(null),
                    authController = fakeAuthController(onAttemptAutoSignIn = { false }),
                )
            val harness = startRootCollector(coordinator)
            advanceUntilIdle()

            assertTrue(harness.isAttempted())
            assertEquals(listOf(AuthRootState.Checking, AuthRootState.Unauthenticated), harness.states)
            harness.job.cancel()
        }

    @Test
    fun `collectAuthRootState does not mark auto sign-in attempted when cancelled mid-flight`() =
        runTest {
            val started = CompletableDeferred<Unit>()
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(null),
                    authController =
                        fakeAuthController(
                            onAttemptAutoSignIn = {
                                started.complete(Unit)
                                CompletableDeferred<Boolean>().await()
                            },
                        ),
                )
            val harness = startRootCollector(coordinator)
            runCurrent()
            started.await()

            harness.job.cancel()
            advanceUntilIdle()
            assertFalse(harness.isAttempted())
        }

    @Test
    fun `collectAuthRootState transitions SignedIn to Checking on sign-out without flashing Unauthenticated`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val cleanupGate = CompletableDeferred<Unit>()
            val coordinator = createCoordinator(authFlow, onClearFirestorePersistence = { cleanupGate.await() })

            assertEquals(AuthRootState.SignedIn(alice), coordinator.initialAuthRootState(hasAttemptedAutoSignIn = true))
            val harness = startRootCollector(coordinator, initialAttempted = true)
            runCurrent()
            assertEquals(listOf(AuthRootState.SignedIn(alice)), harness.states)

            authFlow.value = null
            runCurrent()
            assertEquals(listOf(AuthRootState.SignedIn(alice), AuthRootState.Checking), harness.states)

            cleanupGate.complete(Unit)
            advanceUntilIdle()
            assertEquals(
                listOf(AuthRootState.SignedIn(alice), AuthRootState.Checking, AuthRootState.Unauthenticated),
                harness.states,
            )
            harness.job.cancel()
        }

    @Test
    fun `collectAuthRootState stays Checking when account re-signs-in during in-flight sign-out cleanup`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val cleanupGate = CompletableDeferred<Unit>()
            val coordinator = createCoordinator(authFlow, onClearFirestorePersistence = { cleanupGate.await() })
            val harness = startRootCollector(coordinator, initialAttempted = true)
            runCurrent()

            authFlow.value = null
            runCurrent()
            assertEquals(AuthRootState.Checking, harness.states.last())

            authFlow.value = alice
            runCurrent()
            assertEquals(AuthRootState.Checking, harness.states.last())

            cleanupGate.complete(Unit)
            advanceUntilIdle()

            assertFalse(harness.states.contains(AuthRootState.Unauthenticated))
            assertEquals(AuthRootState.SignedIn(alice), harness.states.last())
            harness.job.cancel()
        }

    @Test
    fun `signOut ignores concurrent re-entrant calls and resets guard when still signed in`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            var calls = 0
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(alice),
                    authController =
                        fakeAuthController(
                            onSignOut = {
                                calls++
                                gate.await()
                            },
                        ),
                    dispatcher = StandardTestDispatcher(testScheduler),
                )

            coordinator.signOut()
            coordinator.signOut()
            runCurrent()
            assertEquals(1, calls)

            gate.complete(Unit)
            advanceUntilIdle()

            coordinator.signOut()
            advanceUntilIdle()
            assertEquals(2, calls)
        }

    @Test
    fun `deleteAccount maps all outcomes marks confirmation and atomically resets guard for retry`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val firstGate = CompletableDeferred<AccountDeletionOutcome>()
            val remaining =
                ArrayDeque(
                    listOf(
                        AccountDeletionOutcome.WRONG_ACCOUNT,
                        AccountDeletionOutcome.FAILED,
                        AccountDeletionOutcome.CANCELLED,
                        AccountDeletionOutcome.SUCCESS,
                    ),
                )
            var calls = 0
            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    authController =
                        fakeAuthController(
                            onDeleteAccount = { onAccountDeleted ->
                                if (++calls == 1) {
                                    firstGate.await()
                                } else {
                                    remaining.removeFirst().also { outcome ->
                                        if (outcome == AccountDeletionOutcome.SUCCESS) {
                                            onAccountDeleted()
                                            authFlow.value = null
                                        }
                                    }
                                }
                            },
                        ),
                    dispatcher = StandardTestDispatcher(testScheduler),
                )

            // Re-entrant call ignored while first deletion is in flight
            coordinator.deleteAccount(activity, alice.uid)
            coordinator.deleteAccount(activity, alice.uid)
            runCurrent()
            assertEquals(1, calls)
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            firstGate.complete(AccountDeletionOutcome.OFFLINE)
            advanceUntilIdle()
            assertEquals(
                AccountDeletionUiState(error = AccountDeletionError.OFFLINE),
                coordinator.accountDeletionState.value,
            )

            coordinator.dismissAccountDeletionError()
            assertEquals(AccountDeletionUiState(), coordinator.accountDeletionState.value)

            val expectedStates =
                listOf(
                    AccountDeletionUiState(error = AccountDeletionError.WRONG_ACCOUNT),
                    AccountDeletionUiState(error = AccountDeletionError.GENERIC),
                    AccountDeletionUiState(),
                    AccountDeletionUiState(),
                )
            for (expected in expectedStates) {
                coordinator.deleteAccount(activity, alice.uid)
                advanceUntilIdle()
                assertEquals(expected, coordinator.accountDeletionState.value)
            }
            assertTrue(coordinator.accountDeletedConfirmation.value)
        }

    @Test
    fun `onSessionCleared resets deletion state and prevents stale completion from clobbering next session`() =
        runTest {
            val aliceWipeStarted = CompletableDeferred<Unit>()
            val allowAliceWipeFinish = CompletableDeferred<Unit>()
            val bobWipeStarted = CompletableDeferred<Unit>()
            val allowBobWipeFinish = CompletableDeferred<Unit>()
            var callIndex = 0
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(alice),
                    authController =
                        fakeAuthController(
                            onDeleteAccount = {
                                if (++callIndex == 1) {
                                    withContext(NonCancellable) {
                                        aliceWipeStarted.complete(Unit)
                                        allowAliceWipeFinish.await()
                                        AccountDeletionOutcome.FAILED
                                    }
                                } else {
                                    bobWipeStarted.complete(Unit)
                                    allowBobWipeFinish.await()
                                    AccountDeletionOutcome.SUCCESS
                                }
                            },
                        ),
                    dispatcher = StandardTestDispatcher(testScheduler),
                )

            coordinator.deleteAccount(activity, alice.uid)
            runCurrent()
            aliceWipeStarted.await()
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            coordinator.markAccountDeleted()
            coordinator.onSessionCleared()
            assertEquals(AccountDeletionUiState(), coordinator.accountDeletionState.value)
            assertTrue(coordinator.accountDeletedConfirmation.value)

            coordinator.deleteAccount(activity, "bob_uid_456")
            runCurrent()
            bobWipeStarted.await()
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            // Alice's stale NonCancellable wipe finishes -> must not clobber Bob's state or guard
            allowAliceWipeFinish.complete(Unit)
            runCurrent()
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            coordinator.deleteAccount(activity, "bob_uid_456")
            runCurrent()
            assertEquals(2, callIndex)

            allowBobWipeFinish.complete(Unit)
            advanceUntilIdle()
            assertEquals(AccountDeletionUiState(), coordinator.accountDeletionState.value)
        }

    @Test
    fun `signInInteractively dismisses accountDeletedConfirmation before delegating`() =
        runTest {
            var confirmationDuringSignIn = true
            lateinit var coordinator: AuthSessionCoordinator
            coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(null),
                    authController =
                        fakeAuthController(
                            onSignInInteractively = {
                                confirmationDuringSignIn = coordinator.accountDeletedConfirmation.value
                                SignInOutcome.SUCCESS
                            },
                        ),
                )

            coordinator.markAccountDeleted()
            assertEquals(SignInOutcome.SUCCESS, coordinator.signInInteractively(activity))
            assertFalse(confirmationDuringSignIn)
            assertFalse(coordinator.accountDeletedConfirmation.value)
        }

    private fun createCoordinator(
        authFlow: MutableStateFlow<UserAccount?>,
        onObserve: () -> Unit = {},
        authController: GoogleCredentialAuthController = fakeAuthController(),
        onClearFirestorePersistence: suspend () -> Unit = {},
        dispatcher: CoroutineDispatcher = StandardTestDispatcher(),
    ): AuthSessionCoordinator {
        val authRepo =
            object : AuthSessionRepository {
                override fun observeSignedInAccount(): Flow<UserAccount?> = authFlow.onStart { onObserve() }

                override fun currentAccount(): UserAccount? = authFlow.value
            }
        val connectivityRepo =
            object : ConnectivityRepository {
                override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                override fun isCurrentlyOffline(): Boolean = false
            }
        return AuthSessionCoordinator(
            appContext = appContext,
            authSessionRepository = authRepo,
            authController = authController,
            connectivityRepository = connectivityRepo,
            taskRepositoryForUser = { FakeTaskRepository(YearMonth.of(2026, 11)) },
            createAuthSessionCleanup = { onCleanupStateChanged ->
                AuthSessionCleanup(
                    initialUserId = authRepo.currentAccount()?.uid,
                    clearRolloverDraft = {},
                    clearQuickCaptureDraft = {},
                    clearActiveSession = {},
                    clearFirestorePersistence = onClearFirestorePersistence,
                    onCleanupStateChanged = onCleanupStateChanged,
                )
            },
            dispatcher = dispatcher,
        )
    }

    private fun fakeAuthController(
        onAttemptAutoSignIn: suspend () -> Boolean = { false },
        onSignInInteractively: suspend () -> SignInOutcome = { SignInOutcome.CANCELLED },
        onSignOut: suspend () -> Unit = {},
        onDeleteAccount: suspend (onAccountDeleted: () -> Unit) -> AccountDeletionOutcome = {
            AccountDeletionOutcome.SUCCESS
        },
    ): GoogleCredentialAuthController =
        object : GoogleCredentialAuthController() {
            override suspend fun attemptAutoSignIn(context: Context): Boolean = onAttemptAutoSignIn()

            override suspend fun signInInteractively(activity: Activity): SignInOutcome = onSignInInteractively()

            override suspend fun signOut(context: Context) = onSignOut()

            override suspend fun deleteAccount(
                activity: Activity,
                taskRepository: TaskRepository,
                isOffline: () -> Boolean,
                onAccountDeleted: () -> Unit,
            ): AccountDeletionOutcome = onDeleteAccount(onAccountDeleted)
        }
}
