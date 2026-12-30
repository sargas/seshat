package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.presentation.rollover.RolloverDraftChoice
import net.neoturbine.seshat.presentation.rollover.RolloverTriageItem
import net.neoturbine.seshat.testutil.testTask
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class RolloverTriageCardRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 12, 2)

    @Test
    fun `shows context pills selects choices and expands inline editor with blank error and date actions`() {
        var item by mutableStateOf(
            RolloverTriageItem(
                task =
                    testTask(
                        id = "roll-1",
                        title = "Review annual insurance",
                        loggedDate = LocalDate.of(2026, 11, 5),
                        targetDate = LocalDate.of(2026, 12, 15),
                        carryoverCount = 2,
                    ),
                selectedChoice = null,
                editedTitle = "Review annual insurance",
                editedTargetDate = LocalDate.of(2026, 12, 15),
            ),
        )
        var datePickerOpens = 0
        var clearDateCalls = 0

        composeTestRule.setContent {
            SeshatTheme {
                RolloverTriageCard(
                    item = item,
                    today = today,
                    onSelectChoice = { choice -> item = item.copy(selectedChoice = choice) },
                    onEditedTitleChange = { text -> item = item.copy(editedTitle = text) },
                    onOpenDatePicker = { datePickerOpens++ },
                    onClearTargetDate = {
                        clearDateCalls++
                        item = item.copy(editedTargetDate = null)
                    },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("rollover_task_title_roll-1").assertTextContains("Review annual insurance")
        composeTestRule.onNodeWithText("Logged Nov 5").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_history_badge_roll-1").assertIsDisplayed()
        composeTestRule.onNodeWithText("Carried over 2 months").assertIsDisplayed()
        composeTestRule.onNodeWithText("by Dec 15").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_edit_input_roll-1").assertDoesNotExist()
        composeTestRule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
            .assertExists()

        // Selecting Carry Over updates selection without expanding inline editor
        composeTestRule.onNodeWithTag("rollover_choice_carry_roll-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_choice_carry_roll-1").assertIsSelected()
        composeTestRule.onNodeWithTag("rollover_edit_input_roll-1").assertDoesNotExist()

        // Selecting Edit & Carry expands inline editor with helper text and target date controls
        composeTestRule.onNodeWithTag("rollover_choice_edit_roll-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_edit_input_roll-1").assertIsDisplayed()
        composeTestRule.onNodeWithText("Original entry stays preserved in archive.").assertIsDisplayed()

        // Blank edited title displays validation error copy
        composeTestRule.onNodeWithTag("rollover_edit_input_roll-1").performTextClearance()
        composeTestRule.onNodeWithTag("rollover_edit_input_roll-1").performTextInput("   ")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Enter a task title to carry forward").assertIsDisplayed()

        // Oversized input clamps to Task.MAX_TITLE_LENGTH
        composeTestRule.onNodeWithTag("rollover_edit_input_roll-1").performTextClearance()
        composeTestRule
            .onNodeWithTag("rollover_edit_input_roll-1")
            .performTextInput("z".repeat(Task.MAX_TITLE_LENGTH + 15))
        composeTestRule.waitForIdle()
        assertEquals(Task.MAX_TITLE_LENGTH, item.editedTitle.length)

        // Date picker & clear date buttons invoke callbacks
        composeTestRule.onNodeWithTag("rollover_edit_target_date_button_roll-1").performClick()
        composeTestRule.onNodeWithTag("rollover_edit_clear_date_button_roll-1").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, datePickerOpens)
        assertEquals(1, clearDateCalls)
        composeTestRule.onNodeWithTag("rollover_edit_clear_date_button_roll-1").assertDoesNotExist()

        // Switching to Mark done / Cross out collapses inline editor
        composeTestRule.onNodeWithTag("rollover_choice_done_roll-1").performClick()
        composeTestRule.waitForIdle()
        assertEquals(RolloverDraftChoice.MARK_DONE, item.selectedChoice)
        composeTestRule.onNodeWithTag("rollover_edit_input_roll-1").assertDoesNotExist()

        composeTestRule.onNodeWithTag("rollover_choice_cross_roll-1").performClick()
        composeTestRule.waitForIdle()
        assertEquals(RolloverDraftChoice.CROSS_OUT, item.selectedChoice)
    }

    @Test
    fun `omits past target date pill and carryover badge for fresh tasks`() {
        val pastTask =
            testTask(
                id = "roll-past",
                title = "Review annual insurance",
                loggedDate = LocalDate.of(2026, 11, 5),
                targetDate = LocalDate.of(2026, 11, 20),
                carryoverCount = 0,
            )

        composeTestRule.setContent {
            SeshatTheme {
                RolloverTriageCard(
                    item = RolloverTriageItem(task = pastTask),
                    today = today,
                    onSelectChoice = {},
                    onEditedTitleChange = {},
                    onOpenDatePicker = {},
                    onClearTargetDate = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("rollover_history_badge_roll-past").assertDoesNotExist()
        composeTestRule.onNodeWithText("by Nov 20").assertDoesNotExist()
    }

    @Test
    fun `renders distinct glyphs and title styling for every rollover selection without leaking glyphs to TalkBack`() {
        var item by mutableStateOf(
            RolloverTriageItem(
                task =
                    testTask(
                        id = "roll-1",
                        title = "Review annual insurance",
                        loggedDate = LocalDate.of(2026, 11, 5),
                        targetDate = LocalDate.of(2026, 12, 15),
                        carryoverCount = 2,
                    ),
                selectedChoice = null,
                editedTitle = "Review annual insurance",
                editedTargetDate = LocalDate.of(2026, 12, 15),
            ),
        )

        composeTestRule.setContent {
            SeshatTheme(darkTheme = false) {
                RolloverTriageCard(
                    item = item,
                    today = today,
                    onSelectChoice = { choice -> item = item.copy(selectedChoice = choice) },
                    onEditedTitleChange = { text -> item = item.copy(editedTitle = text) },
                    onOpenDatePicker = {},
                    onClearTargetDate = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        // Undecided: open bullet glyph (hidden from merged TalkBack tree), crisp medium ink, no strikethrough
        composeTestRule.onNodeWithTag("rollover_task_glyph_roll-1").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_task_glyph_roll-1", useUnmergedTree = true).assertTextEquals("•")
        val undecidedStyle =
            composeTestRule
                .onNodeWithTag(
                    "rollover_task_title_roll-1",
                ).textLayoutResult()
                .layoutInput.style
        assertEquals(TextDecoration.None, undecidedStyle.textDecoration)
        assertEquals(FontWeight.Medium, undecidedStyle.fontWeight)

        // Carry over: migrated chevron glyph, crisp medium ink, no strikethrough
        composeTestRule.onNodeWithTag("rollover_choice_carry_roll-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_task_glyph_roll-1").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_task_glyph_roll-1", useUnmergedTree = true).assertTextEquals(">")
        val carryStyle =
            composeTestRule
                .onNodeWithTag(
                    "rollover_task_title_roll-1",
                ).textLayoutResult()
                .layoutInput.style
        assertEquals(TextDecoration.None, carryStyle.textDecoration)
        assertEquals(FontWeight.Medium, carryStyle.fontWeight)
        assertEquals(undecidedStyle.color, carryStyle.color)

        // Edit & carry: migrated chevron glyph, crisp medium ink, no strikethrough
        composeTestRule.onNodeWithTag("rollover_choice_edit_roll-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_task_glyph_roll-1", useUnmergedTree = true).assertTextEquals(">")
        val editStyle =
            composeTestRule
                .onNodeWithTag("rollover_task_title_roll-1")
                .textLayoutResult()
                .layoutInput.style
        assertEquals(TextDecoration.None, editStyle.textDecoration)
        assertEquals(FontWeight.Medium, editStyle.fontWeight)
        assertEquals(undecidedStyle.color, editStyle.color)

        // Mark done: 'x' glyph, faded normal ink with strikethrough
        composeTestRule.onNodeWithTag("rollover_choice_done_roll-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_task_glyph_roll-1").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_task_glyph_roll-1", useUnmergedTree = true).assertTextEquals("x")
        val doneStyle =
            composeTestRule
                .onNodeWithTag("rollover_task_title_roll-1")
                .textLayoutResult()
                .layoutInput.style
        assertEquals(TextDecoration.LineThrough, doneStyle.textDecoration)
        assertEquals(FontWeight.Normal, doneStyle.fontWeight)
        assertNotEquals(undecidedStyle.color, doneStyle.color)

        // Cross out: '•' glyph, faded normal ink with strikethrough matching Mark done ink
        composeTestRule.onNodeWithTag("rollover_choice_cross_roll-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_task_glyph_roll-1").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_task_glyph_roll-1", useUnmergedTree = true).assertTextEquals("•")
        val crossStyle =
            composeTestRule
                .onNodeWithTag(
                    "rollover_task_title_roll-1",
                ).textLayoutResult()
                .layoutInput.style
        assertEquals(TextDecoration.LineThrough, crossStyle.textDecoration)
        assertEquals(FontWeight.Normal, crossStyle.fontWeight)
        assertEquals(doneStyle.color, crossStyle.color)
    }

    @Test
    fun `RolloverCommitBar animates CommitErrorBanner exit instead of snapping out immediately`() {
        var hasCommitError by mutableStateOf(true)
        composeTestRule.setContent {
            SeshatTheme {
                RolloverCommitBar(
                    state =
                        RolloverCommitBarState(
                            canCommit = true,
                            isCommitting = false,
                            hasCommitError = hasCommitError,
                            targetMonthName = "December",
                        ),
                    onCommit = {},
                    onDismissError = { hasCommitError = false },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_error_banner").assertIsDisplayed()
        val initialButtonTop = composeTestRule.onNodeWithTag("rollover_commit_button").getUnclippedBoundsInRoot().top

        composeTestRule.mainClock.autoAdvance = false
        try {
            composeTestRule.onNodeWithTag("rollover_error_dismiss_button").performClick()
            assertFalse(hasCommitError)
            composeTestRule.runOnUiThread { Snapshot.sendApplyNotifications() }
            composeTestRule.mainClock.advanceTimeByFrame()
            composeTestRule.mainClock.advanceTimeBy(100L)
            composeTestRule.onNodeWithTag("rollover_error_banner").assertExists()
            val midButtonTop = composeTestRule.onNodeWithTag("rollover_commit_button").getUnclippedBoundsInRoot().top
            assertTrue(
                "Expected commit button ($midButtonTop) to animate upward from $initialButtonTop",
                midButtonTop < initialButtonTop,
            )
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_error_banner").assertDoesNotExist()
    }

    private fun SemanticsNodeInteraction.textLayoutResult(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult]
        assertTrue(action.action?.invoke(results) == true)
        return results.single()
    }
}
