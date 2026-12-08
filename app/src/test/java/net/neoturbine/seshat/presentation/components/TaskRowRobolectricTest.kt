package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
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
class TaskRowRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 11, 18)

    private fun sampleTask(
        id: String = "t-1",
        title: String = "Prepare weekly notes",
        status: TaskStatus = TaskStatus.OPEN,
        targetDate: LocalDate? = null,
        carryoverCount: Int = 0,
    ) = Task(
        id = id,
        title = title,
        status = status,
        loggedDate = today,
        activeMonth = YearMonth.from(today),
        targetDate = targetDate,
        carryoverCount = carryoverCount,
        originTaskId = if (carryoverCount > 0) "origin-$id" else null,
        resolvedAt = if (status != TaskStatus.OPEN) Instant.parse("2026-11-18T14:00:00Z") else null,
        createdAt = Instant.parse("2026-11-18T09:00:00Z"),
    )

    @Test
    fun `renders metadata pills and routes sighted taps to glyph toggle row edit and overflow menu`() {
        var toggleCount = 0
        var editCount = 0
        var crossOutCount = 0
        var deleteCount = 0

        val task =
            sampleTask(
                id = "t-rich",
                title = "Renew library card",
                targetDate = LocalDate.of(2026, 11, 22),
                carryoverCount = 2,
            )

        composeTestRule.setContent {
            SeshatTheme {
                TaskRow(
                    task = task,
                    today = today,
                    onToggleComplete = { toggleCount++ },
                    onEditClick = { editCount++ },
                    onToggleCrossOut = { crossOutCount++ },
                    onDelete = { deleteCount++ },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(
                "task_title_t-rich",
                useUnmergedTree = true,
            ).assertTextEquals("Renew library card")
        composeTestRule.onNodeWithTag("target_date_pill_t-rich", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("by Nov 22", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription("Carried over 2 months", useUnmergedTree = true)
            .assertIsDisplayed()

        // Tap bullet glyph -> toggles complete without opening editor
        composeTestRule.onNodeWithTag("task_glyph_t-rich", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, toggleCount)
        assertEquals(0, editCount)

        // Tap row body -> opens editor without toggling complete
        composeTestRule.onNodeWithTag("task_row_t-rich").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, editCount)
        assertEquals(1, toggleCount)

        // Overflow menu invokes Edit, Cross out, and Delete
        composeTestRule.onNodeWithTag("task_menu_t-rich", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_edit_t-rich").performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, editCount)

        composeTestRule.onNodeWithTag("task_menu_t-rich", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_cross_out_t-rich").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, crossOutCount)

        // Long-press on row also opens the overflow menu
        composeTestRule.onNodeWithTag("task_row_t-rich").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_delete_t-rich").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, deleteCount)
    }

    @Test
    fun `crossed out task glyph opens overflow menu with Restore to open label`() {
        var toggleCount = 0
        var crossOutCount = 0
        val crossed = sampleTask(id = "t-cross", title = "Skip optional errand", status = TaskStatus.CROSSED_OUT)

        composeTestRule.setContent {
            SeshatTheme {
                TaskRow(
                    task = crossed,
                    today = today,
                    onToggleComplete = { toggleCount++ },
                    onEditClick = {},
                    onToggleCrossOut = { crossOutCount++ },
                    onDelete = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        // Tapping glyph on crossed-out row opens context menu instead of toggling done
        composeTestRule.onNodeWithTag("task_glyph_t-cross", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, toggleCount)
        composeTestRule.onNodeWithText("Restore to open").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, crossOutCount)
    }
}
