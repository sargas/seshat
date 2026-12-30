package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.testutil.testTask
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class TaskEditorBottomSheetRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `edits title, clamps max length, manages target date, and handles lifecycle actions across task states`() {
        var currentTask by mutableStateOf(
            testTask(
                id = "edit-1",
                title = "Draft quarterly notes",
                loggedDate = LocalDate.of(2026, 11, 18),
                targetDate = LocalDate.of(2026, 12, 5),
            ),
        )
        var savedTitle: String? = null
        var savedDate: LocalDate? = LocalDate.of(2026, 1, 1)
        var dismissCount = 0
        var crossOutCount = 0
        var deleteCount = 0

        composeTestRule.setContent {
            SeshatTheme {
                TaskEditorBottomSheet(
                    task = currentTask,
                    onDismiss = { dismissCount++ },
                    onSave = { title, date ->
                        savedTitle = title
                        savedDate = date
                    },
                    onToggleCrossOut = { crossOutCount++ },
                    onDelete = { deleteCount++ },
                )
            }
        }
        composeTestRule.waitForIdle()

        // Phase 1: open task with target date — blank guard, cancel DatePicker, clear date, save, and dismiss
        composeTestRule.onNodeWithTag("editor_sheet_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_target_date_button").assertTextContains("by Dec 5, 2026")
        composeTestRule.onNodeWithTag("editor_clear_date_button").assertIsDisplayed()

        composeTestRule.onNodeWithTag("editor_title_input").performTextClearance()
        composeTestRule.onNodeWithTag("editor_title_input").performTextInput("   ")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_save_button").performScrollTo().assertIsNotEnabled()

        composeTestRule.onNodeWithTag("editor_title_input").performTextClearance()
        composeTestRule.onNodeWithTag("editor_title_input").performTextInput("Finalize quarterly notes")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("editor_target_date_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("date_picker_cancel_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("editor_clear_date_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_clear_date_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("editor_target_date_button").assertTextContains("Set target date")

        composeTestRule
            .onNodeWithTag("editor_save_button")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals("Finalize quarterly notes", savedTitle)
        assertNull(savedDate)

        composeTestRule.onNodeWithTag("editor_cancel_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount)

        // Phase 2: crossed-out task without target date — Restore label and lifecycle callbacks
        composeTestRule.runOnUiThread {
            currentTask =
                testTask(
                    id = "edit-2",
                    title = "Draft quarterly notes",
                    status = TaskStatus.CROSSED_OUT,
                    loggedDate = LocalDate.of(2026, 11, 18),
                )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("editor_clear_date_button").assertDoesNotExist()
        composeTestRule.onNodeWithText("Restore to open").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_cross_out_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("editor_delete_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, crossOutCount)
        assertEquals(1, deleteCount)

        // Phase 3: confirm DatePicker selection and clamp oversized title to MAX_TITLE_LENGTH
        composeTestRule.runOnUiThread {
            currentTask =
                testTask(
                    id = "edit-3",
                    title = "Short",
                    loggedDate = LocalDate.of(2026, 11, 18),
                    targetDate = LocalDate.of(2026, 12, 12),
                )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("editor_target_date_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("date_picker_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("editor_title_input").performTextClearance()
        composeTestRule.onNodeWithTag("editor_title_input").performTextInput("x".repeat(Task.MAX_TITLE_LENGTH + 25))
        composeTestRule.onNodeWithTag("editor_save_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(Task.MAX_TITLE_LENGTH, savedTitle?.length)
        assertEquals(LocalDate.of(2026, 12, 12), savedDate)
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 2.0f)
    fun `stacks lifecycle buttons vertically at 2x font scale and shows Cross out for open tasks`() {
        var crossOutClicks = 0
        var deleteClicks = 0

        composeTestRule.setContent {
            SeshatTheme {
                TaskEditorBottomSheet(
                    task =
                        testTask(
                            id = "edit-large-1",
                            title = "Review quarterly budget",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 18),
                        ),
                    onDismiss = {},
                    onSave = { _, _ -> },
                    onToggleCrossOut = { crossOutClicks++ },
                    onDelete = { deleteClicks++ },
                )
            }
        }
        composeTestRule.waitForIdle()

        val crossOutBounds =
            composeTestRule
                .onNodeWithTag("editor_cross_out_button")
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextContains("Cross out")
                .getUnclippedBoundsInRoot()
        val deleteBounds =
            composeTestRule
                .onNodeWithTag("editor_delete_button")
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextContains("Delete")
                .getUnclippedBoundsInRoot()
        assertTrue(
            "Expected delete button below cross-out button at 2x font scale",
            deleteBounds.top >= crossOutBounds.bottom,
        )

        composeTestRule.onNodeWithTag("editor_cross_out_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("editor_delete_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, crossOutClicks)
        assertEquals(1, deleteClicks)
    }
}
