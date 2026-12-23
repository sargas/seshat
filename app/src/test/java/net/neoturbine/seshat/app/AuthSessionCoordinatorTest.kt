package net.neoturbine.seshat.app

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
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

    @Test
    fun `collectAuthRootState observes once and stays Checking on auto sign-in until account emits`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(null)
            var observeCount = 0
            val autoSignInGate = CompletableDeferred<Unit>()
            val states = mutableListOf<AuthRootState>()
            var attempted = false

            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    onObserve = { observeCount++ },
                    authController =
                        fakeAuthController(
                            onAttemptAutoSignIn = {
                                autoSignInGate.await()
                                authFlow.value = alice
                                true
                            },
                        ),
                )

            assertEquals(AuthRootState.Checking, coordinator.initialAuthRootState(hasAttemptedAutoSignIn = false))

            val collectorJob =
                launch {
                    coordinator.collectAuthRootState(
                        activity = activity,
                        hasAttemptedAutoSignIn = { attempted },
                        onAutoSignInAttempted = { attempted = true },
                        onStateChanged = { states += it },
                    )
                }
            runCurrent()
            assertEquals(1, observeCount)
            assertEquals(listOf(AuthRootState.Checking), states)

            autoSignInGate.complete(Unit)
            advanceUntilIdle()

            assertTrue(attempted)
            assertEquals(1, observeCount)
            assertFalse(states.contains(AuthRootState.Unauthenticated))
            assertEquals(AuthRootState.SignedIn(alice), states.last())
            collectorJob.cancel()
        }

    @Test
    fun `collectAuthRootState transitions Checking to Unauthenticated when auto sign-in returns false`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(null)
            val states = mutableListOf<AuthRootState>()
            var attempted = false

            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    authController = fakeAuthController(onAttemptAutoSignIn = { false }),
                )

            val collectorJob =
                launch {
                    coordinator.collectAuthRootState(
                        activity = activity,
                        hasAttemptedAutoSignIn = { attempted },
                        onAutoSignInAttempted = { attempted = true },
                        onStateChanged = { states += it },
                    )
                }
            advanceUntilIdle()

            assertTrue(attempted)
            assertEquals(listOf(AuthRootState.Checking, AuthRootState.Unauthenticated), states)
            collectorJob.cancel()
        }

    @Test
    fun `collectAuthRootState does not mark auto sign-in attempted when cancelled mid-flight`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(null)
            val autoSignInStarted = CompletableDeferred<Unit>()
            val neverFinish = CompletableDeferred<Boolean>()
            var attempted = false

            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    authController =
                        fakeAuthController(
                            onAttemptAutoSignIn = {
                                autoSignInStarted.complete(Unit)
                                neverFinish.await()
                            },
                        ),
                )

            val collectorJob =
                launch {
                    coordinator.collectAuthRootState(
                        activity = activity,
                        hasAttemptedAutoSignIn = { attempted },
                        onAutoSignInAttempted = { attempted = true },
                        onStateChanged = {},
                    )
                }
            runCurrent()
            autoSignInStarted.await()

            collectorJob.cancel()
            advanceUntilIdle()

            assertFalse(attempted)
        }

    @Test
    fun `collectAuthRootState transitions SignedIn to Checking on sign-out without flashing Unauthenticated`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val cleanupGate = CompletableDeferred<Unit>()
            val states = mutableListOf<AuthRootState>()
            var attempted = true

            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    onClearFirestorePersistence = { cleanupGate.await() },
                )

            assertEquals(AuthRootState.SignedIn(alice), coordinator.initialAuthRootState(hasAttemptedAutoSignIn = true))

            val collectorJob =
                launch {
                    coordinator.collectAuthRootState(
                        activity = activity,
                        hasAttemptedAutoSignIn = { attempted },
                        onAutoSignInAttempted = { attempted = true },
                        onStateChanged = { states += it },
                    )
                }
            runCurrent()
            assertEquals(listOf(AuthRootState.SignedIn(alice)), states)

            authFlow.value = null
            runCurrent()
            assertEquals(listOf(AuthRootState.SignedIn(alice), AuthRootState.Checking), states)

            cleanupGate.complete(Unit)
            advanceUntilIdle()
            assertEquals(
                listOf(AuthRootState.SignedIn(alice), AuthRootState.Checking, AuthRootState.Unauthenticated),
                states,
            )
            collectorJob.cancel()
        }

    @Test
    fun `collectAuthRootState stays Checking when account re-signs-in during in-flight sign-out cleanup`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val cleanupGate = CompletableDeferred<Unit>()
            val states = mutableListOf<AuthRootState>()
            var attempted = true

            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    onClearFirestorePersistence = { cleanupGate.await() },
                )

            val collectorJob =
                launch {
                    coordinator.collectAuthRootState(
                        activity = activity,
                        hasAttemptedAutoSignIn = { attempted },
                        onAutoSignInAttempted = { attempted = true },
                        onStateChanged = { states += it },
                    )
                }
            runCurrent()

            authFlow.value = null
            runCurrent()
            assertEquals(AuthRootState.Checking, states.last())

            // Re-sign-in arrives before cleanup finishes
            authFlow.value = alice
            runCurrent()
            assertEquals(AuthRootState.Checking, states.last())

            cleanupGate.complete(Unit)
            advanceUntilIdle()

            assertFalse(states.contains(AuthRootState.Unauthenticated))
            assertEquals(AuthRootState.SignedIn(alice), states.last())
            collectorJob.cancel()
        }

    @Test
    fun `signOut ignores concurrent re-entrant calls and resets guard when still signed in`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val signOutGate = CompletableDeferred<Unit>()
            var signOutCalls = 0

            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    authController =
                        fakeAuthController(
                            onSignOut = {
                                signOutCalls++
                                signOutGate.await()
                            },
                        ),
                    dispatcher = dispatcher,
                )

            coordinator.signOut()
            coordinator.signOut()
            runCurrent()
            assertEquals(1, signOutCalls)

            // Finish without clearing currentAccount -> guard resets so a subsequent retry succeeds
            signOutGate.complete(Unit)
            advanceUntilIdle()

            coordinator.signOut()
            advanceUntilIdle()
            assertEquals(2, signOutCalls)
        }

    @Test
    fun `deleteAccount maps all outcomes and marks confirmation on delete`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val outcomes =
                ArrayDeque(
                    listOf(
                        AccountDeletionOutcome.OFFLINE,
                        AccountDeletionOutcome.WRONG_ACCOUNT,
                        AccountDeletionOutcome.FAILED,
                        AccountDeletionOutcome.CANCELLED,
                        AccountDeletionOutcome.SUCCESS,
                    ),
                )

            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    authController =
                        fakeAuthController(
                            onDeleteAccount = { onAccountDeleted ->
                                val next = outcomes.removeFirst()
                                if (next == AccountDeletionOutcome.SUCCESS) {
                                    onAccountDeleted()
                                    authFlow.value = null
                                }
                                next
                            },
                        ),
                    dispatcher = dispatcher,
                )

            coordinator.deleteAccount(activity = activity, userId = alice.uid)
            advanceUntilIdle()
            assertEquals(
                AccountDeletionUiState(error = AccountDeletionError.OFFLINE),
                coordinator.accountDeletionState.value,
            )

            coordinator.dismissAccountDeletionError()
            assertEquals(AccountDeletionUiState(), coordinator.accountDeletionState.value)

            coordinator.deleteAccount(activity = activity, userId = alice.uid)
            advanceUntilIdle()
            assertEquals(
                AccountDeletionUiState(error = AccountDeletionError.WRONG_ACCOUNT),
                coordinator.accountDeletionState.value,
            )

            coordinator.deleteAccount(activity = activity, userId = alice.uid)
            advanceUntilIdle()
            assertEquals(
                AccountDeletionUiState(error = AccountDeletionError.GENERIC),
                coordinator.accountDeletionState.value,
            )

            coordinator.deleteAccount(activity = activity, userId = alice.uid)
            advanceUntilIdle()
            assertEquals(AccountDeletionUiState(), coordinator.accountDeletionState.value)

            coordinator.deleteAccount(activity = activity, userId = alice.uid)
            advanceUntilIdle()
            assertEquals(AccountDeletionUiState(), coordinator.accountDeletionState.value)
            assertTrue(coordinator.accountDeletedConfirmation.value)
        }

    @Test
    fun `deleteAccount atomically updates state before releasing in-flight guard for immediate retry`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val firstGate = CompletableDeferred<AccountDeletionOutcome>()
            val secondGate = CompletableDeferred<AccountDeletionOutcome>()
            var callCount = 0

            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    authController =
                        fakeAuthController(
                            onDeleteAccount = {
                                if (++callCount == 1) firstGate.await() else secondGate.await()
                            },
                        ),
                    dispatcher = dispatcher,
                )

            coordinator.deleteAccount(activity = activity, userId = alice.uid)
            runCurrent()
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            // Re-entrant call while first is in flight is ignored
            coordinator.deleteAccount(activity = activity, userId = alice.uid)
            runCurrent()
            assertEquals(1, callCount)

            // First fails -> error state is published and retry can immediately enter isDeleting
            firstGate.complete(AccountDeletionOutcome.FAILED)
            advanceUntilIdle()
            assertEquals(
                AccountDeletionUiState(error = AccountDeletionError.GENERIC),
                coordinator.accountDeletionState.value,
            )

            coordinator.deleteAccount(activity = activity, userId = alice.uid)
            runCurrent()
            assertEquals(2, callCount)
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            secondGate.complete(AccountDeletionOutcome.CANCELLED)
            advanceUntilIdle()
            assertEquals(AccountDeletionUiState(), coordinator.accountDeletionState.value)
        }

    @Test
    fun `onSessionCleared resets deletion state and prevents stale completion from clobbering next session`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val aliceWipeStarted = CompletableDeferred<Unit>()
            val allowAliceWipeFinish = CompletableDeferred<Unit>()
            val bobWipeStarted = CompletableDeferred<Unit>()
            val allowBobWipeFinish = CompletableDeferred<Unit>()
            var callIndex = 0

            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    authController =
                        fakeAuthController(
                            onDeleteAccount = {
                                val currentCall = ++callIndex
                                if (currentCall == 1) {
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
                    dispatcher = dispatcher,
                )

            // Alice starts account deletion (enters NonCancellable wipe)
            coordinator.deleteAccount(activity = activity, userId = alice.uid)
            runCurrent()
            aliceWipeStarted.await()
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            // Session clears (e.g. account switch to Bob) while Alice's NonCancellable wipe is still running
            coordinator.markAccountDeleted()
            coordinator.onSessionCleared()
            assertEquals(AccountDeletionUiState(), coordinator.accountDeletionState.value)
            assertTrue(coordinator.accountDeletedConfirmation.value)

            // Bob starts his own deletion in the new generation
            coordinator.deleteAccount(activity = activity, userId = "bob_uid_456")
            runCurrent()
            bobWipeStarted.await()
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            // Alice's stale NonCancellable wipe finishes with FAILED -> must not clobber Bob's state or guard
            allowAliceWipeFinish.complete(Unit)
            runCurrent()
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            // Re-entrant call for Bob must still be blocked (Alice's finally didn't clear Bob's guard)
            coordinator.deleteAccount(activity = activity, userId = "bob_uid_456")
            runCurrent()
            assertEquals(2, callIndex)

            allowBobWipeFinish.complete(Unit)
            advanceUntilIdle()
            assertEquals(AccountDeletionUiState(), coordinator.accountDeletionState.value)
        }

    @Test
    fun `signInInteractively dismisses accountDeletedConfirmation before delegating`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(null)
            var confirmationDuringSignIn = true
            lateinit var coordinator: AuthSessionCoordinator
            coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    authController =
                        fakeAuthController(
                            onSignInInteractively = {
                                confirmationDuringSignIn = coordinator.accountDeletedConfirmation.value
                                SignInOutcome.SUCCESS
                            },
                        ),
                )

            coordinator.markAccountDeleted()
            assertTrue(coordinator.accountDeletedConfirmation.value)

            val outcome = coordinator.signInInteractively(activity)
            assertEquals(SignInOutcome.SUCCESS, outcome)
            assertFalse(confirmationDuringSignIn)
            assertFalse(coordinator.accountDeletedConfirmation.value)
        }

    private fun createCoordinator(
        authFlow: MutableStateFlow<UserAccount?>,
        onObserve: () -> Unit = {},
        authController: GoogleCredentialAuthController = fakeAuthController(),
        onClearFirestorePersistence: suspend () -> Unit = {},
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = StandardTestDispatcher(),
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
