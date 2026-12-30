package net.neoturbine.seshat.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.flow.MutableStateFlow
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.domain.model.DailyLogSection
import net.neoturbine.seshat.domain.model.MonthFeed
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.presentation.archive.ArchiveMonthUiState
import net.neoturbine.seshat.presentation.journal.JournalUiState
import net.neoturbine.seshat.presentation.screens.ArchiveMonthScreen
import net.neoturbine.seshat.presentation.screens.AuthCheckingScreen
import net.neoturbine.seshat.presentation.screens.AuthScreen
import net.neoturbine.seshat.presentation.screens.DailyReflectionScreen
import net.neoturbine.seshat.presentation.screens.FeedScreen
import net.neoturbine.seshat.presentation.screens.SettingsScreen
import net.neoturbine.seshat.presentation.settings.AccountDeletionError
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import net.neoturbine.seshat.presentation.settings.AccountManagementActions
import net.neoturbine.seshat.presentation.settings.SettingsUiState
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.SeshatUiTestHarness
import net.neoturbine.seshat.testutil.testTask
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
class SeshatUiRobolectricTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setAppContent(
        harness: SeshatUiTestHarness,
        accountManagement: AccountManagementActions = AccountManagementActions(),
    ) {
        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    accountManagement = accountManagement,
                )
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `quick capture toggle done edit in bottom sheet and open daily reflection drill down`() {
        val harness = SeshatUiTestHarness()
        setAppContent(harness)

        // 1. Clean empty state on launch with three-mark triad emblem & no task count pill or banners
        composeTestRule.onNodeWithTag("feed_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("empty_state_brand_mark").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_open_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()

        // 2. Quick capture plain text
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput("Buy espresso beans")
        composeTestRule.onNodeWithTag("quick_capture_submit_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("task_title_task-1", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Buy espresso beans").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_open_count").assertDoesNotExist()

        // 3. Toggle done via bullet glyph -> updates row semantics to Completed without showing task counts
        composeTestRule.onNodeWithTag("task_glyph_task-1", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("task_row_task-1")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Completed"))
        composeTestRule.onNodeWithTag("feed_open_count").assertDoesNotExist()

        // 4. Tap row to edit title via bottom sheet
        composeTestRule.onNodeWithTag("task_row_task-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_title_input").performTextClearance()
        composeTestRule.onNodeWithTag("editor_title_input").performTextInput("Buy light-roast beans")
        composeTestRule.onNodeWithTag("editor_save_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Buy light-roast beans").assertIsDisplayed()

        // 5. Advance to the next day, open Daily Reflection via banner, and return via Back
        harness.advanceDays(1)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Buy light-roast beans").assertIsDisplayed()

        composeTestRule.onNodeWithTag("reflection_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `pre-rollover capture in new month appears in feed and stays out of rollover triage`() {
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = YearMonth.of(2026, 11),
                today = LocalDate.of(2026, 12, 2),
                initialTasks =
                    listOf(
                        testTask(
                            id = "nov-open-1",
                            title = "Old November task",
                            loggedDate = LocalDate.of(2026, 11, 18),
                        ),
                    ),
            )
        setAppContent(harness)

        // Capture a brand-new December task BEFORE running November rollover
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput("Buy winter gloves")
        composeTestRule.onNodeWithTag("quick_capture_submit_button").performClick()
        composeTestRule.waitForIdle()

        // Immediately visible in Feed alongside November's task
        composeTestRule.onNodeWithText("Buy winter gloves").assertIsDisplayed()
        composeTestRule.onNodeWithText("Old November task").performScrollTo().assertIsDisplayed()

        // Open Monthly Reflection -> only November's task needs triage, NOT the Dec 2 capture
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_card_nov-open-1").assertIsDisplayed()
        composeTestRule.onNodeWithText("Buy winter gloves").assertDoesNotExist()

        // Complete rollover marking November's task done
        composeTestRule.onNodeWithTag("rollover_choice_done_nov-open-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()

        // Back on December Feed -> Dec 2 capture remains cleanly in Daily Log (no Monthly Spread header)
        composeTestRule.onNodeWithTag("feed_month_header").assertTextContains("December 2026")
        composeTestRule.onNodeWithText("Buy winter gloves").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_monthly_spread_header").assertDoesNotExist()
    }

    @Test
    fun `guilt-free rollover banner checklist triage edit commit and read-only archive viewer`() {
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = YearMonth.of(2026, 11),
                today = LocalDate.of(2026, 12, 2),
                initialTasks =
                    listOf(
                        testTask(
                            id = "nov-open-1",
                            title = "Update LinkedIn",
                            loggedDate = LocalDate.of(2026, 11, 5),
                            targetDate = LocalDate.of(2026, 12, 18),
                        ),
                        testTask(
                            id = "nov-open-2",
                            title = "Schedule emissions test",
                            loggedDate = LocalDate.of(2026, 11, 14),
                            targetDate = LocalDate.of(2026, 11, 20),
                            createdAt = Instant.ofEpochMilli(200L),
                        ),
                    ),
            )
        setAppContent(harness)

        // 1. Guilt-free rollover banner appears naming only December; overflow menu omits Monthly Reflection
        composeTestRule.onNodeWithTag("rollover_banner").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("rollover_banner_title", useUnmergedTree = true)
            .assertTextContains("December is here")
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_monthly_reflection").assertDoesNotExist()
        composeTestRule.onNodeWithTag("menu_past_months_archive").assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_settings").assertIsDisplayed()

        // 2. Tap banner -> opens Monthly Reflection screen titled solely with December 2026
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_month_header").assertTextContains("December 2026")
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsNotEnabled()

        // 3. Edit & Carry first task (upcoming target date preserved by default); Mark Done second task
        composeTestRule.onNodeWithTag("rollover_choice_edit_nov-open-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_edit_input_nov-open-1").performTextClearance()
        composeTestRule
            .onNodeWithTag("rollover_edit_input_nov-open-1")
            .performTextInput("Draft 3 bullet points for current role")
        composeTestRule
            .onNodeWithTag("rollover_edit_target_date_button_nov-open-1")
            .performScrollTo()
            .assertTextContains("by Dec 18, 2026")
        composeTestRule
            .onNodeWithTag("rollover_edit_clear_date_button_nov-open-1")
            .performScrollTo()
            .assertIsDisplayed()

        // Briefly inspect second task Edit & Carry -> past Nov 20 date defaults to no target (no clear button)
        composeTestRule.onNodeWithTag("rollover_checklist").performScrollToKey("rollover_item_nov-open-2")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_choice_edit_nov-open-2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("rollover_edit_target_date_button_nov-open-2")
            .assertTextContains("Set target date")
        composeTestRule.onNodeWithTag("rollover_edit_clear_date_button_nov-open-2").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_choice_done_nov-open-2").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()

        // 4. Feed advances to December 2026 seeded with carried-over Monthly Spread item;
        //    Monthly Reflection also covered today's Daily Reflection so no daily banner pops up.
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_month_header").assertTextContains("December 2026")
        composeTestRule.onNodeWithTag("rollover_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("feed_monthly_spread_header").assertIsDisplayed()
        composeTestRule.onNodeWithText("Draft 3 bullet points for current role").assertIsDisplayed()

        // 5. Open single overflow menu -> Past Months Archive -> November 2026
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_monthly_reflection").assertDoesNotExist()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").performClick()
        composeTestRule.waitForIdle()

        // 6. Read-only archive shows original unedited wording with '>' glyph & completed 'x' glyph
        composeTestRule.onNodeWithTag("archive_month_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_detail_month_header").assertTextContains("November 2026")
        composeTestRule.onNodeWithText("Update LinkedIn", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_task_glyph_nov-open-1", useUnmergedTree = true).assertTextContains(">")
        composeTestRule.onNodeWithTag("archive_task_glyph_nov-open-2", useUnmergedTree = true).assertTextContains("x")
    }

    @Test
    fun `navigates to settings toggles theme and dynamic color and shows account sync card and offline state`() {
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = YearMonth.of(2026, 12),
                today = LocalDate.of(2026, 12, 4),
                initialTasks =
                    listOf(
                        testTask(
                            id = "nov-done-1",
                            title = "Archived task",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 11, 10),
                        ),
                        testTask(
                            id = "dec-open-1",
                            title = "Current task",
                            loggedDate = LocalDate.of(2026, 12, 4),
                            createdAt = Instant.ofEpochMilli(200L),
                        ),
                    ),
            )
        var signedOutTriggered = false
        setAppContent(harness, AccountManagementActions(onSignOut = { signedOutTriggered = true }))

        // Quiet offline pill is hidden while online, appears when offline
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertDoesNotExist()
        harness.isOffline.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertIsDisplayed()
        harness.isOffline.value = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertDoesNotExist()

        // 1. Open overflow menu -> Settings
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()

        // 2. Settings screen renders Appearance & Live Ink Preview
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_live_preview_card").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("settings_preview_palette_label", useUnmergedTree = true)
            .assertTextContains("Warm Paper & Ink")

        // 3. Switch Theme to Dark and enable Dynamic Color
        composeTestRule.onNodeWithTag("settings_theme_dark").performClick()
        composeTestRule.onNodeWithTag("settings_dynamic_color_row").performClick()
        composeTestRule.waitForIdle()

        assertEquals(ThemePreference.DARK, harness.displayPrefs.value.themePreference)
        assertTrue(harness.displayPrefs.value.dynamicColor)
        composeTestRule
            .onNodeWithTag("settings_preview_palette_label", useUnmergedTree = true)
            .assertTextContains("Material You")

        // 4. Scroll to Account & Sync section and verify signed-in Google account and sign-out dialog
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_durability")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_account_sync_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_account_name").assertTextContains("Example User")
        composeTestRule.onNodeWithTag("settings_account_email").assertTextContains("example@example.com")
        composeTestRule.onNodeWithTag("settings_sync_status_pill").assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_sign_out_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sign_out_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_sign_out_confirm_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(signedOutTriggered)

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_about")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_about_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_about_brand_mark").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_about_version").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_source_code_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_feedback_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_privacy_policy_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_terms_of_use_button").assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_attribution")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_open_source_licenses_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_about_inspiration").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_bullet_journal_link_button").assertIsDisplayed()

        // 5. Navigate back to Feed
        composeTestRule.onNodeWithTag("settings_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `welcome and session restore screens display three-mark brand emblem`() {
        var showWelcome by mutableStateOf(false)
        val openedUrls = mutableListOf<String>()
        composeTestRule.setContent {
            SeshatTheme {
                if (showWelcome) {
                    AuthScreen(
                        isLoading = false,
                        errorMessage = null,
                        onContinueWithGoogle = {},
                        onDismissError = {},
                        onOpenExternalUrl = { openedUrls += it },
                    )
                } else {
                    AuthCheckingScreen()
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_checking_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_checking_brand_mark").assertIsDisplayed()

        showWelcome = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_brand_mark").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_privacy_policy_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_terms_of_use_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_privacy_policy_button").performClick()
        composeTestRule.onNodeWithTag("auth_terms_of_use_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            listOf(
                "https://seshat-neoturbine.web.app/privacy",
                "https://seshat-neoturbine.web.app/terms",
            ),
            openedUrls,
        )
    }

    @Test
    fun `auth screen displays account deleted status banner and dismisses it on click`() {
        var statusMessage by mutableStateOf<String?>(
            "Your Seshat account and cloud journal have been permanently deleted.",
        )
        composeTestRule.setContent {
            SeshatTheme {
                AuthScreen(
                    isLoading = false,
                    errorMessage = null,
                    statusMessage = statusMessage,
                    onContinueWithGoogle = {},
                    onDismissError = {},
                    onDismissStatus = { statusMessage = null },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auth_status_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_status_dismiss_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auth_status_banner").assertDoesNotExist()
    }

    @Test
    fun `daily reflection banner opens reflection screen marks read returns to feed and supports undo`() {
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = YearMonth.of(2026, 11),
                today = LocalDate.of(2026, 11, 27),
                initialTasks = listOf(testTask(id = "nov-1", title = "Review quarterly budget")),
            )
        setAppContent(harness)

        // 1. Guilt-free banner appears without blocking quick capture or toggling done
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("daily_reflection_banner_title", useUnmergedTree = true)
            .assertTextContains("Time for your daily reflection")
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput("Water indoor plants")
        composeTestRule.onNodeWithTag("quick_capture_submit_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Water indoor plants").assertIsDisplayed()

        // 2. Tapping banner switches to Daily Reflection and exposes end-of-list completion button
        composeTestRule.onNodeWithTag("daily_reflection_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reflection_list").performScrollToKey("reflection_completion_footer")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").assertIsDisplayed()

        // 3. Marking reflection read returns to Feed, hides banner, and shows Undo snackbar
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()
        composeTestRule.onNodeWithText("Daily reflection complete").assertIsDisplayed()

        // 4. Pressing Undo restores both the banner on Feed and the completion footer on Reflection
        composeTestRule.onNodeWithText("Undo").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertIsDisplayed()

        composeTestRule.onNodeWithTag("daily_reflection_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_list").performScrollToKey("reflection_completion_footer")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").assertIsDisplayed()

        // 5. If another device marks today read while Daily Reflection is open, completion still stays actionable
        composeTestRule.runOnUiThread {
            harness.lastDailyReflectionDate.value = LocalDate.of(2026, 11, 27)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()
        composeTestRule.onNodeWithText("Daily reflection complete").assertIsDisplayed()
        composeTestRule.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test
    fun `pending monthly rollover shows rollover banner and suppresses daily reflection banner`() {
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = YearMonth.of(2026, 11),
                today = LocalDate.of(2026, 12, 2),
                initialTasks =
                    listOf(
                        testTask(
                            id = "nov-1",
                            title = "Finish November report",
                            loggedDate = LocalDate.of(2026, 11, 15),
                        ),
                    ),
            )
        setAppContent(harness)

        // Feed shows Monthly Rollover banner only, never Daily Reflection banner
        composeTestRule.onNodeWithTag("rollover_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()
    }

    @Test
    fun `same-day tasks do not show daily or monthly reflection banners until another day`() {
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = YearMonth.of(2026, 11),
                today = LocalDate.of(2026, 11, 27),
            )
        setAppContent(harness)

        // Adding a task today keeps both reflection banners hidden
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput("First journal entry")
        composeTestRule.onNodeWithTag("quick_capture_submit_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_banner").assertDoesNotExist()

        // Advancing to the next day surfaces the Daily Reflection banner
        harness.advanceDays(1)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_banner").assertDoesNotExist()
    }

    @Test
    fun `monthly reflection quietly saves draft updates banner to continue and auto-refreshes on sync conflict`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 12, 2),
                initialTasks =
                    listOf(
                        testTask(
                            id = "nov-open-1",
                            title = "Update portfolio",
                            loggedDate = LocalDate.of(2026, 11, 5),
                            targetDate = LocalDate.of(2026, 12, 18),
                        ),
                        testTask(
                            id = "nov-open-2",
                            title = "Pay water bill",
                            loggedDate = LocalDate.of(2026, 11, 14),
                            createdAt = Instant.ofEpochMilli(200L),
                        ),
                    ),
            )
        setAppContent(harness)

        // 1. Fresh rollover banner shows "Start Rollover"
        composeTestRule
            .onNodeWithTag("rollover_banner_action", useUnmergedTree = true)
            .assertTextContains("Start Rollover")
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()

        // 2. Edit first task, clear its upcoming target date, and navigate back without any dialog
        composeTestRule.onNodeWithTag("rollover_choice_edit_nov-open-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_edit_input_nov-open-1").performTextClearance()
        composeTestRule.onNodeWithTag("rollover_edit_input_nov-open-1").performTextInput("Publish updated case studies")
        composeTestRule.onNodeWithTag("rollover_edit_clear_date_button_nov-open-1").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_back_button").performClick()
        composeTestRule.waitForIdle()

        // 3. Feed immediately displays "Continue" on the rollover banner
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_banner_action", useUnmergedTree = true).assertTextContains("Continue")

        // 4. Re-open Monthly Reflection -> saved choice, edited title, and cleared target date are restored
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("rollover_edit_input_nov-open-1")
            .assertTextContains("Publish updated case studies")
        composeTestRule
            .onNodeWithTag("rollover_edit_target_date_button_nov-open-1")
            .performScrollTo()
            .assertTextContains("Set target date")
        composeTestRule.onNodeWithTag("rollover_edit_clear_date_button_nov-open-1").assertDoesNotExist()

        // 5. Decide second task so commit becomes enabled
        composeTestRule.onNodeWithTag("rollover_checklist").performScrollToKey("rollover_item_nov-open-2")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_choice_done_nov-open-2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()

        // 6. Another device syncs an open prior-month task right before commit
        val syncedTask =
            testTask(
                id = "nov-synced-3",
                title = "Mail passport renewal",
                createdAt = Instant.ofEpochMilli(300L),
            )
        harness.taskRepository.store.value = harness.taskRepository.store.value + (syncedTask.id to syncedTask)

        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()

        // 7. Auto-refreshes queue with calm notice, keeps prior choices, and adds the new undecided task
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_sync_notice_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsNotEnabled()

        composeTestRule.onNodeWithTag("rollover_checklist").performScrollToKey("rollover_item_nov-synced-3")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Mail passport renewal").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_choice_cross_nov-synced-3").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // 8. Deciding the newly synced task clears the notice and enables commit
        composeTestRule.onNodeWithTag("rollover_sync_notice_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()

        // 9. Feed advances to December with the refined carried-over wording and cleared local draft
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_month_header").assertTextContains("December 2026")
        composeTestRule.onNodeWithText("Publish updated case studies").assertIsDisplayed()
        assertTrue(harness.userDraftsRepository.rolloverDraftFlow.value.isEmpty)
    }

    @Test
    fun `external rollover completion from another device pops Monthly Reflection back to Journal`() {
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 12, 2),
                initialActiveMonth = YearMonth.of(2026, 11),
                initialTasks = listOf(testTask(id = "nov-1", title = "Finalize budget")),
            )
        setAppContent(harness)

        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()

        // Simulate Firestore syncing a completed December rollover from another device
        composeTestRule.runOnUiThread { harness.taskRepository.setActiveMonth(YearMonth.of(2026, 12)) }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Monthly reflection already complete").assertIsDisplayed()
    }

    @Test
    fun `external completion during late-synced recovery pops back to Journal with recovery snackbar`() {
        val lateTask =
            testTask(
                id = "late-nov-1",
                title = "Synced from offline tablet",
                loggedDate = LocalDate.of(2026, 11, 29),
            )
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 12, 4),
                initialActiveMonth = YearMonth.of(2026, 12),
                initialTasks = listOf(lateTask),
            )
        setAppContent(harness)

        composeTestRule.onNodeWithTag("late_synced_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()

        // Simulate another device marking the late-synced item done
        composeTestRule.runOnUiThread {
            harness.store.value =
                mapOf(lateTask.id to lateTask.copy(status = TaskStatus.DONE, resolvedAt = Instant.ofEpochMilli(200L)))
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Earlier items already reviewed").assertIsDisplayed()
    }

    @Test
    fun `task counts are hidden across feed monthly spread rollover and archive`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 12, 3),
                initialTasks =
                    listOf(
                        testTask(
                            id = "oct-done",
                            title = "Closed October task",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 10, 5),
                            createdAt = Instant.ofEpochMilli(10L),
                        ),
                        testTask(
                            id = "nov-spread-1",
                            title = "Carried task one",
                            loggedDate = LocalDate.of(2026, 10, 12),
                            activeMonth = nov,
                            carryoverCount = 1,
                            originTaskId = "oct-origin-1",
                            createdAt = Instant.ofEpochMilli(20L),
                        ),
                        testTask(
                            id = "nov-spread-2",
                            title = "Carried task two",
                            loggedDate = LocalDate.of(2026, 9, 10),
                            activeMonth = nov,
                            carryoverCount = 2,
                            originTaskId = "oct-origin-2",
                            createdAt = Instant.ofEpochMilli(30L),
                        ),
                    ),
            )
        setAppContent(harness)

        // 1. Feed hides open count pill and Monthly Spread item count, while keeping per-task carryover badges
        composeTestRule.onNodeWithTag("feed_open_count").assertDoesNotExist()
        composeTestRule.onNodeWithText("Carried over", substring = false).assertIsDisplayed()
        composeTestRule.onNodeWithText("Carried over ·", substring = true).assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription("Carried over 2 months", useUnmergedTree = true)
            .assertIsDisplayed()

        // 2. Monthly Reflection hides progress and tally counters while keeping per-task carryover history
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_progress_text").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_tally_text").assertDoesNotExist()
        composeTestRule.onNodeWithText("decided", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_history_badge_nov-spread-2").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_checklist").performScrollToKey("rollover_item_nov-spread-1")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_history_badge_nov-spread-1").assertIsDisplayed()

        // 3. Past Months Archive list cards omit done/carried/dropped counts
        composeTestRule.onNodeWithTag("rollover_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").assertIsDisplayed()
        composeTestRule.onNodeWithText("October 2026").assertIsDisplayed()
        composeTestRule.onNodeWithText("done ·", substring = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun `feed preserves scrolled position across daily reflection drill down and back`() {
        val nov = YearMonth.of(2026, 11)
        val spreadTasks =
            (1..6).map { index ->
                testTask(
                    id = "spread-$index",
                    title = "Carried spread item $index",
                    loggedDate = LocalDate.of(2026, 10, index),
                    activeMonth = nov,
                    carryoverCount = 1,
                    originTaskId = "origin-$index",
                    createdAt = Instant.ofEpochMilli(index.toLong()),
                )
            }
        val dailyTasks =
            (1..24).map { index ->
                val day = 1 + ((index - 1) / 2)
                testTask(
                    id = "daily-$index",
                    title = "Daily task entry $index",
                    loggedDate = LocalDate.of(2026, 11, day),
                    createdAt = Instant.ofEpochMilli(100L + index),
                )
            }
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 11, 20),
                initialTasks = spreadTasks + dailyTasks,
            )
        setAppContent(harness)

        // Feed opens at the newest daily task (daily-24)
        composeTestRule.onNodeWithTag("task_row_daily-24").assertIsDisplayed()

        // Scroll Feed down to the Monthly Spread at the bottom
        composeTestRule.onNodeWithTag("feed_list").performScrollToKey("feed_spread_spread-6")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_row_spread-6").assertIsDisplayed()
        composeTestRule.onNodeWithTag("task_row_daily-24").assertDoesNotExist()

        // Open Daily Reflection via banner and verify oldest-first spread at top
        composeTestRule.onNodeWithTag("daily_reflection_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_monthly_spread_header").assertIsDisplayed()

        // Navigate back to Feed -> preserves scrolled position instead of resetting
        composeTestRule.onNodeWithTag("reflection_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_row_spread-6").assertIsDisplayed()
        composeTestRule.onNodeWithTag("task_row_daily-24").assertDoesNotExist()
    }

    @Test
    fun `feed shows retryable load error state and recovers on retry`() {
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = YearMonth.of(2026, 11),
                today = LocalDate.of(2026, 11, 27),
                initialTasks =
                    listOf(
                        testTask(
                            id = "nov-1",
                            title = "Recoverable entry",
                            loggedDate = LocalDate.of(2026, 11, 27),
                        ),
                    ),
            )
        harness.taskRepository.failNext(FakeTaskRepository.Op.ACTIVE_MONTH_STREAM)
        setAppContent(harness)

        composeTestRule.onNodeWithTag("feed_load_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_retry_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_load_error_state").assertDoesNotExist()
        composeTestRule.onNodeWithTag("task_row_nov-1").assertIsDisplayed()
    }

    @Test
    fun `archive list and month detail show retryable load errors and clear detail listener on back`() {
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = YearMonth.of(2026, 12),
                today = LocalDate.of(2026, 12, 5),
                initialTasks =
                    listOf(
                        testTask(
                            id = "nov-1",
                            title = "Archived November task",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 11, 10),
                        ),
                    ),
            )
        setAppContent(harness)

        // Fail archive list load on first open, then recover via Retry
        harness.taskRepository.failNext(FakeTaskRepository.Op.ARCHIVED_MONTHS_PAGE)
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_load_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_list_retry_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_month_card_2026-11").assertIsDisplayed()

        // Fail archive month detail load, then recover via Retry
        harness.taskRepository.failNext(FakeTaskRepository.Op.MONTH_DETAIL_STREAM)
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_month_load_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_retry_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Archived November task", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(1, harness.taskRepository.activeMonthDetailSubscriptions)

        // Navigating back to the archive list and exiting Archive clears the selected month listener
        composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        assertEquals(0, harness.taskRepository.activeMonthDetailSubscriptions)
    }

    @Test
    fun `archive list paginates earlier months and preserves loaded items across load-more error retry`() {
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = YearMonth.of(2027, 1),
                today = LocalDate.of(2027, 1, 5),
                initialTasks =
                    listOf(
                        testTask(
                            id = "dec-1",
                            title = "December task",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 12, 10),
                        ),
                        testTask(
                            id = "nov-1",
                            title = "November task",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 11, 10),
                        ),
                        testTask(
                            id = "oct-1",
                            title = "October task",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 10, 10),
                        ),
                    ),
                archivePageSize = 2,
            )
        setAppContent(harness)

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_month_card_2026-12").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").assertDoesNotExist()
        composeTestRule.onNodeWithTag("archive_load_more_button").assertIsDisplayed()

        // Fail page 2 load -> page 1 cards remain visible and inline retry recovers cleanly
        harness.taskRepository.failNext(FakeTaskRepository.Op.ARCHIVED_MONTHS_PAGE)
        composeTestRule.onNodeWithTag("archive_load_more_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_month_card_2026-12").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_load_more_error").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_load_more_retry_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_month_card_2026-10").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_load_more_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("archive_load_more_error").assertDoesNotExist()
    }

    @Test
    fun `settings about section displays links and separated bullet journal attribution`() {
        val openedUrls = mutableListOf<String>()
        var licensesOpened = false
        composeTestRule.setContent {
            SeshatTheme {
                SettingsScreen(
                    uiState =
                        SettingsUiState(
                            userAccount =
                                UserAccount(
                                    uid = "test-uid-1",
                                    displayName = "Example User",
                                    email = "example@example.com",
                                ),
                        ),
                    onIntent = {},
                    onNavigateBack = {},
                    onOpenExternalUrl = { openedUrls += it },
                    onOpenLicenses = { licensesOpened = true },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_about")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_about_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_source_code_button").performClick()
        composeTestRule.onNodeWithTag("settings_feedback_button").performClick()
        composeTestRule.onNodeWithTag("settings_privacy_policy_button").performClick()
        composeTestRule.onNodeWithTag("settings_terms_of_use_button").performClick()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_attribution")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_open_source_licenses_button").performClick()
        composeTestRule
            .onNodeWithTag("settings_about_inspiration")
            .assertIsDisplayed()
            .assertTextContains("Bullet Journal®", substring = true)
        composeTestRule.onNodeWithTag("settings_bullet_journal_link_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(
            listOf(
                "https://github.com/sargas/seshat",
                "https://github.com/sargas/seshat/issues",
                "https://seshat-neoturbine.web.app/privacy",
                "https://seshat-neoturbine.web.app/terms",
                "https://bulletjournal.com",
            ),
            openedUrls,
        )
        assertTrue(licensesOpened)
    }

    @Test
    fun `settings delete account dialog confirms deletion, disables when offline, and surfaces errors`() {
        var deleteConfirmed = false
        var errorDismissed = false
        var isOffline by mutableStateOf(true)
        var deletionState by mutableStateOf(AccountDeletionUiState())
        val sampleAccount = UserAccount(uid = "test-uid-1", displayName = "Example User", email = "example@example.com")

        composeTestRule.setContent {
            SeshatTheme {
                SettingsScreen(
                    uiState = SettingsUiState(userAccount = sampleAccount, isOffline = isOffline),
                    onIntent = {},
                    onNavigateBack = {},
                    accountManagement =
                        AccountManagementActions(
                            deletionState = deletionState,
                            onDeleteAccount = { deleteConfirmed = true },
                            onDismissDeleteAccountError = { errorDismissed = true },
                        ),
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_durability")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_export_data_button").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_delete_account_button").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_delete_account_offline_note").performScrollTo().assertIsDisplayed()

        // Go online -> export and delete buttons enable; delete dialog offers Export data first
        isOffline = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_export_data_button").performScrollTo().assertIsEnabled()
        composeTestRule
            .onNodeWithTag(
                "settings_delete_account_button",
            ).performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_delete_account_export_button").assertIsDisplayed().assertIsEnabled()

        composeTestRule.onNodeWithTag("settings_delete_account_confirm_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(deleteConfirmed)

        // Show in-progress state -> export, sign-out and delete buttons disabled, progress indicator visible
        deletionState = AccountDeletionUiState(isDeleting = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_button").performScrollTo()
        composeTestRule.onNodeWithTag("settings_delete_account_progress", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_export_data_button").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_sign_out_button").performScrollTo().assertIsNotEnabled()

        // Show error dialog and dismiss
        deletionState = AccountDeletionUiState(error = AccountDeletionError.WRONG_ACCOUNT)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_error_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_delete_account_error_dismiss_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(errorDismissed)
    }

    @Test
    fun `double tapping archive detail back button pops only once and launchSingleTop deduplicates month route`() {
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = YearMonth.of(2026, 12),
                today = LocalDate.of(2026, 12, 5),
                initialTasks =
                    listOf(
                        testTask(
                            id = "nov-1",
                            title = "Archived November task",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 11, 10),
                        ),
                    ),
            )
        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    navController = rememberNavController(),
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()

        // Rapid double-tap on the same archive month card should not push duplicate detail entries
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").performClick()
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").performClick()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_month_screen").assertIsDisplayed()

        // Rapid double-tap on back during exit transition should pop Detail once and stay on Archive list
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
        composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_back_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, harness.taskRepository.activeMonthDetailSubscriptions)
    }

    @Test
    fun `feed and daily reflection screens render loading indicators while loading`() {
        val month = YearMonth.of(2026, 11)
        val loadingState =
            JournalUiState(
                activeYearMonth = month,
                today = LocalDate.of(2026, 11, 20),
                pendingRolloverTarget = null,
                feed = MonthFeed(month, emptyList(), emptyList()),
                reflectionFeed = MonthFeed(month, emptyList(), emptyList()),
                isLoading = true,
            )

        var showReflection by mutableStateOf(false)
        composeTestRule.setContent {
            SeshatTheme {
                if (showReflection) {
                    DailyReflectionScreen(
                        uiState = loadingState,
                        onIntent = {},
                        onNavigateBack = {},
                    )
                } else {
                    FeedScreen(
                        uiState = loadingState,
                        captureTextFlow = MutableStateFlow(""),
                        onIntent = {},
                        onOpenRollover = {},
                        onOpenDailyReflection = {},
                        onOpenArchive = {},
                        onOpenSettings = {},
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_loading_indicator").assertIsDisplayed()

        composeTestRule.runOnUiThread { showReflection = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_loading_indicator").assertIsDisplayed()
    }

    @Test
    fun `archive month screen hides stale detail from previous month while loading new month`() {
        val october = YearMonth.of(2026, 10)
        val november = YearMonth.of(2026, 11)
        val staleOctoberDetail =
            ArchivedMonthDetail(
                activeMonth = october,
                monthlySpread = emptyList(),
                dailyLogs =
                    listOf(
                        DailyLogSection(
                            date = LocalDate.of(2026, 10, 12),
                            tasks =
                                listOf(
                                    testTask(
                                        id = "oct-task-1",
                                        title = "Stale October task",
                                        status = TaskStatus.DONE,
                                        loggedDate = LocalDate.of(2026, 10, 12),
                                        createdAt = Instant.ofEpochMilli(10L),
                                    ),
                                ),
                        ),
                    ),
            )

        composeTestRule.setContent {
            SeshatTheme {
                ArchiveMonthScreen(
                    uiState =
                        ArchiveMonthUiState(
                            yearMonth = november,
                            detail = staleOctoberDetail,
                            isLoading = false,
                        ),
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_detail_month_header").assertTextContains("November 2026")
        composeTestRule.onNodeWithText("Stale October task").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Loading November 2026").assertIsDisplayed()
    }
}
