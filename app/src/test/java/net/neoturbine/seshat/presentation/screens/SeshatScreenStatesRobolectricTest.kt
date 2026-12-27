package net.neoturbine.seshat.presentation.screens

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionIntent
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionUiState
import net.neoturbine.seshat.presentation.rollover.RolloverDraftChoice
import net.neoturbine.seshat.presentation.rollover.RolloverError
import net.neoturbine.seshat.presentation.rollover.RolloverTriageItem
import net.neoturbine.seshat.presentation.settings.AccountDeletionError
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import net.neoturbine.seshat.presentation.settings.AccountManagementActions
import net.neoturbine.seshat.presentation.settings.JournalExportError
import net.neoturbine.seshat.presentation.settings.SettingsIntent
import net.neoturbine.seshat.presentation.settings.SettingsUiState
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class SeshatScreenStatesRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val sampleAccount =
        UserAccount(
            uid = "uid-screen-1",
            displayName = "Example User",
            email = "example@example.com",
        )

    @Test
    fun `settings screen sign-out cancel dismisses without signing out and confirm invokes callback`() {
        var signOutCount = 0
        var deleteCount = 0
        var exportRequestCount = 0
        var deletionError by mutableStateOf<AccountDeletionError?>(null)
        var exportError by mutableStateOf<JournalExportError?>(null)
        var dismissErrorCount = 0
        var dismissExportErrorCount = 0

        composeTestRule.setContent {
            SeshatTheme {
                SettingsScreen(
                    uiState =
                        SettingsUiState(
                            userAccount = sampleAccount,
                            isOffline = false,
                            exportError = exportError,
                        ),
                    onIntent = { intent ->
                        when (intent) {
                            SettingsIntent.RequestExportJournal -> {
                                exportRequestCount++
                            }

                            SettingsIntent.DismissExportError -> {
                                dismissExportErrorCount++
                                exportError = null
                            }

                            else -> {
                                Unit
                            }
                        }
                    },
                    onNavigateBack = {},
                    accountManagement =
                        AccountManagementActions(
                            deletionState = AccountDeletionUiState(error = deletionError),
                            onSignOut = { signOutCount++ },
                            onDeleteAccount = { deleteCount++ },
                            onDismissDeleteAccountError = {
                                dismissErrorCount++
                                deletionError = null
                            },
                        ),
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_durability")
        composeTestRule.waitForIdle()

        // Open sign-out dialog and cancel -> dialog closes without triggering sign-out
        composeTestRule.onNodeWithTag("settings_sign_out_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sign_out_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_sign_out_cancel_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sign_out_dialog").assertDoesNotExist()
        assertEquals(0, signOutCount)

        // Open sign-out dialog and confirm -> triggers sign-out callback
        composeTestRule.onNodeWithTag("settings_sign_out_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sign_out_confirm_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, signOutCount)

        // Open delete-account dialog and tap Export data first -> dismisses dialog and requests export
        composeTestRule.onNodeWithTag("settings_delete_account_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_delete_account_export_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_dialog").assertDoesNotExist()
        assertEquals(1, exportRequestCount)
        assertEquals(0, deleteCount)

        // Open delete-account dialog and cancel -> closes without calling onDeleteAccount
        composeTestRule.onNodeWithTag("settings_delete_account_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_delete_account_cancel_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_dialog").assertDoesNotExist()
        assertEquals(0, deleteCount)

        // Standalone Export button also requests export
        composeTestRule.onNodeWithTag("settings_export_data_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, exportRequestCount)

        // Export error dialogs render specific copy and dismiss cleanly
        composeTestRule.runOnUiThread { exportError = JournalExportError.WRITE_FAILED }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_export_error_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Could not save the exported file", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_export_error_dismiss_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissExportErrorCount)

        composeTestRule.runOnUiThread { exportError = JournalExportError.GENERIC }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("seshat-neoturbine.web.app/export", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_export_error_dismiss_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, dismissExportErrorCount)

        // OFFLINE and GENERIC account deletion errors render specific copy and dismiss cleanly
        composeTestRule.runOnUiThread { deletionError = AccountDeletionError.OFFLINE }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("You are offline. Reconnect to the internet and try again.").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_delete_account_error_dismiss_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissErrorCount)

        composeTestRule.runOnUiThread { deletionError = AccountDeletionError.GENERIC }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Something went wrong", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_delete_account_error_dismiss_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, dismissErrorCount)
    }

    @Test
    fun `onboarding screens handle continue back toggle and privacy policy actions`() {
        var welcomeContinueCount = 0
        val diagnosticChoices = mutableListOf<Boolean>()
        var diagnosticBackCount = 0
        val openedUrls = mutableListOf<String>()
        var showDiagnostics by mutableStateOf(false)

        composeTestRule.setContent {
            SeshatTheme {
                if (!showDiagnostics) {
                    OnboardingWelcomeScreen(
                        onContinue = {
                            welcomeContinueCount++
                            showDiagnostics = true
                        },
                    )
                } else {
                    OnboardingCrashDiagnosticsScreen(
                        initialOptIn = false,
                        onContinue = { diagnosticChoices += it },
                        onBack = { diagnosticBackCount++ },
                        onOpenExternalUrl = { openedUrls += it },
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("onboarding_welcome_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_welcome_continue_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, welcomeContinueCount)

        // Default is off -> Continue passes false
        composeTestRule.onNodeWithTag("onboarding_diagnostics_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_continue_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(false), diagnosticChoices)

        // Toggle on -> Continue passes true
        composeTestRule.onNodeWithTag("onboarding_diagnostics_toggle_row").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_continue_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(false, true), diagnosticChoices)

        // Privacy Policy link and Back button invoke callbacks
        composeTestRule.onNodeWithTag("onboarding_diagnostics_privacy_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_back_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf("https://seshat-neoturbine.web.app/privacy"), openedUrls)
        assertEquals(1, diagnosticBackCount)
    }

    @Test
    fun `settings screen privacy toggle dispatches SetCrashDiagnosticsEnabled intent`() {
        val toggledValues = mutableListOf<Boolean>()
        var enabled by mutableStateOf(false)

        composeTestRule.setContent {
            SeshatTheme {
                SettingsScreen(
                    uiState =
                        SettingsUiState(
                            crashDiagnosticsEnabled = enabled,
                            userAccount = sampleAccount,
                        ),
                    onIntent = { intent ->
                        if (intent is SettingsIntent.SetCrashDiagnosticsEnabled) {
                            toggledValues += intent.enabled
                            enabled = intent.enabled
                        }
                    },
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_privacy")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_crash_diagnostics_row").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_crash_diagnostics_row").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(true, false), toggledValues)
    }

    @Test
    fun `auth screen renders error banner dismissal loading CTA state and continue click`() {
        var isLoading by mutableStateOf(false)
        var errorMessage by mutableStateOf<String?>("Could not sign in with Google. Please try again.")
        var continueClicks = 0
        var dismissClicks = 0

        composeTestRule.setContent {
            SeshatTheme {
                AuthScreen(
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    onContinueWithGoogle = { continueClicks++ },
                    onDismissError = {
                        dismissClicks++
                        errorMessage = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()

        // Error banner displays message and dismisses cleanly
        composeTestRule.onNodeWithTag("auth_error_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Could not sign in with Google. Please try again.").assertIsDisplayed()
        composeTestRule.onNodeWithText("Dismiss").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissClicks)
        composeTestRule.onNodeWithTag("auth_error_banner").assertDoesNotExist()

        // Idle CTA invokes onContinueWithGoogle
        composeTestRule.onNodeWithTag("auth_google_sign_in_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, continueClicks)

        // Loading state disables CTA and shows Signing in label
        composeTestRule.runOnUiThread { isLoading = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_google_sign_in_button").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Signing in…").assertIsDisplayed()
    }

    @Test
    fun `monthly reflection screen handles load error retry commit error all-clear not-needed and ON_STOP flush`() {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val today = LocalDate.of(2026, 12, 2)
        val sampleTask =
            Task(
                id = "t-1",
                title = "Finish November report",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 11, 12),
                activeMonth = nov,
                createdAt = Instant.parse("2026-11-12T10:00:00Z"),
            )

        val intents = mutableListOf<MonthlyReflectionIntent>()
        var backClicks = 0
        var uiState by mutableStateOf(
            MonthlyReflectionUiState(
                closingYearMonth = nov,
                targetYearMonth = dec,
                today = today,
                isLoading = false,
                error = RolloverError.LOAD_FAILED,
            ),
        )
        val testLifecycleOwner =
            object : LifecycleOwner {
                val registry = LifecycleRegistry(this)
                override val lifecycle: Lifecycle = registry
            }

        composeTestRule.runOnUiThread {
            testLifecycleOwner.registry.currentState = Lifecycle.State.RESUMED
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides testLifecycleOwner) {
                SeshatTheme {
                    MonthlyReflectionScreen(
                        uiState = uiState,
                        onIntent = { intents += it },
                        onNavigateBack = { backClicks++ },
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. LOAD_FAILED state hides commit bar and dispatches RetryLoad
        composeTestRule.onNodeWithTag("rollover_load_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_retry_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(MonthlyReflectionIntent.RetryLoad in intents)

        // 2. COMMIT_FAILED + NEW_TASKS_SYNCED banners dispatch DismissError, DismissSyncNotice, and CommitRollover
        composeTestRule.runOnUiThread {
            uiState =
                MonthlyReflectionUiState(
                    closingYearMonth = nov,
                    targetYearMonth = dec,
                    today = today,
                    isLoading = false,
                    items =
                        listOf(
                            RolloverTriageItem(task = sampleTask, selectedChoice = RolloverDraftChoice.MARK_DONE),
                        ),
                    error = RolloverError.COMMIT_FAILED,
                    hasNewSyncedTasks = true,
                )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_error_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_sync_notice_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_error_dismiss_button").performClick()
        composeTestRule.onNodeWithTag("rollover_sync_notice_dismiss_button").performClick()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()
        assertTrue(MonthlyReflectionIntent.DismissError in intents)
        assertTrue(MonthlyReflectionIntent.DismissSyncNotice in intents)
        assertTrue(MonthlyReflectionIntent.CommitRollover in intents)

        // 3. All-clear eligible state renders empty celebration and keeps commit enabled
        composeTestRule.runOnUiThread {
            uiState =
                MonthlyReflectionUiState(
                    closingYearMonth = nov,
                    targetYearMonth = dec,
                    today = today,
                    isLoading = false,
                    items = emptyList(),
                )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_all_clear_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()

        // 4. Not-needed state hides commit bar
        composeTestRule.runOnUiThread {
            uiState =
                MonthlyReflectionUiState(
                    closingYearMonth = dec,
                    targetYearMonth = dec,
                    today = today,
                    isLoading = false,
                    items = emptyList(),
                )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_not_needed_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertDoesNotExist()

        // 5. Back button, ON_PAUSE, and ON_STOP flush pending draft
        composeTestRule.onNodeWithTag("rollover_back_button").performClick()
        composeTestRule.runOnUiThread {
            testLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        composeTestRule.waitForIdle()
        assertEquals(1, backClicks)
        assertEquals(3, intents.count { it == MonthlyReflectionIntent.FlushDraft })
    }
}
