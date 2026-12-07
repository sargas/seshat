package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `consolidates TalkBack focus stops to one per row and exposes status-specific semantics`() {
        var toggledId: String? = null
        var editedId: String? = null
        val openTask = sampleTask(id = "open", title = "Open item", status = TaskStatus.OPEN, carryoverCount = 1)
        val doneTask = sampleTask(id = "done", title = "Done item", status = TaskStatus.DONE)
        val crossedTask = sampleTask(id = "cross", title = "Crossed item", status = TaskStatus.CROSSED_OUT)

        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                Column {
                    listOf(openTask, doneTask, crossedTask).forEach { task ->
                        TaskRow(
                            task = task,
                            today = today,
                            onToggleComplete = { toggledId = task.id },
                            onEditClick = { editedId = task.id },
                            onToggleCrossOut = {},
                            onDelete = {},
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Single merged semantics node per row
        val openNode = composeTestRule.onNodeWithTag("task_row_open").fetchSemanticsNode()
        assertTrue(openNode.children.isEmpty())
        assertEquals(Role.Checkbox, openNode.config[SemanticsProperties.Role])
        assertEquals(ToggleableState.Off, openNode.config[SemanticsProperties.ToggleableState])
        assertEquals("Open", openNode.config[SemanticsProperties.StateDescription])
        assertEquals("Mark done", openNode.config[SemanticsActions.OnClick].label)
        assertTrue(openNode.config[SemanticsActions.OnClick].action?.invoke() == true)
        assertEquals("open", toggledId)
        assertEquals(
            listOf("Edit", "Cross out", "Delete"),
            openNode.config[SemanticsActions.CustomActions].map { it.label },
        )

        val doneNode = composeTestRule.onNodeWithTag("task_row_done").fetchSemanticsNode()
        assertTrue(doneNode.children.isEmpty())
        composeTestRule
            .onNodeWithTag("task_row_done")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Completed"))
        assertEquals("Reopen", doneNode.config[SemanticsActions.OnClick].label)

        val crossedNode = composeTestRule.onNodeWithTag("task_row_cross").fetchSemanticsNode()
        assertTrue(crossedNode.children.isEmpty())
        assertEquals(Role.Button, crossedNode.config[SemanticsProperties.Role])
        assertFalse(SemanticsProperties.ToggleableState in crossedNode.config)
        assertEquals("Edit", crossedNode.config[SemanticsActions.OnClick].label)
        assertTrue(crossedNode.config[SemanticsActions.OnClick].action?.invoke() == true)
        assertEquals("cross", editedId)
        assertEquals(
            listOf("Restore to open", "Delete"),
            crossedNode.config[SemanticsActions.CustomActions].map { it.label },
        )

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }
}
