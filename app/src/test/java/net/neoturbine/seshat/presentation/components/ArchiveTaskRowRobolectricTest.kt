package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.testutil.testTask
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class ArchiveTaskRowRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `renders read-only glyphs and metadata pills for all task statuses`() {
        val archivedDate = LocalDate.of(2026, 10, 12)
        val archivedMonth = YearMonth.of(2026, 10)
        val done =
            testTask(
                id = "done",
                title = "File receipts",
                status = TaskStatus.DONE,
                loggedDate = archivedDate,
                activeMonth = archivedMonth,
            )
        val crossed =
            testTask(
                id = "crossed",
                title = "Drop old hobby",
                status = TaskStatus.CROSSED_OUT,
                loggedDate = archivedDate,
                activeMonth = archivedMonth,
            )
        val migrated =
            testTask(
                id = "migrated",
                title = "Renew passport",
                status = TaskStatus.MIGRATED,
                loggedDate = archivedDate,
                activeMonth = archivedMonth,
                targetDate = LocalDate.of(2026, 11, 20),
                carryoverCount = 3,
            )
        val open =
            testTask(
                id = "open",
                title = "Legacy open note",
                status = TaskStatus.OPEN,
                loggedDate = archivedDate,
                activeMonth = archivedMonth,
            )

        composeTestRule.setContent {
            SeshatTheme {
                Column {
                    listOf(done, crossed, migrated, open).forEach { task ->
                        ArchiveTaskRow(task = task)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Visual glyphs in unmerged tree
        composeTestRule.onNodeWithTag("archive_task_glyph_done", useUnmergedTree = true).assertTextEquals("x")
        composeTestRule.onNodeWithTag("archive_task_glyph_crossed", useUnmergedTree = true).assertTextEquals("•")
        composeTestRule.onNodeWithTag("archive_task_glyph_migrated", useUnmergedTree = true).assertTextEquals(">")
        composeTestRule.onNodeWithTag("archive_task_glyph_open", useUnmergedTree = true).assertTextEquals("•")

        // Optional metadata pills
        composeTestRule.onNodeWithText("by Nov 20", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription("Carried over 3 months", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun `migrated archive task omits strikethrough while done and crossed out keep strikethrough`() {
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
                    title = "Drop hobby",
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
                ),
            )
        composeTestRule.setContent {
            SeshatTheme {
                Column { tasks.forEach { ArchiveTaskRow(task = it) } }
            }
        }
        composeTestRule.waitForIdle()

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
