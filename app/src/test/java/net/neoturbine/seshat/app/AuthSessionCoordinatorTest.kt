package net.neoturbine.seshat.app

import android.app.Activity
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.presentation.settings.AccountDeletionError
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import net.neoturbine.seshat.testutil.FakeAuthSessionRepository
import net.neoturbine.seshat.testutil.FakeConnectivityRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class AuthSessionCoordinatorTest {
    private val alice = UserAccount(uid = "alice_uid_123", displayName = "Example Alice", email = "alice@example.com")
    private val bob = UserAccount(uid = "bob_uid_456", displayName = "Example Bob", email = "bob@example.com")
    private val appContext = mock(Context::class.java)
    private val activity = mock(Activity::class.java)

    private class ClearingSpyViewModel(
        private val onClearedCallback: () -> Unit,
    ) : ViewModel() {
        override fun onCleared() {
            onClearedCallback()
        }
    }

    @Test
    fun `authRootState observes once and stays Checking on auto sign-in until account emits`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(null)
            var observeCount = 0
            val gate = CompletableDeferred<Unit>()
            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    onObserve = { observeCount++ },
                    onAttemptAutoSignIn = {
                        gate.await()
                        authFlow.value = alice
                        true
                    },
                )

            val states = mutableListOf<AuthRootState>()
            val collector = launch { coordinator.authRootState.collect { states += it } }
            assertEquals(AuthRootState.Checking, coordinator.authRootState.value)

            val attemptJob = launch { coordinator.attemptAutoSignInIfNeeded(activity) }
            runCurrent()
            assertEquals(1, observeCount)
            assertEquals(listOf(AuthRootState.Checking), states)

            gate.complete(Unit)
            advanceUntilIdle()
            attemptJob.join()

            assertEquals(1, observeCount)
            assertFalse(states.contains(AuthRootState.Unauthenticated))
            assertEquals(AuthRootState.SignedIn(alice), states.last())
            collector.cancel()
        }

    @Test
    fun `attemptAutoSignInIfNeeded transitions Checking to Unauthenticated and skips subsequent calls`() =
        runTest {
            var autoSignInCalls = 0
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(null),
                    onAttemptAutoSignIn = {
                        autoSignInCalls++
                        false
                    },
                )

            val states = mutableListOf<AuthRootState>()
            val collector = launch { coordinator.authRootState.collect { states += it } }
            runCurrent()
            coordinator.attemptAutoSignInIfNeeded(activity)
            advanceUntilIdle()

            assertEquals(1, autoSignInCalls)
            assertEquals(listOf(AuthRootState.Checking, AuthRootState.Unauthenticated), states)

            coordinator.attemptAutoSignInIfNeeded(activity)
            advanceUntilIdle()

            assertEquals(1, autoSignInCalls)
            assertEquals(listOf(AuthRootState.Checking, AuthRootState.Unauthenticated), states)
            collector.cancel()
        }

    @Test
    fun `attemptAutoSignInIfNeeded retries cleanly when cancelled mid-flight`() =
        runTest {
            val started = CompletableDeferred<Unit>()
            var autoSignInCalls = 0
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(null),
                    onAttemptAutoSignIn = {
                        if (++autoSignInCalls == 1) {
                            started.complete(Unit)
                            CompletableDeferred<Boolean>().await()
                        } else {
                            false
                        }
                    },
                )

            val attemptJob = launch { coordinator.attemptAutoSignInIfNeeded(activity) }
            runCurrent()
            started.await()

            attemptJob.cancel()
            advanceUntilIdle()
            assertEquals(AuthRootState.Checking, coordinator.authRootState.value)

            coordinator.attemptAutoSignInIfNeeded(activity)
            advanceUntilIdle()
            assertEquals(2, autoSignInCalls)
            assertEquals(AuthRootState.Unauthenticated, coordinator.authRootState.value)
        }

    @Test
    fun `rotation during in-flight sign-out cleanup stays Checking and never flashes Unauthenticated`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val cleanupGate = CompletableDeferred<Unit>()
            var observeCount = 0
            var autoSignInCalls = 0
            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    onObserve = { observeCount++ },
                    onAttemptAutoSignIn = {
                        autoSignInCalls++
                        false
                    },
                    onClearFirestorePersistence = { cleanupGate.await() },
                )

            assertEquals(AuthRootState.SignedIn(alice), coordinator.authRootState.value)
            runCurrent()

            authFlow.value = null
            runCurrent()
            assertEquals(AuthRootState.Checking, coordinator.authRootState.value)

            // Simulate Activity recreation mid-cleanup: new collector subscribes and calls attemptAutoSignInIfNeeded
            val recreatedStates = mutableListOf<AuthRootState>()
            val recreatedCollector = launch { coordinator.authRootState.collect { recreatedStates += it } }
            coordinator.attemptAutoSignInIfNeeded(mock(Activity::class.java))
            runCurrent()

            assertEquals(listOf(AuthRootState.Checking), recreatedStates)
            assertEquals(0, autoSignInCalls)
            assertEquals(1, observeCount)

            cleanupGate.complete(Unit)
            // BackgroundWork tasks enqueued by completing a deferred need runCurrent() on coroutines-test 1.11.0.
            runCurrent()
            advanceUntilIdle()

            assertEquals(listOf(AuthRootState.Checking, AuthRootState.Unauthenticated), recreatedStates)
            assertEquals(1, observeCount)
            recreatedCollector.cancel()
        }

    @Test
    fun `re-signing in during in-flight sign-out cleanup stays Checking and transitions to SignedIn`() =
        runTest {
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val cleanupGate = CompletableDeferred<Unit>()
            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    onClearFirestorePersistence = { cleanupGate.await() },
                )

            val states = mutableListOf<AuthRootState>()
            val collector = launch { coordinator.authRootState.collect { states += it } }
            runCurrent()
            assertEquals(AuthRootState.SignedIn(alice), states.last())

            authFlow.value = null
            runCurrent()
            assertEquals(AuthRootState.Checking, states.last())

            authFlow.value = alice
            runCurrent()
            assertEquals(AuthRootState.Checking, states.last())

            cleanupGate.complete(Unit)
            runCurrent()
            advanceUntilIdle()

            assertFalse(states.contains(AuthRootState.Unauthenticated))
            assertEquals(AuthRootState.SignedIn(alice), states.last())
            collector.cancel()
        }

    @Test
    fun `direct account switch clears previous session resets deletion state and skips Firestore clear`() =
        runTest {
            val deleteGate = CompletableDeferred<AccountDeletionOutcome>()
            val transitions = mutableListOf<String?>()
            var firestoreCleared = false
            var deleteCalls = 0
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val coordinator =
                createCoordinator(
                    authFlow = authFlow,
                    onDeleteAccount = {
                        deleteCalls++
                        deleteGate.await()
                    },
                    onClearFirestorePersistence = { firestoreCleared = true },
                    onAccountTransition = { transitions += it },
                )

            assertEquals(AuthRootState.SignedIn(alice), coordinator.authRootState.value)
            runCurrent()
            var aliceSessionCleared = false
            attachClearingSpy(coordinator.activeSession(alice.uid)) { aliceSessionCleared = true }
            assertEquals(alice.uid, coordinator.activeSessionUserId)
            coordinator.deleteAccount(activity, alice.uid)
            runCurrent()
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            authFlow.value = bob
            runCurrent()
            advanceUntilIdle()

            assertTrue(aliceSessionCleared)
            assertNull(coordinator.activeSessionUserId)
            assertEquals(AccountDeletionUiState(), coordinator.accountDeletionState.value)
            assertEquals(listOf(bob.uid), transitions)
            assertFalse(firestoreCleared)
            assertEquals(AuthRootState.SignedIn(bob), coordinator.authRootState.value)

            // Guard was reset so Bob can start a deletion immediately
            coordinator.deleteAccount(activity, bob.uid)
            runCurrent()
            assertEquals(2, deleteCalls)
            assertTrue(coordinator.accountDeletionState.value.isDeleting)
            deleteGate.complete(AccountDeletionOutcome.CANCELLED)
            advanceUntilIdle()
        }

    @Test
    fun `initial unauthenticated state is ignored while later signed out transition cleans once`() =
        runTest {
            val cleanupEvents = mutableListOf<String>()
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(null),
                    onClearUserDrafts = { userId -> cleanupEvents.add("drafts:$userId") },
                    onClearFirestorePersistence = { cleanupEvents.add("firestore") },
                )

            coordinator.handleAccountChanged(null)
            coordinator.handleAccountChanged(alice)
            attachClearingSpy(coordinator.activeSession(alice.uid)) { cleanupEvents.add("session") }
            assertTrue(cleanupEvents.isEmpty())

            coordinator.handleAccountChanged(null)
            coordinator.handleAccountChanged(null)

            assertEquals(listOf("session", "drafts:alice_uid_123", "firestore"), cleanupEvents)
        }

    @Test
    fun `non-cancellable cleanup completes all three steps when caller is cancelled mid-draft-clear`() =
        runTest {
            val cleanupEvents = mutableListOf<String>()
            val draftClearStarted = CompletableDeferred<Unit>()
            val finishDraftClear = CompletableDeferred<Unit>()
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(alice),
                    onClearUserDrafts = {
                        draftClearStarted.complete(Unit)
                        finishDraftClear.await()
                        cleanupEvents.add("drafts")
                    },
                    onClearFirestorePersistence = { cleanupEvents.add("firestore") },
                )
            attachClearingSpy(coordinator.activeSession(alice.uid)) { cleanupEvents.add("session") }

            val cleanupJob = launch { coordinator.handleAccountChanged(null) }
            draftClearStarted.await()
            cleanupJob.cancel()
            finishDraftClear.complete(Unit)
            cleanupJob.join()

            assertEquals(listOf("session", "drafts", "firestore"), cleanupEvents)
        }

    @Test
    fun `subsequent cleanup steps still execute when user drafts cleanup throws`() =
        runTest {
            val cleanupEvents = mutableListOf<String>()
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(alice),
                    onClearUserDrafts = { throw IllegalStateException("Simulated drafts cleanup error") },
                    onClearFirestorePersistence = { cleanupEvents.add("firestore") },
                )
            attachClearingSpy(coordinator.activeSession(alice.uid)) { cleanupEvents.add("session") }

            val failure = runCatching { coordinator.handleAccountChanged(null) }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals(listOf("session", "firestore"), cleanupEvents)
            assertEquals(AuthRootState.Checking, coordinator.authRootState.value)
        }

    @Test
    fun `multiple cleanup failures preserve primary exception with suppressed follow-ups`() =
        runTest {
            val cleanupEvents = mutableListOf<String>()
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(alice),
                    onClearUserDrafts = { throw IllegalStateException("Drafts failure") },
                    onClearFirestorePersistence = { throw IllegalArgumentException("Firestore failure") },
                )
            attachClearingSpy(coordinator.activeSession(alice.uid)) { cleanupEvents.add("session") }

            val failure = runCatching { coordinator.handleAccountChanged(null) }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals(1, failure?.suppressedExceptions?.size)
            assertTrue(failure?.suppressedExceptions?.first() is IllegalArgumentException)
            assertEquals(listOf("session"), cleanupEvents)
        }

    @Test
    fun `account transition callback fires on sign-in, direct account switch, and sign-out`() =
        runTest {
            val transitions = mutableListOf<String?>()
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(null),
                    onAccountTransition = { transitions.add(it) },
                )

            coordinator.handleAccountChanged(null)
            coordinator.handleAccountChanged(alice)
            coordinator.handleAccountChanged(alice)
            coordinator.handleAccountChanged(bob)
            coordinator.handleAccountChanged(null)

            assertEquals(listOf(alice.uid, bob.uid, null), transitions)
        }

    @Test
    fun `signOut ignores concurrent re-entrant calls and resets guard when still signed in`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            var calls = 0
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(alice),
                    onSignOut = {
                        calls++
                        gate.await()
                    },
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
    fun `clearActiveSession resets deletion state and prevents stale completion from clobbering next session`() =
        runTest {
            val aliceWipeStarted = CompletableDeferred<Unit>()
            val allowAliceWipeFinish = CompletableDeferred<Unit>()
            val bobWipeStarted = CompletableDeferred<Unit>()
            val allowBobWipeFinish = CompletableDeferred<Unit>()
            var callIndex = 0
            val coordinator =
                createCoordinator(
                    authFlow = MutableStateFlow(alice),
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
                )

            coordinator.deleteAccount(activity, alice.uid)
            runCurrent()
            aliceWipeStarted.await()
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            coordinator.markAccountDeleted()
            coordinator.clearActiveSession()
            assertEquals(AccountDeletionUiState(), coordinator.accountDeletionState.value)
            assertTrue(coordinator.accountDeletedConfirmation.value)

            coordinator.deleteAccount(activity, bob.uid)
            runCurrent()
            bobWipeStarted.await()
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            // Alice's stale NonCancellable wipe finishes -> must not clobber Bob's state or guard
            allowAliceWipeFinish.complete(Unit)
            runCurrent()
            assertTrue(coordinator.accountDeletionState.value.isDeleting)

            coordinator.deleteAccount(activity, bob.uid)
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
                    onSignInInteractively = {
                        confirmationDuringSignIn = coordinator.accountDeletedConfirmation.value
                        SignInOutcome.SUCCESS
                    },
                )

            coordinator.markAccountDeleted()
            assertEquals(SignInOutcome.SUCCESS, coordinator.signInInteractively(activity))
            assertFalse(confirmationDuringSignIn)
            assertFalse(coordinator.accountDeletedConfirmation.value)
        }

    private fun attachClearingSpy(
        owner: ViewModelStoreOwner,
        onCleared: () -> Unit,
    ) {
        ViewModelProvider(owner, viewModelFactory { initializer { ClearingSpyViewModel(onCleared) } })[
            ClearingSpyViewModel::class.java,
        ]
    }

    private fun mockAppContext(): Context =
        mock(Context::class.java).also { ctx ->
            `when`(ctx.applicationContext).thenReturn(ctx)
        }

    private fun testSessionScope(userId: String): SeshatContainer.UserSessionScope =
        SeshatContainer(
            context = mockAppContext(),
            overrides =
                SeshatContainerOverrides(
                    taskRepositoryFactory = { FakeTaskRepository(YearMonth.of(2026, 11)) },
                ),
        ).UserSessionScope(userId)

    private fun TestScope.createCoordinator(
        authFlow: MutableStateFlow<UserAccount?>,
        onObserve: () -> Unit = {},
        onAttemptAutoSignIn: suspend () -> Boolean = { false },
        onSignInInteractively: suspend () -> SignInOutcome = { SignInOutcome.CANCELLED },
        onSignOut: suspend () -> Unit = {},
        onDeleteAccount: suspend (onAccountDeleted: () -> Unit) -> AccountDeletionOutcome = {
            AccountDeletionOutcome.SUCCESS
        },
        onClearUserDrafts: suspend (String) -> Unit = {},
        onClearFirestorePersistence: suspend () -> Unit = {},
        onAccountTransition: (String?) -> Unit = {},
        dispatcher: CoroutineDispatcher = StandardTestDispatcher(testScheduler),
        coordinatorScope: CoroutineScope = backgroundScope,
    ): AuthSessionCoordinator {
        val authRepo = FakeAuthSessionRepository(accountFlow = authFlow, onObserve = onObserve)
        val controller =
            fakeAuthController(
                onAttemptAutoSignIn = onAttemptAutoSignIn,
                onSignInInteractively = onSignInInteractively,
                onSignOut = onSignOut,
                onDeleteAccount = onDeleteAccount,
            )
        return AuthSessionCoordinator(
            appContext = appContext,
            authSessionRepository = authRepo,
            authController = controller,
            connectivityRepository = FakeConnectivityRepository(),
            taskRepositoryForUser = { FakeTaskRepository(YearMonth.of(2026, 11)) },
            createActiveSession = { userId ->
                ActiveUserSession(userId = userId, scope = testSessionScope(userId))
            },
            clearUserDrafts = onClearUserDrafts,
            clearFirestorePersistence = onClearFirestorePersistence,
            onAccountTransition = onAccountTransition,
            dispatcher = dispatcher,
            coordinatorScope = coordinatorScope,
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
