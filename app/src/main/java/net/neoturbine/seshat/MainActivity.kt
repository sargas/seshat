package net.neoturbine.seshat

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.launch
import net.neoturbine.seshat.app.AccountDeletionOutcome
import net.neoturbine.seshat.app.AppLaunchIntentContract
import net.neoturbine.seshat.app.SeshatApplication
import net.neoturbine.seshat.app.SeshatContainer
import net.neoturbine.seshat.domain.model.AppLaunchRequest
import net.neoturbine.seshat.domain.model.AppLaunchTarget
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.SeshatApp
import net.neoturbine.seshat.presentation.screens.AuthCheckingScreen
import net.neoturbine.seshat.presentation.screens.AuthScreen
import net.neoturbine.seshat.presentation.settings.AccountDeletionError
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import net.neoturbine.seshat.ui.theme.SeshatTheme

class MainActivity : ComponentActivity() {
    internal var nextLaunchRequestId: Long = 0L
        private set
    internal var pendingLaunchRequest by mutableStateOf<AppLaunchRequest?>(null)
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            acceptLaunchIntent(intent)
        } else {
            restoreLaunchRequestState(savedInstanceState)
        }

        val container = (application as SeshatApplication).container
        var displayPreferences by mutableStateOf<DisplayPreferences?>(null)
        splashScreen.setKeepOnScreenCondition { displayPreferences == null }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.preferencesRepository.observeDisplayPreferences().collect { prefs ->
                    displayPreferences = prefs
                }
            }
        }

        setContent {
            val loadedPreferences = displayPreferences ?: return@setContent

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
                    launchRequest = pendingLaunchRequest,
                    onConsumeLaunchRequest = ::consumeLaunchRequest,
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_NEXT_LAUNCH_REQUEST_ID, nextLaunchRequestId)
        pendingLaunchRequest?.let { request ->
            outState.putLong(KEY_PENDING_LAUNCH_REQUEST_ID, request.id)
            outState.putString(KEY_PENDING_LAUNCH_TARGET, request.target.wireValue)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptLaunchIntent(intent)
    }

    internal fun consumeLaunchRequest(handledId: Long) {
        if (pendingLaunchRequest?.id == handledId) {
            pendingLaunchRequest = null
        }
    }

    private fun restoreLaunchRequestState(savedInstanceState: Bundle) {
        nextLaunchRequestId = savedInstanceState.getLong(KEY_NEXT_LAUNCH_REQUEST_ID, 0L)
        val pendingId = savedInstanceState.getLong(KEY_PENDING_LAUNCH_REQUEST_ID, 0L)
        val pendingTarget = savedInstanceState.getString(KEY_PENDING_LAUNCH_TARGET)
        if (pendingId > 0L && pendingTarget != null) {
            pendingLaunchRequest =
                AppLaunchRequest(
                    id = pendingId,
                    target = AppLaunchTarget.fromWireValue(pendingTarget),
                )
        }
    }

    private fun acceptLaunchIntent(intent: Intent?) {
        pendingLaunchRequest =
            when (val target = AppLaunchIntentContract.extractLaunchTarget(intent)) {
                AppLaunchTarget.REFLECTION -> {
                    AppLaunchRequest(id = ++nextLaunchRequestId, target = target)
                }

                AppLaunchTarget.JOURNAL -> {
                    null
                }
            }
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

    private companion object {
        const val KEY_NEXT_LAUNCH_REQUEST_ID = "seshat_next_launch_request_id"
        const val KEY_PENDING_LAUNCH_REQUEST_ID = "seshat_pending_launch_request_id"
        const val KEY_PENDING_LAUNCH_TARGET = "seshat_pending_launch_target"
    }
}

@Composable
internal fun SeshatAuthenticatedRoot(
    activity: Activity,
    container: SeshatContainer,
    launchRequest: AppLaunchRequest? = null,
    onConsumeLaunchRequest: (Long) -> Unit = {},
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
                        container.authController.attemptAutoSignIn(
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
    var lastDiscardedLaunchRequestId by rememberSaveable { mutableLongStateOf(0L) }
    val activeLaunchRequest = launchRequest?.takeUnless { it.id == lastDiscardedLaunchRequestId }
    val isReadySignedOut = account == null && hasAttemptedAutoSignIn && !isCleaningSignedOutSession

    if (activeLaunchRequest != null && isReadySignedOut) {
        SideEffect {
            lastDiscardedLaunchRequestId = activeLaunchRequest.id
            onConsumeLaunchRequest(activeLaunchRequest.id)
        }
    }

    when {
        isCleaningSignedOutSession || (account == null && !hasAttemptedAutoSignIn) -> {
            AuthCheckingScreen()
        }

        account == null -> {
            SeshatUnauthenticatedRoot(activity, container)
        }

        else -> {
            SeshatSignedInRoot(
                activity = activity,
                container = container,
                userId = account.uid,
                launchRequest = activeLaunchRequest,
                onConsumeLaunchRequest = onConsumeLaunchRequest,
            )
        }
    }
}

@Composable
private fun SeshatUnauthenticatedRoot(
    activity: Activity,
    container: SeshatContainer,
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
                    container.authController.signInInteractively(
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
    launchRequest: AppLaunchRequest?,
    onConsumeLaunchRequest: (Long) -> Unit,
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
                    )
                },
                accountDeletionState = accountDeletionState,
                onDeleteAccount = {
                    launchAccountDeletion(
                        activity = activity,
                        container = container,
                        userScope = userScope,
                    )
                },
                onDismissDeleteAccountError = userScope::dismissAccountDeletionError,
                launchRequest = launchRequest,
                onConsumeLaunchRequest = onConsumeLaunchRequest,
            )
        }
    }
}

private fun launchSignOut(
    activity: Activity,
    container: SeshatContainer,
    userScope: SeshatContainer.UserSessionScope,
) {
    if (!userScope.isSigningOut.compareAndSet(false, true)) return
    val appContext = activity.applicationContext
    userScope.sessionCoroutineScope.launch {
        try {
            container.authController.signOut(
                context = appContext,
                suppressionStore = container.silentSignInSuppressionStore,
            )
        } finally {
            if (container.authSessionRepository.currentAccount() != null) {
                userScope.isSigningOut.set(false)
            }
        }
    }
}

private fun launchAccountDeletion(
    activity: Activity,
    container: SeshatContainer,
    userScope: SeshatContainer.UserSessionScope,
) {
    if (!userScope.isSigningOut.compareAndSet(false, true)) return
    userScope.updateAccountDeletionState(AccountDeletionUiState(isDeleting = true))
    userScope.sessionCoroutineScope.launch {
        val outcome =
            try {
                container.authController.deleteAccount(
                    activity = activity,
                    taskRepository = userScope.taskRepository,
                    isOffline = container.connectivityRepository::isCurrentlyOffline,
                    suppressionStore = container.silentSignInSuppressionStore,
                    onAccountDeleted = container::markAccountDeleted,
                )
            } finally {
                if (container.authSessionRepository.currentAccount() != null) {
                    userScope.isSigningOut.set(false)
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
