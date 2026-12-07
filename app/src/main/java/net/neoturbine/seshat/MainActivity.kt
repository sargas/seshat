package net.neoturbine.seshat

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.neoturbine.seshat.app.AccountDeletionOutcome
import net.neoturbine.seshat.app.DefaultSeshatAuthActions
import net.neoturbine.seshat.app.SeshatApplication
import net.neoturbine.seshat.app.SeshatAuthActions
import net.neoturbine.seshat.app.SeshatContainer
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.SeshatApp
import net.neoturbine.seshat.presentation.screens.AuthCheckingScreen
import net.neoturbine.seshat.presentation.screens.AuthScreen
import net.neoturbine.seshat.presentation.settings.AccountDeletionError
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import net.neoturbine.seshat.ui.theme.SeshatTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as SeshatApplication
        val container = app.container
        val authActions = app.authActions
        var isPreferencesGateOpen = false
        val hasTimedOut = mutableStateOf(false)
        installPreferencesPreDrawGate { isPreferencesGateOpen }

        // Ensure a stalled DataStore read never freezes the cold-start frame indefinitely.
        lifecycleScope.launch {
            delay(PRE_DRAW_TIMEOUT_MILLIS)
            if (!isPreferencesGateOpen) {
                hasTimedOut.value = true
            }
        }

        setContent {
            val displayPreferences by container.preferencesRepository
                .observeDisplayPreferences()
                .collectAsStateWithLifecycle(initialValue = null)

            val loadedPreferences =
                displayPreferences
                    ?: if (hasTimedOut.value) {
                        DisplayPreferences()
                    } else {
                        return@setContent
                    }
            SideEffect {
                if (!isPreferencesGateOpen) {
                    isPreferencesGateOpen = true
                }
            }

            val systemDark = isSystemInDarkTheme()
            val useDarkTheme =
                when (loadedPreferences.themePreference) {
                    ThemePreference.SYSTEM -> systemDark
                    ThemePreference.LIGHT -> false
                    ThemePreference.DARK -> true
                }

            SyncEdgeToEdgeBars(useDarkTheme = useDarkTheme)

            SeshatTheme(
                darkTheme = useDarkTheme,
                dynamicColor = loadedPreferences.dynamicColor,
            ) {
                SeshatAuthenticatedRoot(
                    activity = this@MainActivity,
                    container = container,
                    authActions = authActions,
                )
            }
        }
    }

    // Hold the first frame on the native launch screen until DataStore emits the saved
    // DisplayPreferences (or the timeout fallback fires) so explicit Dark or Light mode
    // never flashes on cold start.
    private fun installPreferencesPreDrawGate(isLoaded: () -> Boolean) {
        val contentView = findViewById<View>(android.R.id.content)
        val listener =
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean =
                    if (isLoaded()) {
                        if (contentView.viewTreeObserver.isAlive) {
                            contentView.viewTreeObserver.removeOnPreDrawListener(this)
                        }
                        true
                    } else {
                        false
                    }
            }
        contentView.viewTreeObserver.addOnPreDrawListener(listener)
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY && contentView.viewTreeObserver.isAlive) {
                    contentView.viewTreeObserver.removeOnPreDrawListener(listener)
                }
            },
        )
    }

    @Composable
    private fun SyncEdgeToEdgeBars(useDarkTheme: Boolean) {
        DisposableEffect(useDarkTheme) {
            val style =
                if (useDarkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            onDispose {}
        }
    }

    internal companion object {
        const val PRE_DRAW_TIMEOUT_MILLIS = 500L
    }
}

@Composable
internal fun SeshatAuthenticatedRoot(
    activity: Activity,
    container: SeshatContainer,
    authActions: SeshatAuthActions = DefaultSeshatAuthActions,
) {
    val signedInAccount by container.authSessionRepository
        .observeSignedInAccount()
        .collectAsStateWithLifecycle(
            initialValue = container.authSessionRepository.currentAccount(),
        )

    var hasAttemptedAutoSignIn by rememberSaveable { mutableStateOf(signedInAccount != null) }
    var isCleaningSignedOutSession by remember { mutableStateOf(false) }
    val authSessionCleanup =
        remember(container) {
            container.createAuthSessionCleanup { isCleaningSignedOutSession = it }
        }

    LaunchedEffect(authSessionCleanup) {
        var isInitialAuthState = true
        container.authSessionRepository.observeSignedInAccount().collect { account ->
            authSessionCleanup.onAccountChanged(account?.uid)

            if (isInitialAuthState) {
                isInitialAuthState = false
                if (account == null && !hasAttemptedAutoSignIn) {
                    try {
                        authActions.attemptAutoSignIn(
                            context = activity,
                            suppressionStore = container.silentSignInSuppressionStore,
                        )
                    } finally {
                        hasAttemptedAutoSignIn = true
                    }
                } else {
                    hasAttemptedAutoSignIn = true
                }
            }
        }
    }

    val account = signedInAccount

    when {
        account == null && (!hasAttemptedAutoSignIn || isCleaningSignedOutSession) -> {
            AuthCheckingScreen()
        }

        account == null -> {
            SeshatUnauthenticatedRoot(activity, container, authActions)
        }

        else -> {
            SeshatSignedInRoot(activity, container, account.uid, authActions)
        }
    }
}

@Composable
private fun SeshatUnauthenticatedRoot(
    activity: Activity,
    container: SeshatContainer,
    authActions: SeshatAuthActions,
) {
    val coroutineScope = rememberCoroutineScope()
    val showAccountDeletedBanner by container.accountDeletedConfirmation.collectAsStateWithLifecycle()
    val statusMessage =
        if (showAccountDeletedBanner) {
            stringResource(R.string.auth_account_deleted_confirmation)
        } else {
            null
        }
    var isSigningIn by remember { mutableStateOf(false) }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }

    AuthScreen(
        isLoading = isSigningIn,
        errorMessage = authErrorMessage,
        statusMessage = statusMessage,
        onContinueWithGoogle = {
            if (!isSigningIn) {
                isSigningIn = true
                authErrorMessage = null
                container.dismissAccountDeletedConfirmation()
                coroutineScope.launch {
                    authActions.signInInteractively(
                        activity = activity,
                        suppressionStore = container.silentSignInSuppressionStore,
                        onSuccess = {
                            isSigningIn = false
                            authErrorMessage = null
                        },
                        onCancelled = {
                            isSigningIn = false
                        },
                        onError = { message ->
                            isSigningIn = false
                            authErrorMessage = message
                        },
                    )
                }
            }
        },
        onDismissError = { authErrorMessage = null },
        onDismissStatus = container::dismissAccountDeletedConfirmation,
    )
}

@Composable
private fun SeshatSignedInRoot(
    activity: Activity,
    container: SeshatContainer,
    userId: String,
    authActions: SeshatAuthActions,
) {
    // Keep authenticated ViewModels and Firestore listeners scoped to this user.
    key(userId) {
        val activeSession = remember(userId) { container.activeSession(userId) }
        val userScope = activeSession.scope
        val accountDeletionState by userScope.accountDeletionState.collectAsStateWithLifecycle()
        val sessionViewModelStoreOwner =
            remember(activeSession, activity) {
                object :
                    ViewModelStoreOwner by activeSession.viewModelStoreOwner,
                    HasDefaultViewModelProviderFactory {
                    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
                        get() = userScope.viewModelFactory

                    override val defaultViewModelCreationExtras: CreationExtras
                        get() =
                            (activity as? HasDefaultViewModelProviderFactory)?.defaultViewModelCreationExtras
                                ?: CreationExtras.Empty
                }
            }

        CompositionLocalProvider(LocalViewModelStoreOwner provides sessionViewModelStoreOwner) {
            SeshatApp(
                viewModelFactory = userScope.viewModelFactory,
                journalViewModelKey = userScope.userId,
                onSignOut = {
                    launchSignOut(
                        activity = activity,
                        container = container,
                        userScope = userScope,
                        authActions = authActions,
                    )
                },
                accountDeletionState = accountDeletionState,
                onDeleteAccount = {
                    launchAccountDeletion(
                        activity = activity,
                        container = container,
                        userScope = userScope,
                        authActions = authActions,
                    )
                },
                onDismissDeleteAccountError = userScope::dismissAccountDeletionError,
            )
        }
    }
}

private fun launchSignOut(
    activity: Activity,
    container: SeshatContainer,
    userScope: SeshatContainer.UserSessionScope,
    authActions: SeshatAuthActions,
) {
    if (!userScope.signOutGuard.tryStart()) return
    val appContext = activity.applicationContext
    userScope.sessionCoroutineScope.launch {
        try {
            authActions.signOut(
                context = appContext,
                suppressionStore = container.silentSignInSuppressionStore,
            )
        } finally {
            if (container.authSessionRepository.currentAccount() != null) {
                userScope.signOutGuard.reset()
            }
        }
    }
}

private fun launchAccountDeletion(
    activity: Activity,
    container: SeshatContainer,
    userScope: SeshatContainer.UserSessionScope,
    authActions: SeshatAuthActions,
) {
    if (!userScope.signOutGuard.tryStart()) return
    userScope.updateAccountDeletionState(AccountDeletionUiState(isDeleting = true))
    userScope.sessionCoroutineScope.launch {
        val outcome =
            try {
                authActions.deleteAccount(
                    activity = activity,
                    taskRepository = userScope.taskRepository,
                    isOffline = container.connectivityRepository::isCurrentlyOffline,
                    suppressionStore = container.silentSignInSuppressionStore,
                    onAccountDeleted = container::markAccountDeleted,
                )
            } finally {
                if (container.authSessionRepository.currentAccount() != null) {
                    userScope.signOutGuard.reset()
                }
            }
        userScope.updateAccountDeletionState(outcome.toUiState())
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
