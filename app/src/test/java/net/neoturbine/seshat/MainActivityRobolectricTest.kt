package net.neoturbine.seshat

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import net.neoturbine.seshat.app.AccountDeletionOutcome
import net.neoturbine.seshat.app.AppLaunchIntentContract
import net.neoturbine.seshat.app.AuthRootState
import net.neoturbine.seshat.app.SeshatApplication
import net.neoturbine.seshat.app.SignInOutcome
import net.neoturbine.seshat.domain.model.CrashDiagnosticsDecision
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.testutil.FakeAuthSessionRepository
import net.neoturbine.seshat.testutil.FakeDiagnosticsConsentRepository
import net.neoturbine.seshat.testutil.FakeGoogleCredentialAuthController
import net.neoturbine.seshat.testutil.FakeJournalPreferencesRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.createTestSeshatContainer
import net.neoturbine.seshat.testutil.testTask
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class MainActivityRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `MainActivity persists launch request counter across recreation so warm reflection taps get fresh ids`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val authFlow = MutableStateFlow<UserAccount?>(null)
        val autoSignInGate = CompletableDeferred<Boolean>()
        val originalContainer = app.container
        app.container =
            createTestSeshatContainer(
                context = app,
                authController =
                    FakeGoogleCredentialAuthController(
                        onAttemptAutoSignIn = { autoSignInGate.await() },
                    ),
                authSessionRepository = FakeAuthSessionRepository(accountFlow = authFlow),
                preferencesRepository =
                    FakeJournalPreferencesRepository(DisplayPreferences(themePreference = ThemePreference.LIGHT)),
            )

        var controller: ActivityController<MainActivity>? = null
        try {
            val reflectionIntent = AppLaunchIntentContract.createLaunchIntent(app, openReflection = true)
            val activityController = Robolectric.buildActivity(MainActivity::class.java, reflectionIntent).setup()
            controller = activityController
            assertEquals(1L, activityController.get().nextLaunchRequestId)
            assertEquals(1L, activityController.get().pendingReflectionLaunchId)

            // Recreating before consumption preserves the unconsumed cold-start request
            activityController.recreate()
            assertEquals(1L, activityController.get().pendingReflectionLaunchId)
            assertEquals(1L, activityController.get().nextLaunchRequestId)

            // Consuming request 1L clears pendingReflectionLaunchId; recreating keeps it null and counter at 1L
            activityController.get().consumeReflectionLaunch(1L)
            assertNull(activityController.get().pendingReflectionLaunchId)
            activityController.recreate()
            assertNull(activityController.get().pendingReflectionLaunchId)
            assertEquals(1L, activityController.get().nextLaunchRequestId)

            // Warm reflection widget tap after recreation must receive a strictly newer request id (> 1L)
            activityController.newIntent(reflectionIntent)
            assertEquals(2L, activityController.get().pendingReflectionLaunchId)

            // Subsequent normal Journal launch clears any pending reflection request
            val journalIntent = AppLaunchIntentContract.createLaunchIntent(app, openReflection = false)
            activityController.newIntent(journalIntent)
            assertNull(activityController.get().pendingReflectionLaunchId)
        } finally {
            autoSignInGate.complete(false)
            controller?.destroy()
            app.container = originalContainer
        }
    }

    @Test
    fun `MainActivity stays on AuthCheckingScreen across recreation while sign-out cleanup is in flight`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val alice = UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com")
        val authFlow = MutableStateFlow<UserAccount?>(alice)
        val cleanupGate = CompletableDeferred<Unit>()
        val originalContainer = app.container
        app.container =
            createTestSeshatContainer(
                context = app,
                authSessionRepository = FakeAuthSessionRepository(accountFlow = authFlow),
                preferencesRepository =
                    FakeJournalPreferencesRepository(DisplayPreferences(themePreference = ThemePreference.LIGHT)),
                diagnosticsConsentRepository =
                    FakeDiagnosticsConsentRepository(DiagnosticsConsentState(hasCompletedOnboarding = true)),
                onClearFirestorePersistence = { cleanupGate.await() },
            )

        var controller: ActivityController<MainActivity>? = null
        var collectorJob: Job? = null
        try {
            val recordedStates = mutableListOf<AuthRootState>()
            collectorJob =
                CoroutineScope(Dispatchers.Unconfined).launch {
                    app.container.authSessionCoordinator.authRootState
                        .collect { recordedStates += it }
                }
            val activityController = Robolectric.buildActivity(MainActivity::class.java).setup()
            controller = activityController
            assertEquals(AuthRootState.SignedIn(alice), app.container.authSessionCoordinator.authRootState.value)

            authFlow.value = null
            ShadowLooper.idleMainLooper()
            assertEquals(AuthRootState.Checking, app.container.authSessionCoordinator.authRootState.value)

            activityController.recreate()
            ShadowLooper.idleMainLooper()
            assertEquals(AuthRootState.Checking, app.container.authSessionCoordinator.authRootState.value)
            assertEquals(listOf(AuthRootState.SignedIn(alice), AuthRootState.Checking), recordedStates)

            cleanupGate.complete(Unit)
            ShadowLooper.idleMainLooper()
            assertEquals(AuthRootState.Unauthenticated, app.container.authSessionCoordinator.authRootState.value)
            assertEquals(
                listOf(AuthRootState.SignedIn(alice), AuthRootState.Checking, AuthRootState.Unauthenticated),
                recordedStates,
            )
        } finally {
            collectorJob?.cancel()
            controller?.destroy()
            cleanupGate.complete(Unit)
            app.container = originalContainer
        }
    }

    @Test
    fun `SeshatUnauthenticatedRoot walks onboarding toggles diagnostics handles back navigation and sign-in errors`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val consentRepo = FakeDiagnosticsConsentRepository()
        val outcomes = ArrayDeque(listOf(SignInOutcome.FAILED, SignInOutcome.MISSING_CONFIG))
        val container =
            createTestSeshatContainer(
                context = app,
                authController =
                    FakeGoogleCredentialAuthController(
                        onSignInInteractively = { outcomes.removeFirstOrNull() ?: SignInOutcome.CANCELLED },
                    ),
                diagnosticsConsentRepository = consentRepo,
            )

        composeTestRule.setContent {
            val consent by consentRepo.consentState.collectAsStateWithLifecycle()
            SeshatTheme {
                SeshatUnauthenticatedRoot(
                    activity = composeTestRule.activity,
                    container = container,
                    consentState = consent,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Step 1 (Welcome) -> Step 2 (Diagnostics)
        composeTestRule.onNodeWithTag("onboarding_welcome_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_welcome_continue_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Step 2: opt in, advance to Sign In, go back, opt out, advance again
        composeTestRule.onNodeWithTag("onboarding_diagnostics_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_toggle_row").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_continue_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(CrashDiagnosticsDecision.OPTED_IN, consentRepo.consentState.value.decision)
        assertTrue(consentRepo.consentState.value.hasCompletedOnboarding)
        assertEquals(listOf(true), consentRepo.optInChanges)

        composeTestRule.onNodeWithTag("auth_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_back_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_toggle_row").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_continue_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(CrashDiagnosticsDecision.OPTED_OUT, consentRepo.consentState.value.decision)
        assertEquals(listOf(true, false), consentRepo.optInChanges)
        composeTestRule.onNodeWithTag("auth_screen").assertIsDisplayed()

        // Sign-in error banners surface for FAILED and MISSING_CONFIG and dismiss cleanly
        composeTestRule.onNodeWithTag("auth_google_sign_in_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(app.getString(R.string.auth_error_generic)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Dismiss").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_error_banner").assertDoesNotExist()

        composeTestRule.onNodeWithTag("auth_google_sign_in_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(app.getString(R.string.auth_error_missing_config)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Dismiss").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_error_banner").assertDoesNotExist()

        // Account-deleted status banner displays and dismisses cleanly
        container.authSessionCoordinator.markAccountDeleted()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_status_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_status_dismiss_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_status_banner").assertDoesNotExist()
    }

    @Test
    fun `SeshatAuthenticatedRoot preserves launch request while Checking and discards when Unauthenticated`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val alice = UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com")
        val authFlow = MutableStateFlow<UserAccount?>(null)
        val autoSignInGate = CompletableDeferred<Boolean>()
        val cleanupGate = CompletableDeferred<Unit>()
        val handledIds = mutableListOf<Long>()
        var pendingLaunchId by mutableStateOf<Long?>(42L)
        val container =
            createTestSeshatContainer(
                context = app,
                authController =
                    FakeGoogleCredentialAuthController(
                        onAttemptAutoSignIn = { autoSignInGate.await() },
                        onSignInInteractively = {
                            authFlow.value = alice
                            SignInOutcome.SUCCESS
                        },
                    ),
                authSessionRepository = FakeAuthSessionRepository(accountFlow = authFlow),
                preferencesRepository =
                    FakeJournalPreferencesRepository(
                        DisplayPreferences(themePreference = ThemePreference.LIGHT, dynamicColor = false),
                    ),
                diagnosticsConsentRepository =
                    FakeDiagnosticsConsentRepository(DiagnosticsConsentState(hasCompletedOnboarding = true)),
                taskRepositoryFactory = {
                    FakeTaskRepository(
                        initialMonth = YearMonth.of(2026, 11),
                        initialTasks = listOf(priorDayTask()),
                    )
                },
                onClearFirestorePersistence = { cleanupGate.await() },
            )

        try {
            composeTestRule.mainClock.autoAdvance = false
            composeTestRule.setContent {
                SeshatTheme(darkTheme = false, dynamicColor = false) {
                    SeshatAuthenticatedRoot(
                        activity = composeTestRule.activity,
                        container = container,
                        pendingReflectionLaunchId = pendingLaunchId,
                        onConsumeReflectionLaunch = { handledId ->
                            handledIds += handledId
                            if (pendingLaunchId == handledId) {
                                pendingLaunchId = null
                            }
                        },
                    )
                }
            }

            // While Checking during initial auto sign-in, the pending request is preserved
            composeTestRule.mainClock.advanceTimeBy(100L)
            composeTestRule.onNodeWithTag("auth_checking_screen").assertIsDisplayed()
            assertEquals(emptyList<Long>(), handledIds)

            // Transitioning to Unauthenticated discards the request so later sign-in lands on Journal
            autoSignInGate.complete(false)
            composeTestRule.mainClock.autoAdvance = true
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("auth_screen").assertIsDisplayed()
            composeTestRule.onNodeWithTag("auth_back_button").assertDoesNotExist()
            assertEquals(listOf(42L), handledIds)

            composeTestRule.onNodeWithTag("auth_google_sign_in_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()

            // A fresh request arriving while Checking during sign-out cleanup stays preserved and routes on sign-in
            composeTestRule.mainClock.autoAdvance = false
            composeTestRule.runOnUiThread {
                authFlow.value = null
                pendingLaunchId = 8L
            }
            composeTestRule.mainClock.advanceTimeBy(100L)
            composeTestRule.onNodeWithTag("auth_checking_screen").assertIsDisplayed()
            assertEquals(listOf(42L), handledIds)

            composeTestRule.runOnUiThread {
                authFlow.value = alice
            }
            cleanupGate.complete(Unit)
            composeTestRule.mainClock.autoAdvance = true
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
            assertEquals(listOf(42L, 8L), handledIds)
        } finally {
            autoSignInGate.complete(false)
            cleanupGate.complete(Unit)
        }
    }

    @Test
    fun `SeshatAuthenticatedRoot completes onboarding for signed-in users without enabling diagnostics`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val alice = UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com")
        val authFlow = MutableStateFlow<UserAccount?>(alice)
        val consentRepo = FakeDiagnosticsConsentRepository(DiagnosticsConsentState())
        val container =
            createTestSeshatContainer(
                context = app,
                authSessionRepository = FakeAuthSessionRepository(accountFlow = authFlow),
                preferencesRepository =
                    FakeJournalPreferencesRepository(DisplayPreferences(themePreference = ThemePreference.LIGHT)),
                diagnosticsConsentRepository = consentRepo,
            )

        composeTestRule.setContent {
            SeshatTheme(darkTheme = false, dynamicColor = false) {
                SeshatAuthenticatedRoot(
                    activity = composeTestRule.activity,
                    container = container,
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        assertEquals(CrashDiagnosticsDecision.UNDECIDED, consentRepo.consentState.value.decision)
        assertFalse(consentRepo.consentState.value.isEnabled)
        assertTrue(consentRepo.consentState.value.hasCompletedOnboarding)

        // Later sign-out lands directly on AuthScreen instead of replaying Welcome/Diagnostics
        composeTestRule.runOnUiThread {
            authFlow.value = null
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_welcome_screen").assertDoesNotExist()
        assertFalse(consentRepo.consentState.value.isEnabled)
    }

    @Test
    fun `SeshatAuthenticatedRoot reflects live account deletion errors in SettingsDestination`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val alice = UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com")
        val authFlow = MutableStateFlow<UserAccount?>(alice)
        val container =
            createTestSeshatContainer(
                context = app,
                ioDispatcher = Dispatchers.Unconfined,
                authController =
                    FakeGoogleCredentialAuthController(
                        onDeleteAccount = { AccountDeletionOutcome.OFFLINE },
                    ),
                authSessionRepository = FakeAuthSessionRepository(accountFlow = authFlow),
                preferencesRepository =
                    FakeJournalPreferencesRepository(DisplayPreferences(themePreference = ThemePreference.LIGHT)),
                diagnosticsConsentRepository =
                    FakeDiagnosticsConsentRepository(DiagnosticsConsentState(hasCompletedOnboarding = true)),
            )

        composeTestRule.setContent {
            SeshatTheme(darkTheme = false, dynamicColor = false) {
                SeshatAuthenticatedRoot(
                    activity = composeTestRule.activity,
                    container = container,
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_durability")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_delete_account_error_dialog").assertIsDisplayed()
        composeTestRule
            .onNodeWithText(app.getString(R.string.settings_delete_account_error_offline))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_delete_account_error_dismiss_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_error_dialog").assertDoesNotExist()
    }

    private fun priorDayTask(): Task =
        testTask(id = "nov-1", title = "Prior day task", loggedDate = LocalDate.of(2026, 11, 12))
}
