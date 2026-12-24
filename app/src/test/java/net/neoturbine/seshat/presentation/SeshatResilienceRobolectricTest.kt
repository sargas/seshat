package net.neoturbine.seshat.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableSharedFlow
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.presentation.journal.JournalEffect
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.SnackbarKind
import net.neoturbine.seshat.presentation.journal.UndoAction
import net.neoturbine.seshat.testutil.SeshatUiTestHarness
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SeshatResilienceRobolectricTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `rapid multi-tap snackbar replacement shows latest snackbar and dismisses on navigation`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 11, 27),
                initialTasks =
                    listOf(
                        Task(
                            id = "task-1",
                            title = "First rapid item",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 27),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                        Task(
                            id = "task-2",
                            title = "Second rapid item",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 27),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(200L),
                        ),
                    ),
            )

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Rapid multi-tap toggling while snackbar duration is active
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag("task_glyph_task-1", useUnmergedTree = true).performClick()
        composeTestRule.mainClock.advanceTimeBy(50L)
        composeTestRule.onNodeWithTag("task_glyph_task-2", useUnmergedTree = true).performClick()
        composeTestRule.mainClock.advanceTimeBy(50L)
        composeTestRule.onNodeWithTag("task_glyph_task-1", useUnmergedTree = true).performClick()
        composeTestRule.mainClock.advanceTimeBy(150L)

        // Latest snackbar ("Task reopened") replaces prior snackbars; Undo reverts only task-1 back to DONE
        composeTestRule.onNodeWithText("Task reopened").assertIsDisplayed()
        composeTestRule.onNodeWithText("Undo").performClick()
        composeTestRule.mainClock.advanceTimeBy(150L)

        assertEquals(
            TaskStatus.DONE,
            harness.taskRepository.store.value["task-1"]
                ?.status,
        )
        assertEquals(
            TaskStatus.DONE,
            harness.taskRepository.store.value["task-2"]
                ?.status,
        )

        // Trigger another snackbar, then navigate to Daily Reflection -> snackbar dismisses immediately
        composeTestRule.onNodeWithTag("task_glyph_task-2", useUnmergedTree = true).performClick()
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.onNodeWithText("Task reopened").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Task reopened").assertDoesNotExist()
    }

    @Test
    fun `daily reflection completed navigates to feed even when immediately followed by another effect`() {
        val effectsFlow = MutableSharedFlow<JournalEffect>(extraBufferCapacity = 4)
        var navigateToFeedCalls = 0
        lateinit var snackbarHostState: SnackbarHostState

        composeTestRule.setContent {
            snackbarHostState = remember { SnackbarHostState() }
            val snackbarController = rememberSeshatSnackbarController(snackbarHostState, rememberCoroutineScope())
            SeshatTheme {
                JournalEffectsHost(
                    journalEffects = effectsFlow,
                    snackbarController = snackbarController,
                    onNavigateToFeedTab = { navigateToFeedCalls++ },
                    onJournalIntent = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnUiThread {
            effectsFlow.tryEmit(
                JournalEffect.DailyReflectionCompleted(
                    undoAction =
                        UndoAction.RestoreDailyReflection(
                            markedDate = LocalDate.of(2026, 11, 27),
                            previousDate = null,
                        ),
                ),
            )
            effectsFlow.tryEmit(JournalEffect.ShowStorageError)
        }
        composeTestRule.mainClock.advanceTimeBy(100L)

        // Navigation executed outside activeSnackbarJob so the immediate follow-up effect could not cancel it
        assertEquals(1, navigateToFeedCalls)
        assertEquals(
            "Could not save change. Please try again.",
            snackbarHostState.currentSnackbarData?.visuals?.message,
        )

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.runOnUiThread { snackbarHostState.currentSnackbarData?.dismiss() }
        composeTestRule.waitForIdle()
        assertNull(snackbarHostState.currentSnackbarData)
    }

    @Test
    fun `undo snackbars use long duration for task mutations and daily reflection completion`() {
        val effectsFlow = MutableSharedFlow<JournalEffect>(extraBufferCapacity = 4)
        lateinit var snackbarHostState: SnackbarHostState

        composeTestRule.setContent {
            snackbarHostState = remember { SnackbarHostState() }
            val snackbarController = rememberSeshatSnackbarController(snackbarHostState, rememberCoroutineScope())
            SeshatTheme {
                JournalEffectsHost(
                    journalEffects = effectsFlow,
                    snackbarController = snackbarController,
                    onNavigateToFeedTab = {},
                    onJournalIntent = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnUiThread {
            effectsFlow.tryEmit(
                JournalEffect.ShowUndoSnackbar(
                    kind = SnackbarKind.TASK_DELETED,
                    undoAction =
                        UndoAction.RevertTaskStatus(
                            taskId = "task-1",
                            activeMonth = YearMonth.of(2026, 11),
                            previousStatus = TaskStatus.OPEN,
                            previousResolvedAt = null,
                        ),
                ),
            )
        }
        composeTestRule.mainClock.advanceTimeBy(100L)

        assertEquals(
            "Task deleted",
            snackbarHostState.currentSnackbarData?.visuals?.message,
        )
        assertEquals(
            SnackbarDuration.Long,
            snackbarHostState.currentSnackbarData?.visuals?.duration,
        )

        composeTestRule.runOnUiThread {
            effectsFlow.tryEmit(
                JournalEffect.DailyReflectionCompleted(
                    undoAction =
                        UndoAction.RestoreDailyReflection(
                            markedDate = LocalDate.of(2026, 11, 27),
                            previousDate = null,
                        ),
                ),
            )
        }
        composeTestRule.mainClock.advanceTimeBy(100L)

        assertEquals(
            "Daily reflection complete",
            snackbarHostState.currentSnackbarData?.visuals?.message,
        )
        assertEquals(
            SnackbarDuration.Long,
            snackbarHostState.currentSnackbarData?.visuals?.duration,
        )

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.runOnUiThread { snackbarHostState.currentSnackbarData?.dismiss() }
        composeTestRule.waitForIdle()
        assertNull(snackbarHostState.currentSnackbarData)
    }

    @Test
    fun `daily reflection completion keeps undo snackbar on feed and dismisses it when leaving feed`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 11, 27),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Review weekly notes",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 26),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(250L)

        // Navigated back to Feed and preserved the completion snackbar
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Daily reflection complete").assertIsDisplayed()

        // Navigating away from Feed (e.g., to Daily Reflection) dismisses the snackbar
        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Daily reflection complete").assertDoesNotExist()
    }

    @Test
    fun `repeated rotation preserves state across all secondary screens`() {
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 12, 2),
                initialTasks =
                    listOf(
                        Task(
                            id = "oct-done",
                            title = "Archived October entry",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 10, 14),
                            activeMonth = oct,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                        Task(
                            id = "nov-open",
                            title = "Carry over November task",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 20),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(200L),
                        ),
                    ),
            )
        val restorationTester = StateRestorationTester(composeTestRule)
        var viewportSize by mutableStateOf(PORTRAIT_SIZE)

        restorationTester.setContent {
            SeshatTheme {
                Box(modifier = Modifier.size(viewportSize)) {
                    SeshatApp(
                        viewModelFactory = harness.viewModelFactory,
                        viewModel = harness.journalViewModel,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        fun rotateRepeatedly() {
            repeat(2) {
                composeTestRule.runOnUiThread {
                    viewportSize = if (viewportSize == PORTRAIT_SIZE) LANDSCAPE_SIZE else PORTRAIT_SIZE
                }
                restorationTester.emulateSavedInstanceStateRestore()
                composeTestRule.waitForIdle()
            }
        }

        // 1. Daily Reflection screen
        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        rotateRepeatedly()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Carry over November task").assertIsDisplayed()

        // 2. Monthly Reflection screen (with in-progress triage selection)
        composeTestRule.onNodeWithTag("nav_tab_feed").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_choice_carry_nov-open").performClick()
        composeTestRule.waitForIdle()
        rotateRepeatedly()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()

        // Return to Feed before visiting Archive & Settings
        composeTestRule.onNodeWithTag("rollover_back_button").performClick()
        composeTestRule.waitForIdle()

        // 3. Past Months Archive list screen
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        rotateRepeatedly()
        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").assertIsDisplayed()

        // 4. Past Months Archive detail screen
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_screen").assertIsDisplayed()
        rotateRepeatedly()
        composeTestRule.onNodeWithTag("archive_month_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_detail_month_header").assertTextContains("October 2026")
        composeTestRule.onNodeWithText("Archived October entry", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(1, harness.taskRepository.activeMonthDetailSubscriptions)

        // Return to Feed before visiting Settings
        composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_back_button").performClick()
        composeTestRule.waitForIdle()

        // 5. Settings screen (with sign-out confirmation dialog open)
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_durability")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sign_out_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sign_out_dialog").assertIsDisplayed()
        rotateRepeatedly()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_sign_out_dialog").assertIsDisplayed()
    }

    @Test
    fun `multi-year archive scroll and detail navigation stay resilient across state restoration`() {
        val activeMonth = YearMonth.of(2026, 11)
        val closedMonths = (1..24).map { offset -> activeMonth.minusMonths(offset.toLong()) }
        val multiYearTasks =
            closedMonths.flatMapIndexed { index, month ->
                listOf(
                    Task(
                        id = "done-$month",
                        title = "Completed entry for $month",
                        status = TaskStatus.DONE,
                        loggedDate = month.atDay(10),
                        activeMonth = month,
                        createdAt = Instant.ofEpochMilli(1_000L + index * 2L),
                    ),
                    Task(
                        id = "migrated-$month",
                        title = "Migrated entry for $month",
                        status = TaskStatus.MIGRATED,
                        loggedDate = month.atDay(15),
                        activeMonth = month,
                        createdAt = Instant.ofEpochMilli(1_001L + index * 2L),
                    ),
                )
            }
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = activeMonth,
                today = LocalDate.of(2026, 11, 27),
                initialTasks = multiYearTasks,
            )
        val restorationTester = StateRestorationTester(composeTestRule)

        restorationTester.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()

        // Newest closed month (2026-10) is visible at the top
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").assertIsDisplayed()

        // Scroll across 2026 -> 2025 -> 2024 down to November 2024
        composeTestRule
            .onNodeWithTag("archive_month_list")
            .performScrollToKey("archive_summary_2024-11")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_card_2024-11").assertIsDisplayed()

        // State restoration preserves the scrolled multi-year archive position
        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2024-11").assertIsDisplayed()

        // Open November 2024 detail, verify contents, and return cleanly
        composeTestRule.onNodeWithTag("archive_month_card_2024-11").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_detail_month_header").assertTextContains("November 2024")
        composeTestRule.onNodeWithText("Completed entry for 2024-11", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(1, harness.taskRepository.activeMonthDetailSubscriptions)

        composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()

        // Scroll to mid-2025 month and verify it opens cleanly too
        composeTestRule
            .onNodeWithTag("archive_month_list")
            .performScrollToKey("archive_summary_2025-06")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_card_2025-06").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_detail_month_header").assertTextContains("June 2025")
        composeTestRule.onNodeWithText("Completed entry for 2025-06", useUnmergedTree = true).assertIsDisplayed()

        composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_back_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, harness.taskRepository.activeMonthDetailSubscriptions)
    }

    @Test
    fun `process death restores open task editor with unsaved draft via SavedStateHandle and StateRestorationTester`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 11, 27),
                initialTasks =
                    listOf(
                        Task(
                            id = "edit-1",
                            title = "Original task title",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 27),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )
        val restorationTester = StateRestorationTester(composeTestRule)

        restorationTester.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Open task editor and type an unsaved draft edit
        composeTestRule.onNodeWithTag("task_row_edit-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_title_input").performTextClearance()
        composeTestRule.onNodeWithTag("editor_title_input").performTextInput("Unsaved draft across process death")
        composeTestRule.waitForIdle()

        // Simulate full process death: recreate JournalViewModel from its SavedStateHandle and restore Compose state
        harness.simulateProcessDeathForJournalViewModel()
        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        // Editor reopens automatically with the unsaved draft intact
        composeTestRule
            .onNodeWithTag("editor_title_input")
            .assertIsDisplayed()
            .assertTextContains("Unsaved draft across process death")

        // Saving commits the restored draft cleanly
        composeTestRule.onNodeWithTag("editor_save_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Unsaved draft across process death").assertIsDisplayed()
        assertEquals(
            "Unsaved draft across process death",
            harness.taskRepository.store.value["edit-1"]
                ?.title,
        )
    }

    @Test
    fun `process death restores unfinished quick capture draft quietly and clears it after submit`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            SeshatUiTestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 11, 27),
            )
        val restorationTester = StateRestorationTester(composeTestRule)

        restorationTester.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Type an unfinished Quick Capture draft and simulate background interruption flush
        composeTestRule
            .onNodeWithTag("quick_capture_input")
            .performTextInput("Call pharmacy before 5pm")
        harness.journalViewModel.onIntent(JournalIntent.FlushCaptureDraft)
        composeTestRule.waitForIdle()
        assertEquals("Call pharmacy before 5pm", harness.quickCaptureDraftRepository.currentDraft)

        // Simulate full process death: fresh JournalViewModel + Compose restoration
        harness.simulateProcessDeathForJournalViewModel()
        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        // Unfinished draft restores quietly into Quick Capture
        composeTestRule
            .onNodeWithTag("quick_capture_input")
            .assertIsDisplayed()
            .assertTextContains("Call pharmacy before 5pm")

        // Submitting creates the task and clears the persisted local draft
        composeTestRule.onNodeWithTag("quick_capture_submit_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Call pharmacy before 5pm", useUnmergedTree = true).assertIsDisplayed()
        assertEquals("", harness.quickCaptureDraftRepository.currentDraft)
    }

    private companion object {
        val PORTRAIT_SIZE = DpSize(412.dp, 915.dp)
        val LANDSCAPE_SIZE = DpSize(915.dp, 412.dp)
    }
}
