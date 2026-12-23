package net.neoturbine.seshat.app

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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
 * Coordinates authentication root state transitions, sign-out, and account deletion across
 * configuration changes while isolating per-session action state with a monotonic session generation.
 */
class AuthSessionCoordinator internal constructor(
    appContext: Context,
    private val authSessionRepository: AuthSessionRepository,
    private val authController: GoogleCredentialAuthController,
    private val connectivityRepository: ConnectivityRepository,
    private val taskRepositoryForUser: (String) -> TaskRepository,
    private val createAuthSessionCleanup: (onCleanupStateChanged: (Boolean) -> Unit) -> AuthSessionCleanup,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    private val applicationContext = appContext.applicationContext ?: appContext

    private val lock = Any()
    private var activeSessionGeneration: Long = 0L
    private var activeSessionJob: Job = SupervisorJob()
    private var isAuthActionInFlight: Boolean = false

    private val _accountDeletedConfirmation = MutableStateFlow(false)
    val accountDeletedConfirmation: StateFlow<Boolean> = _accountDeletedConfirmation.asStateFlow()

    private val _accountDeletionState = MutableStateFlow(AccountDeletionUiState())
    val accountDeletionState: StateFlow<AccountDeletionUiState> = _accountDeletionState.asStateFlow()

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

    fun signOut() {
        val (generation, scope) =
            synchronized(lock) {
                if (isAuthActionInFlight) return
                isAuthActionInFlight = true
                activeSessionGeneration to CoroutineScope(activeSessionJob + dispatcher)
            }
        scope.launch {
            try {
                authController.signOut(context = applicationContext)
            } finally {
                synchronized(lock) {
                    if (activeSessionGeneration == generation && authSessionRepository.currentAccount() != null) {
                        isAuthActionInFlight = false
                    }
                }
            }
        }
    }

    fun deleteAccount(
        activity: Activity,
        userId: String,
    ) {
        val (generation, scope) =
            synchronized(lock) {
                if (isAuthActionInFlight) return
                isAuthActionInFlight = true
                _accountDeletionState.value = AccountDeletionUiState(isDeleting = true)
                activeSessionGeneration to CoroutineScope(activeSessionJob + dispatcher)
            }
        scope.launch {
            var outcome: AccountDeletionOutcome? = null
            try {
                outcome =
                    authController.deleteAccount(
                        activity = activity,
                        taskRepository = taskRepositoryForUser(userId),
                        isOffline = connectivityRepository::isCurrentlyOffline,
                        onAccountDeleted = ::markAccountDeleted,
                    )
            } finally {
                synchronized(lock) {
                    if (activeSessionGeneration == generation) {
                        outcome?.let { resolved ->
                            _accountDeletionState.value = resolved.toUiState()
                        }
                        if (authSessionRepository.currentAccount() != null) {
                            isAuthActionInFlight = false
                        }
                    }
                }
            }
        }
    }

    internal fun onSessionCleared() {
        val jobToCancel =
            synchronized(lock) {
                activeSessionGeneration++
                val previousJob = activeSessionJob
                activeSessionJob = SupervisorJob()
                isAuthActionInFlight = false
                _accountDeletionState.value = AccountDeletionUiState()
                previousJob
            }
        jobToCancel.cancel()
    }

    internal fun initialAuthRootState(hasAttemptedAutoSignIn: Boolean): AuthRootState {
        val current = authSessionRepository.currentAccount()
        return when {
            current != null -> AuthRootState.SignedIn(current)
            hasAttemptedAutoSignIn -> AuthRootState.Unauthenticated
            else -> AuthRootState.Checking
        }
    }

    internal suspend fun collectAuthRootState(
        activity: Activity,
        hasAttemptedAutoSignIn: () -> Boolean,
        onAutoSignInAttempted: () -> Unit,
        onStateChanged: (AuthRootState) -> Unit,
    ) {
        val cleanup =
            createAuthSessionCleanup { isCleaning ->
                if (isCleaning) {
                    onStateChanged(AuthRootState.Checking)
                }
            }
        authSessionRepository.observeSignedInAccount().collect { account ->
            cleanup.onAccountChanged(account?.uid)
            if (account != null) {
                onAutoSignInAttempted()
                onStateChanged(AuthRootState.SignedIn(account))
            } else {
                if (!hasAttemptedAutoSignIn()) {
                    onStateChanged(AuthRootState.Checking)
                    authController.attemptAutoSignIn(context = activity)
                    onAutoSignInAttempted()
                }
                if (authSessionRepository.currentAccount() == null) {
                    onStateChanged(AuthRootState.Unauthenticated)
                }
            }
        }
    }
}

private fun AccountDeletionOutcome.toUiState(): AccountDeletionUiState =
    when (this) {
        AccountDeletionOutcome.SUCCESS,
        AccountDeletionOutcome.CANCELLED,
        -> {
            AccountDeletionUiState()
        }

        AccountDeletionOutcome.OFFLINE -> {
            AccountDeletionUiState(error = AccountDeletionError.OFFLINE)
        }

        AccountDeletionOutcome.WRONG_ACCOUNT -> {
            AccountDeletionUiState(error = AccountDeletionError.WRONG_ACCOUNT)
        }

        AccountDeletionOutcome.FAILED -> {
            AccountDeletionUiState(error = AccountDeletionError.GENERIC)
        }
    }
