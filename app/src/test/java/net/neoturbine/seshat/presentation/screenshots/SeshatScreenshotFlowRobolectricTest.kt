package net.neoturbine.seshat.presentation.screenshots

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.os.Looper
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import net.neoturbine.seshat.MainActivity
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.testutil.SeshatUiTestHarness
import net.neoturbine.seshat.widget.ReflectionWidgetPresentationRobolectricTest
import net.neoturbine.seshat.widget.ReflectionWidgetRenderer
import net.neoturbine.seshat.widget.ReflectionWidgetState
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * End-to-end JVM user-flow tests that walk through every screen, modal, snackbar, sync state,
 * and multi-month rollover situation in Seshat while jumping the simulated clock forward across
 * days and months.
 *
 * Captures Phone (Light, Dark, Light 2×) and Light form-factor (Phone Landscape, Foldable,
 * Tablet Portrait, Tablet Landscape) PNG screenshots plus an HTML gallery under the gitignored
 * `app/build/reports/ui-screenshots/` directory.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class SeshatScreenshotFlowRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    companion object {
        @JvmStatic
        @BeforeClass
        fun resetGallery() {
            ScreenshotRecorder.resetSession()
        }

        @JvmStatic
        @AfterClass
        fun generateGalleryIndex() {
            val galleryFile = ScreenshotRecorder.writeHtmlGallery()
            assertTrue(
                "HTML screenshot gallery should exist at ${galleryFile.absolutePath}",
                galleryFile.exists() && galleryFile.length() > 0L,
            )
        }

        private const val WIDGET_GALLERY_WIDTH_DP = 200
        private const val WIDGET_GALLERY_HEIGHT_DP = 76
    }

    @Test
    fun `light theme full multi-month user journey generates screenshots`() {
        runFullMultiMonthJourney(
            theme = ScreenshotThemeVariant.LIGHT,
            themePreference = ThemePreference.LIGHT,
            defaultDarkTheme = false,
        )
    }

    @Test
    fun `dark theme full multi-month user journey generates screenshots`() {
        runFullMultiMonthJourney(
            theme = ScreenshotThemeVariant.DARK,
            themePreference = ThemePreference.DARK,
            defaultDarkTheme = true,
        )
    }

    @Test
    @Config(fontScale = 2.0f)
    fun `light theme 2x font scale full multi-month user journey generates screenshots`() {
        runFullMultiMonthJourney(
            theme = ScreenshotThemeVariant.LIGHT_LARGE_TEXT,
            themePreference = ThemePreference.LIGHT,
            defaultDarkTheme = false,
        )
    }

    @Test
    @Config(qualifiers = "w915dp-h411dp-xxhdpi")
    fun `light theme phone landscape full multi-month user journey generates screenshots`() {
        runFullMultiMonthJourney(
            theme = ScreenshotThemeVariant.LIGHT,
            themePreference = ThemePreference.LIGHT,
            defaultDarkTheme = false,
            device = ScreenshotDevice.PHONE_LANDSCAPE,
        )
    }

    @Test
    @Config(qualifiers = "w851dp-h882dp-420dpi")
    fun `light theme foldable full multi-month user journey generates screenshots`() {
        runFullMultiMonthJourney(
            theme = ScreenshotThemeVariant.LIGHT,
            themePreference = ThemePreference.LIGHT,
            defaultDarkTheme = false,
            device = ScreenshotDevice.FOLDABLE,
        )
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun `light theme tablet portrait full multi-month user journey generates screenshots`() {
        runFullMultiMonthJourney(
            theme = ScreenshotThemeVariant.LIGHT,
            themePreference = ThemePreference.LIGHT,
            defaultDarkTheme = false,
            device = ScreenshotDevice.TABLET_PORTRAIT,
        )
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `light theme tablet landscape full multi-month user journey generates screenshots`() {
        runFullMultiMonthJourney(
            theme = ScreenshotThemeVariant.LIGHT,
            themePreference = ThemePreference.LIGHT,
            defaultDarkTheme = false,
            device = ScreenshotDevice.TABLET_LANDSCAPE,
        )
    }

    private fun runFullMultiMonthJourney(
        theme: ScreenshotThemeVariant,
        themePreference: ThemePreference,
        defaultDarkTheme: Boolean,
        device: ScreenshotDevice = ScreenshotDevice.PHONE,
    ) {
        composeTestRule.enableAccessibilityChecks()

        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 10, 12),
                initialTheme = themePreference,
                initialDynamicColor = false,
                initialSignedIn = false,
                archivePageSize = 2,
            )

        composeTestRule.setContent {
            harness.AppContent(defaultDarkTheme = defaultDarkTheme)
        }
        composeTestRule.waitForIdle()

        var sequenceCounter = 1

        fun snap(
            section: String,
            stepKey: String,
            title: String,
            description: String,
            settleBeforeCapture: Boolean = true,
        ) {
            ScreenshotRecorder.capture(
                composeRule = composeTestRule,
                theme = theme,
                sequence = sequenceCounter++,
                section = section,
                stepKey = stepKey,
                title = title,
                description = description,
                simulatedDate = harness.clock.today(),
                device = device,
                settleBeforeCapture = settleBeforeCapture,
            )
        }

        fun scrollFeedToTopIfCompactHeight() {
            if (device.isCompactHeight) {
                composeTestRule.onNodeWithTag("feed_list").performScrollToKey("feed_compact_header")
                composeTestRule.waitForIdle()
            }
        }

        // =====================================================================
        // Journey 1: Pre-Login Onboarding & Google Sign-In (Oct 12, 2026)
        // =====================================================================
        val sectionAuth = "1. Onboarding & Google Sign-In"

        composeTestRule.onNodeWithTag("onboarding_welcome_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_welcome_continue_button").performScrollTo().assertIsDisplayed()
        snap(
            section = sectionAuth,
            stepKey = "onboarding_welcome",
            title = "Onboarding — Gentle Introduction to Seshat",
            description =
                "Calm editorial introduction explaining always-today capture, mindful monthly rollover, " +
                    "and private offline-first sync before sign-in.",
        )

        composeTestRule.onNodeWithTag("onboarding_welcome_continue_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_toggle_row").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_continue_button").performScrollTo().assertIsDisplayed()
        snap(
            section = sectionAuth,
            stepKey = "onboarding_diagnostics",
            title = "Onboarding — Optional Error & Crash Diagnostics",
            description =
                "Explicit opt-in screen (default off) explaining what technical details are shared if enabled " +
                    "and what personal journal data is never collected.",
        )

        composeTestRule.onNodeWithTag("onboarding_diagnostics_continue_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_google_sign_in_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_privacy_policy_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_terms_of_use_button").performScrollTo().assertIsDisplayed()
        snap(
            section = sectionAuth,
            stepKey = "auth_welcome",
            title = "Welcome — Google Sign-In for Cloud Sync",
            description =
                "Editorial stationery sign-in screen gating private cross-device sync behind one-tap Google Sign-In.",
        )

        // Show retryable inline error banner when sign-in fails or is unreachable
        harness.authErrorMessage.value = "Couldn't reach Google Sign-In. Check your connection and try again."
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_error_banner").performScrollTo().assertIsDisplayed()
        snap(
            section = sectionAuth,
            stepKey = "auth_error_banner",
            title = "Welcome — Retryable Sign-In Error Banner",
            description =
                "Dismissible inline error notice if Google Sign-In cannot complete, " +
                    "keeping the primary CTA ready to retry.",
        )

        // Sign in with Google to enter the fresh synced journal
        composeTestRule.onNodeWithTag("auth_google_sign_in_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // =====================================================================
        // Journey 2: First-Run & Empty States (Oct 12, 2026)
        // =====================================================================
        val sectionEmpty = "2. First-Run & Empty States"

        composeTestRule.onNodeWithTag("feed_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_open_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertDoesNotExist()
        snap(
            section = sectionEmpty,
            stepKey = "feed_empty",
            title = "Journal — Clean Empty Slate",
            description =
                "Fresh October 2026 journal with zero tasks, quick-capture bar ready, " +
                    "and no sync noise while online.",
        )

        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_empty_state").assertIsDisplayed()
        snap(
            section = sectionEmpty,
            stepKey = "reflection_empty",
            title = "Daily Reflection — Empty State",
            description = "Chronological reflection view before any entries have been logged.",
        )

        composeTestRule.onNodeWithTag("nav_tab_feed").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_monthly_reflection").assertDoesNotExist()
        composeTestRule.onNodeWithTag("menu_past_months_archive").assertIsDisplayed()
        snap(
            section = sectionEmpty,
            stepKey = "overflow_menu_active_month",
            title = "Overflow Menu — Archive & Settings",
            description = "Header menu stays calm and minimal, housing only Past Months Archive and Settings.",
        )

        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_empty_state").assertIsDisplayed()
        snap(
            section = sectionEmpty,
            stepKey = "archive_empty",
            title = "Past Months Archive — Empty State",
            description = "Archive screen before any calendar month has been closed.",
        )

        composeTestRule.onNodeWithTag("archive_back_button").performClick()
        composeTestRule.waitForIdle()

        // =====================================================================
        // Journey 3: Active Month Logging, Task States, Offline Sync & Modals
        //            (Oct 12 -> Oct 16, 2026)
        // =====================================================================
        val sectionActive = "3. Active Month, Offline Mode & Modals"

        quickCapture("Renew passport photo") // task-1 (Oct 12)
        quickCapture("Draft Q4 research summary") // task-2 (Oct 12)
        quickCapture("Cancel unused gym membership") // task-3 (Oct 12)

        // Same-day captures alone do not prompt Daily Reflection yet
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()

        // Jump clock +4 days so Feed groups Today (Oct 16) above Oct 12
        harness.advanceDays(4) // Oct 16, 2026
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertIsDisplayed()

        quickCapture("Book dentist cleaning") // task-4 (Oct 16)
        quickCapture("Buy pour-over filters") // task-5 (Oct 16)

        // Complete task-5 and capture while Undo snackbar is visible
        composeTestRule.onNodeWithTag("task_glyph_task-5", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        snap(
            section = sectionActive,
            stepKey = "feed_undo_snackbar",
            title = "Journal — Completed Glyph & Undo Snackbar",
            description =
                "Completing a task switches its glyph to lowercase 'x' with strikethrough " +
                    "and surfaces an Undo snackbar.",
        )
        dismissTransientSnackbars()

        // Open Task Editor Bottom Sheet on task-4
        composeTestRule.onNodeWithTag("task_row_task-4").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_title_input").assertIsDisplayed()
        snap(
            section = sectionActive,
            stepKey = "task_editor_bottom_sheet",
            title = "Task Editor Bottom Sheet",
            description =
                "Modal bottom sheet for editing title, assigning a target date, " +
                    "crossing out, or deleting a task.",
        )

        // Open Target Date Picker dialog from the bottom sheet
        composeTestRule.onNodeWithTag("editor_target_date_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").assertIsDisplayed()
        snap(
            section = sectionActive,
            stepKey = "task_editor_date_picker",
            title = "Target Date Picker Dialog",
            description = "Material 3 DatePickerDialog layered above the Task Editor bottom sheet.",
        )

        // Dismiss Date Picker and save bottom sheet edits
        composeTestRule.onNodeWithTag("date_picker_cancel_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_cancel_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Assign an approaching target date (within 7 days -> terracotta wash) and a distant date
        harness.journalViewModel.onIntent(
            JournalIntent.SaveTaskEdits(
                taskId = "task-4",
                newTitle = "Book dentist cleaning",
                targetDate = LocalDate.of(2026, 10, 20),
            ),
        )
        harness.journalViewModel.onIntent(
            JournalIntent.SaveTaskEdits(
                taskId = "task-2",
                newTitle = "Draft Q4 research summary",
                targetDate = LocalDate.of(2026, 11, 18),
            ),
        )
        composeTestRule.waitForIdle()

        // Open row context menu on task-3 and capture it before crossing out
        composeTestRule.onNodeWithTag("feed_list").performScrollToKey("feed_task_task-3")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_menu_task-3", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_cross_out_task-3").assertIsDisplayed()
        snap(
            section = sectionActive,
            stepKey = "task_row_context_menu",
            title = "Task Row Context Menu",
            description = "Per-task dropdown offering Edit, Cross Out, and Delete actions.",
        )

        // Cross out task-3 and dismiss the transient undo snackbar for a clean task-state shot
        composeTestRule.onNodeWithTag("menu_cross_out_task-3").performClick()
        composeTestRule.waitForIdle()
        dismissTransientSnackbars()

        snap(
            section = sectionActive,
            stepKey = "feed_rich_task_states",
            title = "Journal — All Active Task Treatments",
            description =
                "Multi-day feed showing Today + Oct 12 headers, approaching & distant target-date pills, " +
                    "done 'x', and crossed-out '•' strikethrough.",
        )

        // Simulate losing internet connectivity -> quiet offline indicator appears below header
        harness.isOffline.value = true
        composeTestRule.waitForIdle()
        scrollFeedToTopIfCompactHeight()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertIsDisplayed()
        snap(
            section = sectionActive,
            stepKey = "feed_offline_indicator",
            title = "Journal — Quiet Offline Indicator",
            description =
                "When the device loses connectivity, a subtle 'Offline · changes saved locally' pill appears " +
                    "without blocking capture or edits.",
        )

        // Daily Reflection tab also surfaces the quiet offline indicator when disconnected
        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertIsDisplayed()
        snap(
            section = sectionActive,
            stepKey = "reflection_offline_indicator",
            title = "Daily Reflection — Offline Indicator",
            description = "Chronological reflection view retains the same calm offline pill while disconnected.",
        )

        // Restore connectivity -> offline indicator disappears cleanly
        harness.isOffline.value = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertDoesNotExist()
        composeTestRule
            .onNodeWithTag("reflection_list")
            .performScrollToKey("reflection_completion_footer")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").assertIsDisplayed()
        snap(
            section = sectionActive,
            stepKey = "reflection_active_month",
            title = "Daily Reflection — Chronological Active Month & Mark Read",
            description =
                "Oldest-to-newest daily log sequence (Oct 12 followed by Today) ending with the calm " +
                    "'Mark reflection read' completion card.",
        )

        // Complete today's Daily Reflection -> switches back to Feed with Undo snackbar & hides banner
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()
        snap(
            section = sectionActive,
            stepKey = "feed_daily_reflection_completed",
            title = "Journal — Daily Reflection Marked Read",
            description =
                "Returning to Journal hides the daily reflection banner for the rest of the day " +
                    "while offering an Undo snackbar.",
        )
        dismissTransientSnackbars()

        // =====================================================================
        // Journey 4: First Month Boundary & Rollover Ritual (Oct 16 -> Nov 3, 2026)
        // =====================================================================
        val sectionFirstRollover = "4. First Month Boundary & Rollover Ritual"

        // Jump clock forward into November 2026 mid-flow
        harness.jumpTo(LocalDate.of(2026, 11, 3))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("rollover_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()
        composeTestRule
            .onNodeWithTag("rollover_banner_title", useUnmergedTree = true)
            .assertTextContains("November is here")
        snap(
            section = sectionFirstRollover,
            stepKey = "feed_rollover_banner_nov",
            title = "Journal — Guilt-Free Rollover Banner (November)",
            description =
                "Clock jumped to Nov 3, 2026: calm rollover banner replaces daily reflection " +
                    "without blocking quick capture or shaming overdue items.",
        )

        // Enter Monthly Reflection directly via the gentle rollover banner (not in overflow menu)
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_month_header").assertTextContains("November 2026")
        composeTestRule.onNodeWithTag("rollover_progress_text").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_tally_text").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsNotEnabled()
        snap(
            section = sectionFirstRollover,
            stepKey = "monthly_reflection_undecided",
            title = "Monthly Reflection — Undecided Queue",
            description =
                "Target-month header ('November 2026'), universal nudge, " +
                    "and 3 open October tasks awaiting explicit decisions.",
        )

        // Triage all 3 tasks: Edit & Carry (task-2 with upcoming Nov 18 date preserved),
        // Edit & Carry -> Carry Over (task-4 whose past Oct 20 date defaults to no target with no guilt),
        // Mark Done (task-1)
        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_task-2")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_choice_edit_task-2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_edit_input_task-2").performTextClearance()
        composeTestRule
            .onNodeWithTag("rollover_edit_input_task-2")
            .performTextInput("Outline 3 key Q4 findings")
        composeTestRule
            .onNodeWithTag("rollover_edit_target_date_button_task-2")
            .assertTextContains("by Nov 18, 2026")

        // Step back mid-triage -> draft is quietly saved and Feed banner shifts to "Continue"
        composeTestRule.onNodeWithTag("rollover_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("rollover_banner_action", useUnmergedTree = true)
            .assertTextContains("Continue")
        snap(
            section = sectionFirstRollover,
            stepKey = "feed_rollover_banner_continue",
            title = "Journal — Rollover Banner (Continue Draft)",
            description =
                "Stepping away from Monthly Reflection quietly saves choices locally and updates " +
                    "the banner CTA to 'Continue' with zero counts or discard prompts.",
        )

        // Resume Monthly Reflection -> saved Edit & Carry choice and wording restore seamlessly
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_task-2")
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("rollover_edit_input_task-2")
            .assertTextContains("Outline 3 key Q4 findings")

        // Open Edit & Carry on task-4 to verify past Oct 20 date defaults to no target (no guilt)
        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_task-4")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_choice_edit_task-4").performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("rollover_edit_target_date_button_task-4")
            .assertTextContains("Set target date")
        composeTestRule.onNodeWithTag("rollover_edit_clear_date_button_task-4").assertDoesNotExist()
        snap(
            section = sectionFirstRollover,
            stepKey = "monthly_reflection_edit_past_date_cleared",
            title = "Monthly Reflection — Past Target Cleared Without Guilt",
            description = "Editing a task whose previous target date passed defaults cleanly to no target date.",
        )
        composeTestRule.onNodeWithTag("rollover_choice_carry_task-4").performClick()

        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_task-1")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_choice_done_task-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("rollover_task_glyph_task-1", useUnmergedTree = true)
            .assertTextContains("x")

        // Scroll back to show the expanded Edit & Carry card with preserved upcoming target date & enabled commit CTA
        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_task-2")
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("rollover_task_glyph_task-2", useUnmergedTree = true)
            .assertTextContains(">")
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()
        snap(
            section = sectionFirstRollover,
            stepKey = "monthly_reflection_triaged",
            title = "Monthly Reflection — Edit & Carry Expanded",
            description =
                "All 3 tasks decided with inline Edit & Carry title + upcoming target date ('by Nov 18, 2026') " +
                    "preserved and enabled commit button without distracting tally counts.",
        )

        // Simulate a previously offline device syncing a prior-month open task just before commit
        val lateSyncedTask =
            Task(
                id = "task-late-sync",
                title = "Mail spare house key",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 10, 14),
                activeMonth = YearMonth.of(2026, 10),
                createdAt = Instant.parse("2026-10-14T15:00:00Z"),
            )
        harness.store.value = harness.store.value + (lateSyncedTask.id to lateSyncedTask)

        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_sync_notice_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsNotEnabled()
        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_task-late-sync")
        composeTestRule.waitForIdle()
        snap(
            section = sectionFirstRollover,
            stepKey = "monthly_reflection_sync_refresh_notice",
            title = "Monthly Reflection — Synced Task Auto-Refresh Notice",
            description =
                "If another device syncs a prior-month task mid-triage, the queue refreshes automatically " +
                    "while keeping all saved choices intact and surfacing a calm notice above Commit.",
        )

        // Decide the newly synced task (cross out so November carryovers stay unchanged)
        composeTestRule.onNodeWithTag("rollover_choice_cross_task-late-sync").performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("rollover_task_glyph_task-late-sync", useUnmergedTree = true)
            .assertTextContains("•")
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()

        // Capture calm offline notice on Monthly Reflection when disconnected before commit
        harness.isOffline.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_offline_notice_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsNotEnabled()
        snap(
            section = sectionFirstRollover,
            stepKey = "monthly_reflection_offline_notice",
            title = "Monthly Reflection — Calm Offline Notice",
            description =
                "While offline, triage choices stay saved locally and the commit CTA disables calmly " +
                    "until connectivity returns.",
        )
        harness.isOffline.value = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_offline_notice_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()

        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()
        scrollFeedToTopIfCompactHeight()
        composeTestRule.onNodeWithTag("feed_month_header").assertTextContains("November 2026")
        composeTestRule.onNodeWithTag("feed_monthly_spread_header").assertIsDisplayed()
        snap(
            section = sectionFirstRollover,
            stepKey = "feed_november_post_rollover",
            title = "Journal — November 2026 Post-Rollover",
            description =
                "Active month advances to November 2026 with carried-over Monthly Spread items " +
                    "and completion snackbar.",
        )
        dismissTransientSnackbars()

        // Simulate a previously offline device syncing an October OPEN task AFTER November rollover completed
        val lateSyncedAfterRollover =
            Task(
                id = "task-oct-late-after-rollover",
                title = "Return library book",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 10, 29),
                activeMonth = YearMonth.of(2026, 10),
                createdAt = Instant.parse("2026-10-29T18:00:00Z"),
            )
        harness.store.value = harness.store.value + (lateSyncedAfterRollover.id to lateSyncedAfterRollover)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("late_synced_banner").assertIsDisplayed()
        snap(
            section = sectionFirstRollover,
            stepKey = "feed_late_synced_banner",
            title = "Journal — Unreviewed Earlier-Month Items Banner",
            description =
                "When an offline device syncs a prior-month open task after rollover has already advanced, " +
                    "a calm count-free banner invites review without guilt.",
        )

        // Open Past Months Archive -> October 2026 to verify the matching quiet recovery banner
        scrollFeedToTopIfCompactHeight()
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_open_tasks_banner").assertIsDisplayed()
        snap(
            section = sectionFirstRollover,
            stepKey = "archive_month_open_tasks_banner",
            title = "Archive Month — Still-Open Items Banner",
            description =
                "Opening a closed archive month that contains a late-synced open item shows a quiet " +
                    "top banner linking directly to the catch-up review flow.",
        )

        // Tap Review from Archive -> opens catch-up review mode ("Earlier Items" / "Finish Review")
        composeTestRule.onNodeWithTag("archive_open_tasks_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        snap(
            section = sectionFirstRollover,
            stepKey = "monthly_reflection_late_synced_recovery",
            title = "Monthly Reflection — Earlier Items Catch-Up Review",
            description =
                "Reuses the calm triage checklist in catch-up mode ('Finish Review') without advancing " +
                    "the active month or overwriting daily reflection.",
        )
        composeTestRule.onNodeWithTag("rollover_choice_cross_task-oct-late-after-rollover").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()
        // Returns to October archive with banner gone, then navigate back to Feed for Journey 5
        composeTestRule.onNodeWithTag("archive_open_tasks_banner").assertDoesNotExist()
        dismissTransientSnackbars()
        if (device.isTwoPaneArchive) {
            composeTestRule.onNodeWithTag("archive_detail_back_button").assertDoesNotExist()
        } else {
            composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
            composeTestRule.waitForIdle()
        }
        composeTestRule.onNodeWithTag("archive_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()

        // =====================================================================
        // Journey 5: Multi-Month Time Jump Skipping December (Nov 10 -> Jan 5, 2027)
        // =====================================================================
        val sectionMultiMonth = "5. Multi-Month Time Jump (Skipping December)"

        harness.jumpTo(LocalDate.of(2026, 11, 10))
        composeTestRule.waitForIdle()
        quickCapture("Order winter coat") // task-6 (Nov 10)
        // Complete one of the carried-over tasks (Book dentist cleaning)
        val dentistCarriedId =
            harness.store.value.values
                .first { it.activeMonth == java.time.YearMonth.of(2026, 11) && it.title == "Book dentist cleaning" }
                .id
        val findingsCarriedId =
            harness.store.value.values
                .first { it.activeMonth == java.time.YearMonth.of(2026, 11) && it.title == "Outline 3 key Q4 findings" }
                .id
        composeTestRule.onNodeWithTag("feed_list").performScrollToKey("feed_spread_$dentistCarriedId")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_glyph_$dentistCarriedId", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        dismissTransientSnackbars()

        // Jump 2 months forward, skipping December completely -> Jan 5, 2027
        harness.jumpTo(LocalDate.of(2027, 1, 5))
        composeTestRule.waitForIdle()
        scrollFeedToTopIfCompactHeight()

        composeTestRule.onNodeWithTag("rollover_banner").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("rollover_banner_title", useUnmergedTree = true)
            .assertTextContains("January is here")
        snap(
            section = sectionMultiMonth,
            stepKey = "feed_multi_month_jump_banner",
            title = "Journal — Multi-Month Jump Banner (January 2027)",
            description =
                "Clock jumped from Nov 10 to Jan 5, 2027 (skipping December): " +
                    "banner names only January without guilt.",
        )

        // Open Monthly Reflection -> shows Carried over 1x badge on previously migrated task
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_month_header").assertTextContains("January 2027")
        composeTestRule.onNodeWithTag("rollover_history_badge_$findingsCarriedId").assertIsDisplayed()
        snap(
            section = sectionMultiMonth,
            stepKey = "monthly_reflection_carryover_badge",
            title = "Monthly Reflection — Multi-Month Carryover History",
            description = "Jumping directly into January 2027 surfaces 'Carried over 1x' badge on repeated items.",
        )

        // Carry over findings (becomes 2x) and Cross Out winter coat
        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_$findingsCarriedId")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_choice_carry_$findingsCarriedId").performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("rollover_task_glyph_$findingsCarriedId", useUnmergedTree = true)
            .assertTextContains(">")

        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_task-6")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_choice_cross_task-6").performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("rollover_task_glyph_task-6", useUnmergedTree = true)
            .assertTextContains("•")

        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_$findingsCarriedId")
        composeTestRule.waitForIdle()
        snap(
            section = sectionMultiMonth,
            stepKey = "monthly_reflection_carry_and_cross_out",
            title = "Monthly Reflection — Carry Over vs. Cross Out Styling",
            description =
                "Selected Carry over ('>' with primary accent) sits clearly apart from Cross out " +
                    "('•' with strikethrough and settled surface) without relying on color alone.",
        )

        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()
        dismissTransientSnackbars()

        quickCapture("Plan spring hiking route") // task-7 (Jan 5, 2027)
        scrollFeedToTopIfCompactHeight()
        composeTestRule.onNodeWithTag("feed_month_header").assertTextContains("January 2027")
        composeTestRule.onNodeWithTag("feed_list").performScrollToKey("feed_monthly_spread_header")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_monthly_spread_header").assertIsDisplayed()
        snap(
            section = sectionMultiMonth,
            stepKey = "feed_january_monthly_spread",
            title = "Journal — January 2027 Daily Log + Monthly Spread",
            description = "Today's fresh entry sits above the Monthly Spread carrying a '2x' badge.",
        )

        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_monthly_spread_header").assertIsDisplayed()
        snap(
            section = sectionMultiMonth,
            stepKey = "reflection_january_monthly_spread",
            title = "Daily Reflection — Monthly Spread First",
            description =
                "Reflection tab opens with Monthly Spread pinned at the top followed by chronological Daily Logs.",
        )

        // =====================================================================
        // Journey 6: All-Clear Rollover State & Archive History (Jan 5 -> Feb 2, 2027)
        // =====================================================================
        val sectionAllClear = "6. All-Clear Rollover & Archive History"

        composeTestRule.onNodeWithTag("nav_tab_feed").performClick()
        composeTestRule.waitForIdle()

        // Complete all remaining open January tasks
        val openJanIds =
            harness.store.value.values
                .filter { it.activeMonth == java.time.YearMonth.of(2027, 1) && it.isOpen }
                .map { it.id }
        openJanIds.forEach { taskId ->
            composeTestRule
                .onNodeWithTag("feed_list")
                .performScrollToKey(
                    if (harness.store.value[taskId]
                            ?.carryoverCount
                            ?.let { it >= 1 } == true
                    ) {
                        "feed_spread_$taskId"
                    } else {
                        "feed_task_$taskId"
                    },
                )
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("task_glyph_$taskId", useUnmergedTree = true).performClick()
            composeTestRule.waitForIdle()
            dismissTransientSnackbars()
        }

        // Jump to Feb 2, 2027 with zero open tasks -> All Clear rollover state
        harness.jumpTo(LocalDate.of(2027, 2, 2))
        composeTestRule.waitForIdle()
        scrollFeedToTopIfCompactHeight()
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_all_clear_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()
        snap(
            section = sectionAllClear,
            stepKey = "monthly_reflection_all_clear",
            title = "Monthly Reflection — All Clear State",
            description =
                "Entering February 2027 with zero open tasks shows a celebratory All Clear slate ready to start.",
        )

        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()
        dismissTransientSnackbars()

        // Read-Only Past Months Archive (paginated page 1 -> Load earlier months -> all 3 closed months)
        scrollFeedToTopIfCompactHeight()
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_card_2027-01").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").assertDoesNotExist()
        composeTestRule.onNodeWithTag("archive_month_list").performScrollToKey("archive_pagination_footer")
        composeTestRule.onNodeWithTag("archive_load_more_button").assertIsDisplayed()
        if (device.isTwoPaneArchive) {
            composeTestRule.onNodeWithTag("archive_detail_placeholder").assertIsDisplayed()
        }
        snap(
            section = sectionAllClear,
            stepKey = "archive_list_paginated",
            title = "Past Months Archive — Paginated Index",
            description =
                "Bounded archive pagination loads closed months in reverse-chronological pages with a calm " +
                    "'Load earlier months' footer action.",
        )

        composeTestRule.onNodeWithTag("archive_load_more_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_list").performScrollToKey("archive_summary_2027-01")
        composeTestRule.onNodeWithTag("archive_month_card_2027-01").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_list").performScrollToKey("archive_summary_2026-10")
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_load_more_button").assertDoesNotExist()
        snap(
            section = sectionAllClear,
            stepKey = "archive_list_multiple_months",
            title = "Past Months Archive — Multi-Month Index",
            description =
                "Closed months (Jan 2027, Nov 2026, Oct 2026) listed calmly without task counts; " +
                    "skipped empty December is cleanly omitted.",
        )

        // Capture actionable load-error & Retry state on October 2026 archive, then recover via Retry
        harness.taskRepository.failNextMonthDetailStream = true
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_load_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_retry_button").assertIsDisplayed()
        snap(
            section = sectionAllClear,
            stepKey = "archive_month_load_error",
            title = "Read-Only Archive — Load Error & Retry",
            description =
                "Calm editorial load-error state with an actionable Retry button when a month stream fails.",
        )

        // Tap Retry to inspect read-only October 2026 archive preserving original wording & '>' glyph
        composeTestRule.onNodeWithTag("archive_month_retry_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_detail_month_header").assertTextContains("October 2026")
        composeTestRule.onNodeWithText("Draft Q4 research summary", useUnmergedTree = true).assertIsDisplayed()
        snap(
            section = sectionAllClear,
            stepKey = "archive_month_detail_october",
            title = "Read-Only Archive — October 2026 Detail",
            description =
                "Immutable history displaying original unedited text with '>' migrated, 'x' done, " +
                    "and crossed-out glyphs.",
        )

        // Return to Feed -> Settings
        if (device.isTwoPaneArchive) {
            composeTestRule.onNodeWithTag("archive_detail_back_button").assertDoesNotExist()
        } else {
            composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
            composeTestRule.waitForIdle()
        }
        composeTestRule.onNodeWithTag("archive_back_button").performClick()
        composeTestRule.waitForIdle()

        // =====================================================================
        // Journey 7: Settings, Account Sync States & Sign-Out Flow
        // =====================================================================
        val sectionSettings = "7. Settings, Account Sync & Sign-Out"

        scrollFeedToTopIfCompactHeight()
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_appearance")
        composeTestRule.waitForIdle()
        snap(
            section = sectionSettings,
            stepKey = "settings_appearance_preview",
            title = "Settings — Appearance & Live Ink Preview",
            description =
                "Per-device Theme segmented control, Dynamic Color toggle, " +
                    "and live editorial Warm Paper & Ink preview card.",
        )

        // Toggle Dynamic Color on and scroll to Google Account & Cloud Sync (Online)
        composeTestRule.onNodeWithTag("settings_dynamic_color_row").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_durability")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_account_sync_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_sync_status_pill").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_export_data_button").assertIsDisplayed().assertIsEnabled()
        snap(
            section = sectionSettings,
            stepKey = "settings_account_sync_online",
            title = "Settings — Google Account & Sync (Online)",
            description =
                "Account card showing signed-in Google identity, active cloud sync status pill, " +
                    "Export journal data, Sign out, and Delete account actions.",
        )

        // Flip device offline to capture Account & Sync offline pill state
        harness.isOffline.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sync_status_pill").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_export_data_button").assertIsNotEnabled()
        snap(
            section = sectionSettings,
            stepKey = "settings_account_sync_offline",
            title = "Settings — Google Account & Sync (Offline)",
            description =
                "When disconnected, the status pill updates to offline and disables cloud export and " +
                    "account deletion with a calm connectivity note.",
        )

        // Restore online status, capture Privacy & Diagnostics section, then About section
        harness.isOffline.value = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_privacy")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_privacy_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_crash_diagnostics_row").assertIsDisplayed()
        snap(
            section = sectionSettings,
            stepKey = "settings_privacy_diagnostics",
            title = "Settings — Privacy & Diagnostics",
            description =
                "Per-device opt-in toggle for optional error and crash diagnostics, off by default and changeable anytime.",
        )

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_about")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_about_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_source_code_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_feedback_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_privacy_policy_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_terms_of_use_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_open_source_licenses_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_attribution")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_about_inspiration").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_bullet_journal_link_button").assertIsDisplayed()
        snap(
            section = sectionSettings,
            stepKey = "settings_about",
            title = "Settings — About & Attribution",
            description =
                "About card with app version, Source code, Feedback & issues, Privacy Policy, Terms of Use, and " +
                    "Open-source licenses rows, visually separated from the Bullet Journal® attribution note below.",
        )

        // Open-Source Licenses drill-down screen and full license text dialog
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_about")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_open_source_licenses_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("licenses_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("licenses_intro").assertIsDisplayed()
        snap(
            section = sectionSettings,
            stepKey = "settings_open_source_licenses",
            title = "Settings — Open-Source Licenses",
            description =
                "Calm Warm Paper & Ink drill-down listing bundled third-party libraries and SIL OFL 1.1 fonts.",
        )
        composeTestRule.onNodeWithTag("licenses_list").performScrollToKey("license_item_font:jetbrains-mono")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("license_item_font:jetbrains-mono").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("license_detail_dialog").assertIsDisplayed()
        snap(
            section = sectionSettings,
            stepKey = "settings_open_source_license_detail",
            title = "Settings — Open-Source License Detail Dialog",
            description = "Scrollable license notice dialog showing copyright, website link, and full license text.",
        )
        composeTestRule.onNodeWithTag("license_detail_close_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("licenses_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_durability")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_delete_account_export_button").assertIsEnabled()
        snap(
            section = sectionSettings,
            stepKey = "settings_delete_account_dialog",
            title = "Settings — Delete Account Confirmation Dialog",
            description =
                "Confirmation dialog explaining permanent erasure of cloud tasks, archives, " +
                    "metadata, and Firebase Auth identity, with an inline 'Export data first' option.",
        )
        composeTestRule.onNodeWithTag("settings_delete_account_cancel_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sign_out_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sign_out_dialog").assertIsDisplayed()
        snap(
            section = sectionSettings,
            stepKey = "settings_sign_out_dialog",
            title = "Settings — Sign-Out Confirmation Dialog",
            description =
                "Confirmation dialog reassuring the user that journal entries stay safely synced " +
                    "to their Google account.",
        )

        // Confirm Sign Out -> cleanly returns to Welcome screen
        composeTestRule.onNodeWithTag("settings_sign_out_confirm_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_privacy_policy_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_terms_of_use_button").performScrollTo().assertIsDisplayed()

        // =====================================================================
        // Journey 8: Home-Screen Reflection Status Widget (Phone Light / Dark / 2×)
        // =====================================================================
        if (device == ScreenshotDevice.PHONE) {
            captureWidgetScreenshots(
                theme = theme,
                simulatedDate = harness.clock.today(),
                nextSequence = { sequenceCounter++ },
            )
        }
    }

    @SuppressLint("ThreadConstraint")
    private fun captureWidgetScreenshots(
        theme: ScreenshotThemeVariant,
        simulatedDate: LocalDate,
        nextSequence: () -> Int,
    ) {
        val baseContext = composeTestRule.activity
        val nightFlag =
            if (theme == ScreenshotThemeVariant.DARK) {
                Configuration.UI_MODE_NIGHT_YES
            } else {
                Configuration.UI_MODE_NIGHT_NO
            }
        val themedConfig =
            Configuration(baseContext.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightFlag
            }
        val widgetContext = baseContext.createConfigurationContext(themedConfig)
        val launchIntent = ReflectionWidgetRenderer.createLaunchPendingIntent(widgetContext, MainActivity::class.java)
        val widthPx = ReflectionWidgetPresentationRobolectricTest.dpToPx(widgetContext, WIDGET_GALLERY_WIDTH_DP)
        val heightPx = ReflectionWidgetPresentationRobolectricTest.dpToPx(widgetContext, WIDGET_GALLERY_HEIGHT_DP)
        val sectionWidget = "8. Home-Screen Reflection Status Widget"

        val states =
            listOf(
                Triple(
                    ReflectionWidgetState.MONTHLY_PENDING,
                    "Widget — Monthly Reflection Ready",
                    "Home-screen widget prompting monthly reflection when a new month starts or prior open tasks sync.",
                ),
                Triple(
                    ReflectionWidgetState.DAILY_PENDING,
                    "Widget — Daily Reflection Ready",
                    "Guilt-free home-screen widget showing daily reflection is ready without counts or private text.",
                ),
                Triple(
                    ReflectionWidgetState.CLEAR,
                    "Widget — Open Tasks",
                    "Calm neutral shortcut to open the task list when no reflection is needed.",
                ),
                Triple(
                    ReflectionWidgetState.SIGNED_OUT,
                    "Widget — Signed Out",
                    "Signed-out widget state cleared immediately on sign-out or account deletion.",
                ),
                Triple(
                    ReflectionWidgetState.UNAVAILABLE,
                    "Widget — Status Unavailable",
                    "Fallback widget state shown when offline or unable to confirm server status.",
                ),
            )

        states.forEach { (state, title, description) ->
            val remoteViews = ReflectionWidgetRenderer.buildRemoteViews(widgetContext, state, launchIntent)
            val view = remoteViews.apply(widgetContext, FrameLayout(widgetContext))
            val bitmap = ReflectionWidgetPresentationRobolectricTest.renderViewToBitmap(view, widthPx, heightPx)
            ScreenshotRecorder.captureBitmap(
                bitmap = bitmap,
                theme = theme,
                sequence = nextSequence(),
                section = sectionWidget,
                stepKey = "widget_${state.name.lowercase()}",
                title = title,
                description = description,
                simulatedDate = simulatedDate,
                device = ScreenshotDevice.PHONE,
            )
        }

        val previewView =
            LayoutInflater
                .from(widgetContext)
                .inflate(R.layout.widget_reflection_status_preview, FrameLayout(widgetContext), false)
        val previewBitmap =
            ReflectionWidgetPresentationRobolectricTest.renderViewToBitmap(
                previewView,
                widthPx,
                heightPx,
            )
        ScreenshotRecorder.captureBitmap(
            bitmap = previewBitmap,
            theme = theme,
            sequence = nextSequence(),
            section = sectionWidget,
            stepKey = "widget_picker_preview",
            title = "Widget — Launcher Picker Preview",
            description = "Static preview layout displayed in the Android home-screen widget picker.",
            simulatedDate = simulatedDate,
            device = ScreenshotDevice.PHONE,
        )
    }

    private fun quickCapture(title: String) {
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput(title)
        composeTestRule.onNodeWithTag("quick_capture_submit_button").performClick()
        composeTestRule.waitForIdle()
    }

    private fun dismissTransientSnackbars() {
        composeTestRule.mainClock.advanceTimeBy(5_000L)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        composeTestRule.waitForIdle()
    }
}
