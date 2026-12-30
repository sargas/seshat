package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.graphics.get
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.testutil.testTask
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

    @Test
    fun `ArchiveTaskRow renders read-only glyphs, strikethrough rules, and metadata pills for all statuses`() {
        val archivedDate = LocalDate.of(2026, 10, 12)
        val archivedMonth = YearMonth.of(2026, 10)
        val tasks =
            listOf(
                testTask(
                    id = "done",
                    title = "File receipts",
                    status = TaskStatus.DONE,
                    loggedDate = archivedDate,
                    activeMonth = archivedMonth,
                ),
                testTask(
                    id = "crossed",
                    title = "Drop old hobby",
                    status = TaskStatus.CROSSED_OUT,
                    loggedDate = archivedDate,
                    activeMonth = archivedMonth,
                ),
                testTask(
                    id = "migrated",
                    title = "Renew passport",
                    status = TaskStatus.MIGRATED,
                    loggedDate = archivedDate,
                    activeMonth = archivedMonth,
                    targetDate = LocalDate.of(2026, 11, 20),
                    carryoverCount = 3,
                ),
                testTask(
                    id = "open",
                    title = "Legacy open note",
                    status = TaskStatus.OPEN,
                    loggedDate = archivedDate,
                    activeMonth = archivedMonth,
                ),
            )

        composeTestRule.setContent {
            SeshatTheme {
                Column { tasks.forEach { ArchiveTaskRow(task = it) } }
            }
        }
        composeTestRule.waitForIdle()

        // Visual glyphs in unmerged tree
        composeTestRule.onNodeWithTag("archive_task_glyph_done", useUnmergedTree = true).assertTextEquals("x")
        composeTestRule.onNodeWithTag("archive_task_glyph_crossed", useUnmergedTree = true).assertTextEquals("•")
        composeTestRule.onNodeWithTag("archive_task_glyph_migrated", useUnmergedTree = true).assertTextEquals(">")
        composeTestRule.onNodeWithTag("archive_task_glyph_open", useUnmergedTree = true).assertTextEquals("•")

        // Strikethrough applied to done/crossed out, omitted on migrated
        assertEquals(
            TextDecoration.LineThrough,
            composeTestRule
                .onNodeWithTag("archive_task_title_done", useUnmergedTree = true)
                .textLayoutResult()
                .layoutInput.style.textDecoration,
        )
        assertEquals(
            TextDecoration.LineThrough,
            composeTestRule
                .onNodeWithTag("archive_task_title_crossed", useUnmergedTree = true)
                .textLayoutResult()
                .layoutInput.style.textDecoration,
        )
        assertEquals(
            TextDecoration.None,
            composeTestRule
                .onNodeWithTag("archive_task_title_migrated", useUnmergedTree = true)
                .textLayoutResult()
                .layoutInput.style.textDecoration,
        )

        // Optional metadata pills
        composeTestRule.onNodeWithText("by Nov 20", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription("Carried over 3 months", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi", fontScale = 2.0f)
    fun `taskFirstLineMetrics scales slotHeight and padding accurately at 2x font scale`() {
        lateinit var compactSlotMetrics: TaskFirstLineMetrics
        lateinit var archiveSlotMetrics: TaskFirstLineMetrics
        val task =
            testTask(
                id = "scaled",
                title = "Scaled archive entry",
                status = TaskStatus.MIGRATED,
                loggedDate = LocalDate.of(2026, 10, 12),
                activeMonth = YearMonth.of(2026, 10),
            )
        composeTestRule.setContent {
            SeshatTheme {
                compactSlotMetrics = taskFirstLineMetrics(minSlotHeight = 20.dp)
                archiveSlotMetrics = taskFirstLineMetrics(minSlotHeight = 40.dp)
                ArchiveTaskRow(task = task)
            }
        }
        composeTestRule.waitForIdle()

        // Android 14+ non-linear 2x font scaling scales 23.sp bodyLarge lineHeight well past 23.dp
        assertTrue(
            "Expected scaled lineHeight (${compactSlotMetrics.slotHeight}) > 30.dp at 2x font scale",
            compactSlotMetrics.slotHeight > 30.dp,
        )
        assertEquals(0.dp, compactSlotMetrics.textTopPadding)
        assertTrue(archiveSlotMetrics.slotHeight >= 40.dp)
        assertTrue(archiveSlotMetrics.textTopPadding < 8.5.dp)
        composeTestRule.onNodeWithTag("archive_task_glyph_scaled", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_task_title_scaled", useUnmergedTree = true).assertIsDisplayed()
    }

    private fun SemanticsNodeInteraction.textLayoutResult(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult]
        assertTrue(action.action?.invoke(results) == true)
        return results.single()
    }
}
