package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.ui.theme.SeshatTheme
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
class ArchiveTaskRowRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private fun archivedTask(
        id: String,
        title: String,
        status: TaskStatus,
        targetDate: LocalDate? = null,
        carryoverCount: Int = 0,
    ) = Task(
        id = id,
        title = title,
        status = status,
        loggedDate = LocalDate.of(2026, 10, 12),
        activeMonth = YearMonth.of(2026, 10),
        targetDate = targetDate,
        carryoverCount = carryoverCount,
        originTaskId = if (carryoverCount > 0) "origin-$id" else null,
        resolvedAt = if (status != TaskStatus.OPEN) Instant.parse("2026-10-31T20:00:00Z") else null,
        createdAt = Instant.parse("2026-10-12T08:00:00Z"),
    )

    @Test
    fun `renders read-only glyphs and metadata pills for all task statuses`() {
        val done = archivedTask(id = "done", title = "File receipts", status = TaskStatus.DONE)
        val crossed = archivedTask(id = "crossed", title = "Drop old hobby", status = TaskStatus.CROSSED_OUT)
        val migrated =
            archivedTask(
                id = "migrated",
                title = "Renew passport",
                status = TaskStatus.MIGRATED,
                targetDate = LocalDate.of(2026, 11, 20),
                carryoverCount = 3,
            )
        val open = archivedTask(id = "open", title = "Legacy open note", status = TaskStatus.OPEN)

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
