package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.testutil.testTask
import net.neoturbine.seshat.ui.theme.SeshatTheme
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
}
