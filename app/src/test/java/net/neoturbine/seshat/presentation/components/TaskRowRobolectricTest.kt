package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.get
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.testutil.testTask
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class TaskRowRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 11, 18)

    @Test
    fun `renders metadata pills and routes sighted taps to glyph toggle row edit and overflow menu`() {
        var toggleCount = 0
        var editCount = 0
        var crossOutCount = 0
        var deleteCount = 0

        val task =
            testTask(
                id = "t-rich",
                title = "Renew library card",
                loggedDate = today,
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
        val crossed =
            testTask(
                id = "t-cross",
                title = "Skip optional errand",
                status = TaskStatus.CROSSED_OUT,
                loggedDate = today,
                resolvedAt = Instant.parse("2026-11-18T14:00:00Z"),
            )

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
    fun `CarryoverPill switches between compact accessible badge and verbose text pill`() {
        var defaultContainerColor = Color.Unspecified
        var customContainerColor = Color.Unspecified
        composeTestRule.setContent {
            SeshatTheme(darkTheme = false) {
                defaultContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                customContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                Column {
                    CarryoverPill(
                        carryoverCount = 2,
                        modifier = Modifier.testTag("compact_pill"),
                    )
                    CarryoverPill(
                        carryoverCount = 2,
                        verbose = true,
                        containerColor = customContainerColor,
                        modifier = Modifier.testTag("verbose_pill"),
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Compact pill exposes full description on Surface and clears abbreviated text ("2 mo") semantics
        composeTestRule.onNodeWithTag("compact_pill").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Carried over 2 months")),
        )
        composeTestRule.onNodeWithText("2 mo", useUnmergedTree = true).assertDoesNotExist()

        // Verbose pill exposes readable text directly without duplicating contentDescription
        composeTestRule.onNodeWithTag("verbose_pill").assert(
            SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription),
        )
        composeTestRule.onNodeWithText("Carried over 2 months").assertIsDisplayed()

        // Custom containerColor is applied to the verbose pill surface and differs from default
        val compactBitmap = composeTestRule.onNodeWithTag("compact_pill").captureToImage().asAndroidBitmap()
        val verboseBitmap = composeTestRule.onNodeWithTag("verbose_pill").captureToImage().asAndroidBitmap()
        val compactBg = Color(compactBitmap[compactBitmap.width / 2, 1])
        val verboseBg = Color(verboseBitmap[verboseBitmap.width / 2, 1])
        assertEquals(defaultContainerColor, compactBg)
        assertEquals(customContainerColor, verboseBg)
        assertNotEquals(compactBg, verboseBg)
    }
}
