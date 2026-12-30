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
import net.neoturbine.seshat.app.AppLaunchIntentContract
import net.neoturbine.seshat.app.AuthRootState
import net.neoturbine.seshat.app.SeshatApplication
import net.neoturbine.seshat.app.SeshatContainer
import net.neoturbine.seshat.app.SignInOutcome
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.SeshatApp
import net.neoturbine.seshat.presentation.screens.AuthCheckingScreen
import net.neoturbine.seshat.presentation.screens.AuthScreen
import net.neoturbine.seshat.presentation.screens.OnboardingCrashDiagnosticsScreen
import net.neoturbine.seshat.presentation.screens.OnboardingWelcomeScreen
import net.neoturbine.seshat.presentation.settings.AccountManagementActions
import net.neoturbine.seshat.ui.theme.SeshatTheme

class MainActivity : ComponentActivity() {
    internal var nextLaunchRequestId: Long = 0L
        private set
    internal var pendingReflectionLaunchId by mutableStateOf<Long?>(null)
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
        var consentState by mutableStateOf<DiagnosticsConsentState?>(null)
        splashScreen.setKeepOnScreenCondition { displayPreferences == null || consentState == null }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    container.preferencesRepository.observeDisplayPreferences().collect { prefs ->
                        displayPreferences = prefs
                    }
                }
                launch {
                    container.diagnosticsConsentRepository.observeConsentState().collect { consent ->
                        consentState = consent
                    }
                }
            }
        }

        setContent {
            val loadedPreferences = displayPreferences ?: return@setContent
            val loadedConsent = consentState ?: return@setContent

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
                    initialConsentState = loadedConsent,
                    pendingReflectionLaunchId = pendingReflectionLaunchId,
                    onConsumeReflectionLaunch = ::consumeReflectionLaunch,
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_NEXT_LAUNCH_REQUEST_ID, nextLaunchRequestId)
        pendingReflectionLaunchId?.let { id ->
            outState.putLong(KEY_PENDING_REFLECTION_LAUNCH_ID, id)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptLaunchIntent(intent)
    }

    internal fun consumeReflectionLaunch(handledId: Long) {
        if (pendingReflectionLaunchId == handledId) {
            pendingReflectionLaunchId = null
        }
    }

    private fun restoreLaunchRequestState(savedInstanceState: Bundle) {
        nextLaunchRequestId = savedInstanceState.getLong(KEY_NEXT_LAUNCH_REQUEST_ID, 0L)
        val pendingId = savedInstanceState.getLong(KEY_PENDING_REFLECTION_LAUNCH_ID, 0L)
        if (pendingId > 0L) {
            pendingReflectionLaunchId = pendingId
        }
    }

    private fun acceptLaunchIntent(intent: Intent?) {
        pendingReflectionLaunchId =
            if (AppLaunchIntentContract.isReflectionLaunch(intent)) {
                ++nextLaunchRequestId
            } else {
                null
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
        const val KEY_PENDING_REFLECTION_LAUNCH_ID = "seshat_pending_reflection_launch_id"
    }
}

private enum class OnboardingStep {
    WELCOME,
    CRASH_DIAGNOSTICS,
    SIGN_IN,
}

@Composable
internal fun SeshatAuthenticatedRoot(
    activity: Activity,
    container: SeshatContainer,
    initialConsentState: DiagnosticsConsentState? = null,
    pendingReflectionLaunchId: Long? = null,
    onConsumeReflectionLaunch: (Long) -> Unit = {},
) {
    val authCoordinator = container.authSessionCoordinator
    val consentState by container.diagnosticsConsentRepository
        .observeConsentState()
        .collectAsStateWithLifecycle(initialValue = initialConsentState)
    val authState by authCoordinator.authRootState.collectAsStateWithLifecycle()

    LaunchedEffect(authCoordinator, activity) {
        authCoordinator.attemptAutoSignInIfNeeded(activity)
    }

    if (pendingReflectionLaunchId != null && authState is AuthRootState.Unauthenticated) {
        SideEffect {
            onConsumeReflectionLaunch(pendingReflectionLaunchId)
        }
    }

    val loadedConsent = consentState
    when (val state = authState) {
        AuthRootState.Checking -> {
            AuthCheckingScreen()
        }

        AuthRootState.Unauthenticated -> {
            if (loadedConsent == null) {
                AuthCheckingScreen()
            } else {
                SeshatUnauthenticatedRoot(
                    activity = activity,
                    container = container,
                    consentState = loadedConsent,
                )
            }
        }

        is AuthRootState.SignedIn -> {
            if (loadedConsent != null && !loadedConsent.hasCompletedOnboarding) {
                LaunchedEffect(state.account.uid) {
                    container.diagnosticsConsentRepository.markOnboardingCompleted()
                }
            }
            SeshatSignedInRoot(
                activity = activity,
                container = container,
                userId = state.account.uid,
                pendingReflectionLaunchId = pendingReflectionLaunchId,
                onConsumeReflectionLaunch = onConsumeReflectionLaunch,
            )
        }
    }
}

@Composable
internal fun SeshatUnauthenticatedRoot(
    activity: Activity,
    container: SeshatContainer,
    consentState: DiagnosticsConsentState,
) {
    val authCoordinator = container.authSessionCoordinator
    val coroutineScope = rememberCoroutineScope()
    val showAccountDeletedBanner by authCoordinator.accountDeletedConfirmation.collectAsStateWithLifecycle()
    var step by rememberSaveable {
        mutableStateOf(
            if (consentState.hasCompletedOnboarding || showAccountDeletedBanner) {
                OnboardingStep.SIGN_IN
            } else {
                OnboardingStep.WELCOME
            },
        )
    }
    var canNavigateBackFromSignIn by rememberSaveable { mutableStateOf(false) }
    var isSavingDiagnosticsChoice by remember { mutableStateOf(false) }

    when (step) {
        OnboardingStep.WELCOME -> {
            OnboardingWelcomeScreen(
                onContinue = { step = OnboardingStep.CRASH_DIAGNOSTICS },
            )
        }

        OnboardingStep.CRASH_DIAGNOSTICS -> {
            OnboardingCrashDiagnosticsScreen(
                initialOptIn = consentState.isEnabled,
                isSaving = isSavingDiagnosticsChoice,
                onContinue = { optIn ->
                    if (!isSavingDiagnosticsChoice) {
                        isSavingDiagnosticsChoice = true
                        coroutineScope.launch {
                            try {
                                container.diagnosticsConsentRepository.completeOnboarding(
                                    crashDiagnosticsOptIn = optIn,
                                )
                                canNavigateBackFromSignIn = true
                                step = OnboardingStep.SIGN_IN
                            } finally {
                                isSavingDiagnosticsChoice = false
                            }
                        }
                    }
                },
                onBack = { step = OnboardingStep.WELCOME },
            )
        }

        OnboardingStep.SIGN_IN -> {
            SeshatSignInStep(
                activity = activity,
                container = container,
                showAccountDeletedBanner = showAccountDeletedBanner,
                onNavigateBack =
                    if (canNavigateBackFromSignIn) {
                        { step = OnboardingStep.CRASH_DIAGNOSTICS }
                    } else {
                        null
                    },
            )
        }
    }
}

@Composable
private fun SeshatSignInStep(
    activity: Activity,
    container: SeshatContainer,
    showAccountDeletedBanner: Boolean,
    onNavigateBack: (() -> Unit)?,
) {
    val authCoordinator = container.authSessionCoordinator
    val coroutineScope = rememberCoroutineScope()
    val statusMessage =
        if (showAccountDeletedBanner) {
            stringResource(R.string.auth_account_deleted_confirmation)
        } else {
            null
        }
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<SignInOutcome?>(null) }
    val authErrorMessage =
        when (signInError) {
            SignInOutcome.MISSING_CONFIG -> stringResource(R.string.auth_error_missing_config)

            SignInOutcome.FAILED -> stringResource(R.string.auth_error_generic)

            SignInOutcome.SUCCESS,
            SignInOutcome.CANCELLED,
            null,
            -> null
        }

    AuthScreen(
        isLoading = isSigningIn,
        errorMessage = authErrorMessage,
        statusMessage = statusMessage,
        onContinueWithGoogle = {
            if (!isSigningIn) {
                isSigningIn = true
                signInError = null
                coroutineScope.launch {
                    val outcome = authCoordinator.signInInteractively(activity = activity)
                    isSigningIn = false
                    signInError =
                        when (outcome) {
                            SignInOutcome.MISSING_CONFIG,
                            SignInOutcome.FAILED,
                            -> outcome

                            SignInOutcome.SUCCESS,
                            SignInOutcome.CANCELLED,
                            -> null
                        }
                }
            }
        },
        onDismissError = { signInError = null },
        onDismissStatus = authCoordinator::dismissAccountDeletedConfirmation,
        onNavigateBack = onNavigateBack,
    )
}

@Composable
private fun SeshatSignedInRoot(
    activity: Activity,
    container: SeshatContainer,
    userId: String,
    pendingReflectionLaunchId: Long?,
    onConsumeReflectionLaunch: (Long) -> Unit,
) {
    val authCoordinator = container.authSessionCoordinator
    // Keep authenticated ViewModels and Firestore listeners scoped to this user.
    key(userId) {
        val activeSession = remember(userId) { container.activeSession(userId) }
        val userScope = activeSession.scope
        val accountDeletionState by authCoordinator.accountDeletionState.collectAsStateWithLifecycle()
        val sessionViewModelStoreOwner =
            remember(activeSession, activity) {
                object :
                    ViewModelStoreOwner by activeSession,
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
                accountManagement =
                    AccountManagementActions(
                        deletionState = accountDeletionState,
                        onSignOut = authCoordinator::signOut,
                        onDeleteAccount = {
                            authCoordinator.deleteAccount(
                                activity = activity,
                                userId = userScope.userId,
                            )
                        },
                        onDismissDeleteAccountError = authCoordinator::dismissAccountDeletionError,
                    ),
                openSourceLicensesRepository = container.openSourceLicensesRepository,
                pendingReflectionLaunchId = pendingReflectionLaunchId,
                onConsumeReflectionLaunch = onConsumeReflectionLaunch,
            )
        }
    }
}
