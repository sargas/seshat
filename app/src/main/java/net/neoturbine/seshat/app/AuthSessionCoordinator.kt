package net.neoturbine.seshat.app

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.presentation.settings.AccountDeletionError
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState

internal sealed interface AuthRootState {
    data object Checking : AuthRootState

    data object Unauthenticated : AuthRootState

    data class SignedIn(
        val account: UserAccount,
    ) : AuthRootState
}

/**
 * Coordinates process-scoped authentication root state, active user session lifecycle,
 * sign-out cleanup, and account deletion across configuration changes while isolating
 * per-session action state with a monotonic session generation.
 */
class AuthSessionCoordinator internal constructor(
    appContext: Context,
    private val authSessionRepository: AuthSessionRepository,
    private val authController: GoogleCredentialAuthController,
    private val connectivityRepository: ConnectivityRepository,
    private val taskRepositoryForUser: (String) -> TaskRepository,
    private val createActiveSession: (String) -> ActiveUserSession,
    private val clearUserDrafts: suspend (String) -> Unit,
    private val clearFirestorePersistence: suspend () -> Unit,
    private val onAccountTransition: (String?) -> Unit = {},
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    coordinatorScope: CoroutineScope? = null,
) {
    private val applicationContext = appContext.applicationContext ?: appContext
    private val scope: CoroutineScope = coordinatorScope ?: CoroutineScope(SupervisorJob() + dispatcher)

    private val lock = Any()
    private var currentSession: ActiveUserSession? = null
    private var activeSessionGeneration: Long = 0L
    private var activeSessionJob: Job = SupervisorJob()
    private var isAuthActionInFlight: Boolean = false
    private var isObserving: Boolean = false
    private var observedUserId: String? = null
    private var observedUserIdInitialized: Boolean = false
    private var hasAttemptedAutoSignIn: Boolean = false
    private var isAutoSignInInFlight: Boolean = false
    private var isCleanupInFlight: Boolean = false
    private var authRootStateFlow: MutableStateFlow<AuthRootState>? = null
    private var cachedAuthRootState: StateFlow<AuthRootState>? = null

    internal val authRootState: StateFlow<AuthRootState>
        get() {
            val stateFlow =
                synchronized(lock) {
                    cachedAuthRootState
                        ?: authRootStateFlowLocked().asStateFlow().also { cachedAuthRootState = it }
                }
            ensureObserving()
            return stateFlow
        }

    internal val activeSessionUserId: String?
        get() = synchronized(lock) { currentSession?.userId }

    private val _accountDeletedConfirmation = MutableStateFlow(false)
    val accountDeletedConfirmation: StateFlow<Boolean> = _accountDeletedConfirmation.asStateFlow()

    private val _accountDeletionState = MutableStateFlow(AccountDeletionUiState())
    val accountDeletionState: StateFlow<AccountDeletionUiState> = _accountDeletionState.asStateFlow()

    fun activeSession(userId: String): ActiveUserSession {
        val (session, sessionToClear, jobToCancel) =
            synchronized(lock) {
                val existing = currentSession
                if (existing != null && existing.userId == userId) {
                    return existing
                }
                val nextSession = createActiveSession(userId)
                currentSession = nextSession
                Triple(nextSession, existing, resetSessionActionStateLocked())
            }
        sessionToClear?.clear()
        jobToCancel.cancel()
        return session
    }

    fun clearActiveSession() {
        val (sessionToClear, jobToCancel) =
            synchronized(lock) {
                val previous = currentSession
                currentSession = null
                previous to resetSessionActionStateLocked()
            }
        sessionToClear?.clear()
        jobToCancel.cancel()
    }

    internal fun activeSessionIfMatching(userId: String): ActiveUserSession? =
        synchronized(lock) { currentSession?.takeIf { it.userId == userId } }

    fun markAccountDeleted() {
        _accountDeletedConfirmation.value = true
    }

    fun dismissAccountDeletedConfirmation() {
        _accountDeletedConfirmation.value = false
    }

    fun dismissAccountDeletionError() {
        synchronized(lock) {
            _accountDeletionState.value = _accountDeletionState.value.copy(error = null)
        }
    }

    suspend fun signInInteractively(activity: Activity): SignInOutcome {
        dismissAccountDeletedConfirmation()
        return authController.signInInteractively(activity = activity)
    }

    fun signOut() = launchAuthAction { authController.signOut(context = applicationContext) }

    fun deleteAccount(
        activity: Activity,
        userId: String,
    ) = launchAuthAction(
        onStart = { _accountDeletionState.value = AccountDeletionUiState(isDeleting = true) },
        onComplete = { outcome -> _accountDeletionState.value = outcome.toUiState() },
    ) {
        authController.deleteAccount(
            activity = activity,
            taskRepository = taskRepositoryForUser(userId),
            isOffline = connectivityRepository::isCurrentlyOffline,
            onAccountDeleted = ::markAccountDeleted,
        )
    }

    internal suspend fun attemptAutoSignInIfNeeded(activity: Activity) {
        ensureObserving()
        val shouldAttempt =
            synchronized(lock) {
                val stateFlow = authRootStateFlowLocked()
                val isBlocked = hasAttemptedAutoSignIn || isAutoSignInInFlight || isCleanupInFlight
                if (isBlocked || authSessionRepository.currentAccount() != null) {
                    false
                } else {
                    isAutoSignInInFlight = true
                    stateFlow.value = AuthRootState.Checking
                    true
                }
            }
        if (!shouldAttempt) return

        var completed = false
        try {
            authController.attemptAutoSignIn(context = activity)
            completed = true
        } finally {
            synchronized(lock) {
                isAutoSignInInFlight = false
                if (completed) {
                    hasAttemptedAutoSignIn = true
                    if (!isCleanupInFlight) {
                        val current = authSessionRepository.currentAccount()
                        authRootStateFlowLocked().value =
                            if (current != null) {
                                AuthRootState.SignedIn(current)
                            } else {
                                AuthRootState.Unauthenticated
                            }
                    }
                }
            }
        }
    }

    internal suspend fun handleAccountChanged(account: UserAccount?) {
        val userId = account?.uid
        val transition = synchronized(lock) { recordAccountTransitionLocked(account) }
        transition.sessionToClear?.clear()
        transition.jobToCancel?.cancel()
        try {
            if (transition.changed) {
                onAccountTransition(userId)
            }
            if (transition.signedOutUserId != null) {
                runSignOutCleanup(transition.signedOutUserId)
            }
            synchronized(lock) {
                updateRootStateAfterTransitionLocked(account)
                if (transition.signedOutUserId != null) {
                    isCleanupInFlight = false
                }
            }
        } finally {
            if (transition.signedOutUserId != null) {
                synchronized(lock) {
                    isCleanupInFlight = false
                }
            }
        }
    }

    private fun ensureObserving() {
        val shouldLaunch =
            synchronized(lock) {
                if (isObserving) {
                    false
                } else {
                    isObserving = true
                    true
                }
            }
        if (!shouldLaunch) return
        scope.launch {
            authSessionRepository.observeSignedInAccount().collect(::handleAccountChanged)
        }
    }

    private fun authRootStateFlowLocked(): MutableStateFlow<AuthRootState> =
        authRootStateFlow ?: run {
            val current = authSessionRepository.currentAccount()
            if (!observedUserIdInitialized) {
                observedUserId = current?.uid ?: currentSession?.userId
                observedUserIdInitialized = true
            }
            val initial = if (current != null) AuthRootState.SignedIn(current) else AuthRootState.Checking
            MutableStateFlow(initial).also { authRootStateFlow = it }
        }

    private fun recordAccountTransitionLocked(account: UserAccount?): AccountTransition {
        val userId = account?.uid
        if (!observedUserIdInitialized) {
            observedUserId = authSessionRepository.currentAccount()?.uid ?: currentSession?.userId
            observedUserIdInitialized = true
        }
        val previousUserId = observedUserId
        observedUserId = userId
        val changed = previousUserId != userId
        val isDirectSwitch = previousUserId != null && userId != null && changed
        val signedOutUserId = previousUserId?.takeIf { it.isNotBlank() && userId == null }

        var sessionToClear: ActiveUserSession? = null
        var jobToCancel: Job? = null
        if (isDirectSwitch) {
            if (currentSession?.userId != userId) {
                sessionToClear = currentSession
                currentSession = null
            }
            jobToCancel = resetSessionActionStateLocked()
        }
        if (signedOutUserId != null) {
            hasAttemptedAutoSignIn = true
            isCleanupInFlight = true
            authRootStateFlowLocked().value = AuthRootState.Checking
        }
        return AccountTransition(
            changed = changed,
            signedOutUserId = signedOutUserId,
            sessionToClear = sessionToClear,
            jobToCancel = jobToCancel,
        )
    }

    private fun updateRootStateAfterTransitionLocked(account: UserAccount?) {
        if (account != null) {
            hasAttemptedAutoSignIn = true
        }
        authRootStateFlowLocked().value =
            when {
                account != null -> AuthRootState.SignedIn(account)
                authSessionRepository.currentAccount() != null -> AuthRootState.Checking
                hasAttemptedAutoSignIn -> AuthRootState.Unauthenticated
                else -> AuthRootState.Checking
            }
    }

    private suspend fun runSignOutCleanup(signedOutUserId: String) {
        val firstFailure =
            withContext(NonCancellable) {
                val cleanupSteps: List<suspend () -> Unit> =
                    listOf(
                        { clearActiveSession() },
                        { clearUserDrafts(signedOutUserId) },
                        { clearFirestorePersistence() },
                    )
                var failure: Throwable? = null
                for (step in cleanupSteps) {
                    runCatching { step() }.onFailure { error ->
                        if (failure == null) {
                            failure = error
                        } else {
                            failure.addSuppressed(error)
                        }
                    }
                }
                failure
            }
        firstFailure?.let { throw it }
    }

    private fun resetSessionActionStateLocked(): Job {
        activeSessionGeneration++
        val previousJob = activeSessionJob
        activeSessionJob = SupervisorJob()
        isAuthActionInFlight = false
        _accountDeletionState.value = AccountDeletionUiState()
        return previousJob
    }

    private fun <T : Any> launchAuthAction(
        onStart: () -> Unit = {},
        onComplete: (T) -> Unit = {},
        action: suspend () -> T,
    ) {
        val (generation, actionScope) =
            synchronized(lock) {
                if (isAuthActionInFlight) return
                isAuthActionInFlight = true
                onStart()
                activeSessionGeneration to CoroutineScope(activeSessionJob + dispatcher)
            }
        actionScope.launch {
            var result: T? = null
            try {
                result = action()
            } finally {
                synchronized(lock) {
                    if (activeSessionGeneration == generation) {
                        result?.let(onComplete)
                        if (authSessionRepository.currentAccount() != null) {
                            isAuthActionInFlight = false
                        }
                    }
                }
            }
        }
    }

    private data class AccountTransition(
        val changed: Boolean,
        val signedOutUserId: String?,
        val sessionToClear: ActiveUserSession?,
        val jobToCancel: Job?,
    )
}

private fun AccountDeletionOutcome.toUiState(): AccountDeletionUiState =
    when (this) {
        AccountDeletionOutcome.SUCCESS, AccountDeletionOutcome.CANCELLED -> AccountDeletionUiState()
        AccountDeletionOutcome.OFFLINE -> AccountDeletionUiState(error = AccountDeletionError.OFFLINE)
        AccountDeletionOutcome.WRONG_ACCOUNT -> AccountDeletionUiState(error = AccountDeletionError.WRONG_ACCOUNT)
        AccountDeletionOutcome.FAILED -> AccountDeletionUiState(error = AccountDeletionError.GENERIC)
    }
