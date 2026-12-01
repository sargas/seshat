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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.neoturbine.seshat.app.GoogleCredentialAuthController
import net.neoturbine.seshat.app.SeshatApplication
import net.neoturbine.seshat.app.SeshatContainer
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.SeshatApp
import net.neoturbine.seshat.presentation.screens.AuthCheckingScreen
import net.neoturbine.seshat.presentation.screens.AuthScreen
import net.neoturbine.seshat.ui.theme.SeshatTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as SeshatApplication).container
        var preferencesLoaded = false
        installPreferencesPreDrawGate { preferencesLoaded }

        setContent {
            val displayPreferences by container.preferencesRepository
                .observeDisplayPreferences()
                .collectAsStateWithLifecycle(initialValue = null)

            val loadedPreferences = displayPreferences ?: return@setContent
            SideEffect {
                if (!preferencesLoaded) {
                    preferencesLoaded = true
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
                )
            }
        }
    }

    // Hold the first frame on the native launch screen until DataStore emits the saved
    // DisplayPreferences so explicit Dark or Light mode never flashes on cold start.
    private fun installPreferencesPreDrawGate(isLoaded: () -> Boolean) {
        val contentView = findViewById<View>(android.R.id.content)
        contentView.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean =
                    if (isLoaded()) {
                        contentView.viewTreeObserver.removeOnPreDrawListener(this)
                        true
                    } else {
                        false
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
}

@Composable
private fun SeshatAuthenticatedRoot(
    activity: Activity,
    container: SeshatContainer,
) {
    val signedInAccount by container.authSessionRepository
        .observeSignedInAccount()
        .collectAsStateWithLifecycle(
            initialValue = container.authSessionRepository.currentAccount(),
        )

    val coroutineScope = rememberCoroutineScope()
    var hasAttemptedAutoSignIn by remember { mutableStateOf(signedInAccount != null) }
    var isSigningIn by remember { mutableStateOf(false) }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (signedInAccount == null) {
            try {
                GoogleCredentialAuthController.attemptAutoSignIn(activity)
            } finally {
                hasAttemptedAutoSignIn = true
            }
        } else {
            hasAttemptedAutoSignIn = true
        }
    }

    val account = signedInAccount
    when {
        account == null && !hasAttemptedAutoSignIn -> {
            AuthCheckingScreen()
        }

        account == null -> {
            AuthScreen(
                isLoading = isSigningIn,
                errorMessage = authErrorMessage,
                onContinueWithGoogle = {
                    if (!isSigningIn) {
                        isSigningIn = true
                        authErrorMessage = null
                        coroutineScope.launch {
                            GoogleCredentialAuthController.signInInteractively(
                                activity = activity,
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
            )
        }

        else -> {
            // Gate all Firestore listeners and ViewModels inside key(uid) so signing out
            // or switching Google accounts disposes old streams cleanly.
            key(account.uid) {
                val userScope =
                    remember(account.uid) {
                        container.userScope(account.uid)
                    }
                SeshatApp(
                    journalViewModelKey = userScope.userId,
                    journalViewModelFactory = userScope.journalViewModelFactory(),
                    monthlyReflectionViewModelFactory = userScope.monthlyReflectionViewModelFactory(),
                    archiveViewModelFactory = userScope.archiveViewModelFactory(),
                    settingsViewModelFactory = userScope.settingsViewModelFactory(),
                    onSignOut = {
                        authErrorMessage = null
                        coroutineScope.launch {
                            GoogleCredentialAuthController.signOut(activity)
                        }
                    },
                )
            }
        }
    }
}
