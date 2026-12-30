package net.neoturbine.seshat.presentation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import net.neoturbine.seshat.domain.model.DailyLogSection
import net.neoturbine.seshat.domain.model.MonthFeed
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.adaptive.rememberSeshatWindowLayout
import net.neoturbine.seshat.presentation.journal.JournalUiState
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionUiState
import net.neoturbine.seshat.presentation.rollover.RolloverTriageItem
import net.neoturbine.seshat.presentation.screens.FeedScreen
import net.neoturbine.seshat.presentation.screens.MonthlyReflectionScreen
import net.neoturbine.seshat.testutil.SeshatUiTestHarness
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
class SeshatAdaptiveLayoutRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(qualifiers = "w915dp-h411dp-xxhdpi")
    fun `compact height daily reflection pins back button and hides subtitle while scrolling`() {
        val tasks =
            (1..12).map { index ->
                Task(
                    id = "compact-reflection-$index",
                    title = "Landscape reflection entry $index",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 14),
                    activeMonth = YearMonth.of(2026, 11),
                    createdAt = Instant.parse("2026-11-14T09:00:00Z").plusSeconds(index * 60L),
                )
            }
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = YearMonth.of(2026, 11),
                initialTasks = tasks,
                initialTheme = ThemePreference.LIGHT,
            )
        composeTestRule.setContent {
            harness.AppContent(defaultDarkTheme = false)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("daily_reflection_banner").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reflection_back_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("Daily Reflection · Oldest to newest").assertDoesNotExist()

        composeTestRule.onNodeWithTag("reflection_list").performScrollToKey("reflection_completion_footer")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reflection_back_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").assertIsDisplayed()

        composeTestRule.onNodeWithTag("reflection_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun `compact archive switches between list and detail panes with single-pane back navigation`() {
        val harness = createHarnessWithArchivedAndPendingTasks()
        composeTestRule.setContent {
            harness.AppContent(defaultDarkTheme = false)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_detail_placeholder").assertDoesNotExist()

        composeTestRule.onNodeWithTag("archive_month_card_2026-10").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_month_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_detail_back_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_list_screen").assertDoesNotExist()

        composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_screen").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `expanded archive shows placeholder then two-pane list and detail simultaneously`() {
        val harness = createHarnessWithArchivedAndPendingTasks()
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            harness.AppContent(defaultDarkTheme = false)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_detail_placeholder").assertIsDisplayed()

        composeTestRule.onNodeWithTag("archive_month_card_2026-10").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_detail_back_button").assertDoesNotExist()
        composeTestRule
            .onNodeWithTag("archive_month_card_2026-10")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun `archive selection survives fold-unfold transition from compact to expanded`() {
        val harness = createHarnessWithArchivedAndPendingTasks()
        val restorationTester = StateRestorationTester(composeTestRule)
        var viewportSize by mutableStateOf(DpSize(411.dp, 915.dp))
        restorationTester.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(viewportSize)) {
                harness.AppContent(defaultDarkTheme = false)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_screen").assertIsDisplayed()

        composeTestRule.runOnUiThread {
            viewportSize = DpSize(1280.dp, 800.dp)
        }
        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_screen").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("archive_month_card_2026-10")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
    }

    @Test
    @Config(qualifiers = "w915dp-h411dp-xxhdpi")
    fun `compact height feed scrolls header away while keeping quick capture sticky`() {
        val tasks =
            (1..12).map { index ->
                Task(
                    id = "compact-task-$index",
                    title = "Landscape journal entry $index",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 15),
                    activeMonth = YearMonth.of(2026, 11),
                    createdAt = Instant.parse("2026-11-15T09:00:00Z").plusSeconds(index * 60L),
                )
            }
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = YearMonth.of(2026, 11),
                initialTasks = tasks,
                initialTheme = ThemePreference.LIGHT,
            )
        composeTestRule.setContent {
            harness.AppContent(defaultDarkTheme = false)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_month_header").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_list").performScrollToKey("feed_task_compact-task-1")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_month_header").assertDoesNotExist()
        composeTestRule.onNodeWithTag("quick_capture_input").assertIsDisplayed()

        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput("Captured while scrolled")
        composeTestRule.onNodeWithTag("quick_capture_submit_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(
            harness.store.value.values
                .any { it.title == "Captured while scrolled" },
        )
    }

    @Test
    @Config(qualifiers = "w915dp-h411dp-xxhdpi")
    fun `compact height feed animates offline indicator pill instead of popping item out abruptly`() {
        val today = LocalDate.of(2026, 11, 15)
        val month = YearMonth.of(2026, 11)
        val task =
            Task(
                id = "offline-anim-1",
                title = "Keep journal syncing calmly",
                status = TaskStatus.OPEN,
                loggedDate = today,
                activeMonth = month,
                createdAt = Instant.parse("2026-11-15T09:00:00Z"),
            )
        val feed =
            MonthFeed(
                activeMonth = month,
                dailyLogs = listOf(DailyLogSection(today, listOf(task))),
                monthlySpread = emptyList(),
            )
        var isOffline by mutableStateOf(true)

        composeTestRule.setContent {
            SeshatTheme {
                FeedScreen(
                    uiState =
                        JournalUiState(
                            activeYearMonth = month,
                            today = today,
                            feed = feed,
                            reflectionFeed = feed,
                            isOffline = isOffline,
                            isLoading = false,
                        ),
                    captureTextFlow = MutableStateFlow(""),
                    onIntent = {},
                    onOpenRollover = {},
                    onOpenDailyReflection = {},
                    onOpenArchive = {},
                    onOpenSettings = {},
                    windowLayout = rememberSeshatWindowLayout(),
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertIsDisplayed()
        val offlineCaptureTop = composeTestRule.onNodeWithTag("quick_capture_input").getUnclippedBoundsInRoot().top

        // Toggling offline -> online must animate out via AnimatedVisibility (still mounted and shrinking mid-exit)
        composeTestRule.mainClock.autoAdvance = false
        try {
            composeTestRule.runOnUiThread {
                isOffline = false
                Snapshot.sendApplyNotifications()
            }
            composeTestRule.mainClock.advanceTimeByFrame()
            composeTestRule.mainClock.advanceTimeBy(100L)
            composeTestRule.onNodeWithTag("offline_indicator_pill").assertExists()
            val midCaptureTop = composeTestRule.onNodeWithTag("quick_capture_input").getUnclippedBoundsInRoot().top
            assertTrue(
                "Expected quick capture ($midCaptureTop) to be animating upward from $offlineCaptureTop",
                midCaptureTop < offlineCaptureTop,
            )
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertDoesNotExist()

        // Toggling online -> offline animates back in and displays cleanly
        composeTestRule.runOnUiThread { isOffline = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `expanded monthly reflection lays out triage cards in two columns and commits`() {
        val oct = YearMonth.of(2026, 10)
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 3),
                initialActiveMonth = oct,
                initialTasks =
                    listOf(
                        Task(
                            id = "roll-1",
                            title = "First October item",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 10, 10),
                            activeMonth = oct,
                            createdAt = Instant.parse("2026-10-10T09:00:00Z"),
                        ),
                        Task(
                            id = "roll-2",
                            title = "Second October item",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 10, 12),
                            activeMonth = oct,
                            createdAt = Instant.parse("2026-10-12T09:00:00Z"),
                        ),
                    ),
                initialTheme = ThemePreference.LIGHT,
            )
        composeTestRule.setContent {
            harness.AppContent(defaultDarkTheme = false)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()

        val firstBounds = composeTestRule.onNodeWithTag("rollover_card_roll-1").getUnclippedBoundsInRoot()
        val secondBounds = composeTestRule.onNodeWithTag("rollover_card_roll-2").getUnclippedBoundsInRoot()
        assertEquals(
            "Expected two-column grid where first two cards share the same top",
            firstBounds.top,
            secondBounds.top,
        )
        assertTrue(
            "Expected second card to the right of first card",
            secondBounds.left > firstBounds.left,
        )

        composeTestRule.onNodeWithTag("rollover_choice_carry_roll-1").performClick()
        composeTestRule.onNodeWithTag("rollover_choice_cross_roll-2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("First October item", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun `monthly reflection preserves scroll position across compact to expanded fold-unfold transition`() {
        val oct = YearMonth.of(2026, 10)
        val items =
            (1..20).map { index ->
                RolloverTriageItem(
                    task =
                        Task(
                            id = "roll-$index",
                            title = "October carryover item $index",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 10, (index % 28) + 1),
                            activeMonth = oct,
                            createdAt = Instant.parse("2026-10-01T09:00:00Z").plusSeconds(index * 60L),
                        ),
                )
            }
        val uiState =
            MonthlyReflectionUiState(
                closingYearMonth = oct,
                targetYearMonth = YearMonth.of(2026, 11),
                today = LocalDate.of(2026, 11, 3),
                items = items,
                isLoading = false,
            )
        var viewportSize by mutableStateOf(DpSize(411.dp, 915.dp))

        composeTestRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(viewportSize)) {
                SeshatTheme {
                    MonthlyReflectionScreen(
                        uiState = uiState,
                        onIntent = {},
                        onNavigateBack = {},
                        windowLayout = rememberSeshatWindowLayout(),
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Compact width stacks cards vertically in 1 column
        val compactFirst = composeTestRule.onNodeWithTag("rollover_card_roll-1").getUnclippedBoundsInRoot()
        val compactSecond = composeTestRule.onNodeWithTag("rollover_card_roll-2").getUnclippedBoundsInRoot()
        assertTrue(compactSecond.top >= compactFirst.bottom)

        // Scroll deep into the checklist past the nudge header
        composeTestRule.onNodeWithTag("rollover_checklist").performScrollToKey("rollover_item_roll-15")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_card_roll-15").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_universal_nudge").assertDoesNotExist()

        // Unfold to expanded width -> scroll position survives (does not reset to top nudge)
        composeTestRule.runOnUiThread { viewportSize = DpSize(1280.dp, 800.dp) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_card_roll-15").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_universal_nudge").assertDoesNotExist()

        // Fold back to compact width -> scroll position still survives
        composeTestRule.runOnUiThread { viewportSize = DpSize(411.dp, 915.dp) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_card_roll-15").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_universal_nudge").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w915dp-h411dp-xxhdpi")
    fun `compact height hides top bar subtitles on archive list settings and open source licenses`() {
        val harness = createHarnessWithArchivedAndPendingTasks()
        composeTestRule.setContent {
            harness.AppContent(defaultDarkTheme = false)
        }
        composeTestRule.waitForIdle()

        // Archive List
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Read-only journal snapshots").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Navigate back").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_back_button").performClick()
        composeTestRule.waitForIdle()

        // Settings
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Appearance, sync & privacy").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Navigate back").assertIsDisplayed()

        // Open-Source Licenses
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_about")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_open_source_licenses_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("licenses_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Third-party software & fonts").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Navigate back").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun `standard height displays top bar subtitles on archive list settings and open source licenses`() {
        val harness = createHarnessWithArchivedAndPendingTasks()
        composeTestRule.setContent {
            harness.AppContent(defaultDarkTheme = false)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Read-only journal snapshots").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_back_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Appearance, sync & privacy").assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_about")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_open_source_licenses_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Third-party software & fonts").assertIsDisplayed()
        composeTestRule.onNodeWithTag("licenses_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
    }

    private fun createHarnessWithArchivedAndPendingTasks(): SeshatUiTestHarness {
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)
        return SeshatUiTestHarness(
            today = LocalDate.of(2026, 11, 15),
            initialActiveMonth = nov,
            initialTasks =
                listOf(
                    Task(
                        id = "oct-1",
                        title = "Archived October task",
                        status = TaskStatus.DONE,
                        loggedDate = LocalDate.of(2026, 10, 14),
                        activeMonth = oct,
                        createdAt = Instant.parse("2026-10-14T10:00:00Z"),
                    ),
                    Task(
                        id = "nov-1",
                        title = "Active November task",
                        status = TaskStatus.OPEN,
                        loggedDate = LocalDate.of(2026, 11, 15),
                        activeMonth = nov,
                        createdAt = Instant.parse("2026-11-15T10:00:00Z"),
                    ),
                ),
            initialTheme = ThemePreference.LIGHT,
        )
    }
}
