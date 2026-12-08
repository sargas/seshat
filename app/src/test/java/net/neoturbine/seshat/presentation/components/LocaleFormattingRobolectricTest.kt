package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalProvidableLocaleList
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.intl.LocaleList
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.ArchivedMonthSummary
import net.neoturbine.seshat.domain.model.RolloverDraftChoice
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.presentation.archive.ArchiveUiState
import net.neoturbine.seshat.presentation.rollover.RolloverTriageItem
import net.neoturbine.seshat.presentation.screens.ArchiveListScreen
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class LocaleFormattingRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, Month.DECEMBER, 3)

    private fun sampleTask(
        id: String,
        title: String,
        status: TaskStatus = TaskStatus.OPEN,
        loggedDate: LocalDate = LocalDate.of(2026, Month.NOVEMBER, 5),
        targetDate: LocalDate? = LocalDate.of(2026, Month.DECEMBER, 15),
        carryoverCount: Int = 1,
    ) = Task(
        id = id,
        title = title,
        status = status,
        loggedDate = loggedDate,
        activeMonth = YearMonth.from(loggedDate),
        targetDate = targetDate,
        carryoverCount = carryoverCount,
        originTaskId = if (carryoverCount > 0) "origin-$id" else null,
        resolvedAt = if (status != TaskStatus.OPEN) Instant.parse("2026-11-30T14:00:00Z") else null,
        createdAt = Instant.parse("2026-11-05T09:00:00Z"),
    )

    @Test
    fun `task rows and headers react to LocalLocale and render carryover plurals`() {
        val originalDefault = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            var activeLocales by mutableStateOf(LocaleList("en-GB"))
            val openTask =
                sampleTask(
                    id = "uk-open",
                    title = "Renew library pass",
                    targetDate = LocalDate.of(2026, Month.NOVEMBER, 22),
                    carryoverCount = 1,
                )
            val archivedTask =
                sampleTask(
                    id = "uk-arch",
                    title = "Submit annual form",
                    status = TaskStatus.MIGRATED,
                    targetDate = LocalDate.of(2026, Month.NOVEMBER, 24),
                    carryoverCount = 3,
                )

            composeTestRule.setContent {
                CompositionLocalProvider(LocalProvidableLocaleList provides activeLocales) {
                    SeshatTheme {
                        Column {
                            DailyLogDateHeader(date = today, today = today)
                            TaskRow(
                                task = openTask,
                                today = today,
                                onToggleComplete = {},
                                onEditClick = {},
                                onToggleCrossOut = {},
                                onDelete = {},
                            )
                            ArchiveTaskRow(task = archivedTask)
                        }
                    }
                }
            }
            composeTestRule.waitForIdle()

            // UK formatting rendered despite JVM default being Locale.US
            composeTestRule.onNodeWithText("Today — Thu 3 Dec").assertIsDisplayed()
            composeTestRule.onNodeWithText("by 22 Nov", useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithText("by 24 Nov", useUnmergedTree = true).assertIsDisplayed()

            val archiveDesc =
                composeTestRule
                    .onNodeWithTag("archive_task_row_uk-arch")
                    .fetchSemanticsNode()
                    .config[SemanticsProperties.ContentDescription]
                    .joinToString()
            assertTrue("Expected UK date in archive semantics, got '$archiveDesc'", archiveDesc.contains("by 24 Nov"))

            // Carryover pluralization: TalkBack semantics + <plurals name="carryover_badge"> resource
            composeTestRule
                .onNodeWithContentDescription("Carried over 1 month", useUnmergedTree = true)
                .assertIsDisplayed()
            composeTestRule
                .onNodeWithContentDescription("Carried over 3 months", useUnmergedTree = true)
                .assertIsDisplayed()
            val resources = composeTestRule.activity.resources
            assertEquals("1 mo", resources.getQuantityString(R.plurals.carryover_badge, 1, 1))
            assertEquals("3 mo", resources.getQuantityString(R.plurals.carryover_badge, 3, 3))

            // Switching LocalLocale to en-US updates formatted dates live
            activeLocales = LocaleList("en-US")
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText("Today — Thu, Dec 3").assertIsDisplayed()
            composeTestRule.onNodeWithText("by Nov 22", useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithText("by Nov 24", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            Locale.setDefault(originalDefault)
        }
    }

    @Test
    fun `rollover card formats dates using LocalLocale`() {
        val originalDefault = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            var activeLocales by mutableStateOf(LocaleList("en-GB"))
            val rolloverItem =
                RolloverTriageItem(
                    task =
                        sampleTask(
                            id = "uk-roll",
                            title = "Review annual policy",
                            loggedDate = LocalDate.of(2026, Month.NOVEMBER, 5),
                            targetDate = LocalDate.of(2026, Month.DECEMBER, 15),
                            carryoverCount = 2,
                        ),
                    selectedChoice = RolloverDraftChoice.EDIT_AND_CARRY,
                    editedTitle = "Review annual policy",
                    editedTargetDate = LocalDate.of(2026, Month.DECEMBER, 15),
                )

            composeTestRule.setContent {
                CompositionLocalProvider(LocalProvidableLocaleList provides activeLocales) {
                    SeshatTheme {
                        RolloverTriageCard(
                            item = rolloverItem,
                            today = today,
                            onSelectChoice = {},
                            onEditedTitleChange = {},
                            onOpenDatePicker = {},
                            onClearTargetDate = {},
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText("Logged 5 Nov").assertIsDisplayed()
            composeTestRule.onNodeWithText("by 15 Dec").assertIsDisplayed()
            composeTestRule.onNodeWithText("by 15 Dec 2026").assertIsDisplayed()

            activeLocales = LocaleList("en-US")
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText("Logged Nov 5").assertIsDisplayed()
            composeTestRule.onNodeWithText("by Dec 15").assertIsDisplayed()
            composeTestRule.onNodeWithText("by Dec 15, 2026").assertIsDisplayed()
        } finally {
            Locale.setDefault(originalDefault)
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-rGB-w411dp-h915dp-xxhdpi")
    fun `task editor bottom sheet formats logged and target dates using LocalLocale`() {
        val task =
            sampleTask(
                id = "uk-edit",
                title = "Prepare quarterly notes",
                loggedDate = LocalDate.of(2026, Month.DECEMBER, 3),
                targetDate = LocalDate.of(2026, Month.DECEMBER, 18),
                carryoverCount = 0,
            )

        composeTestRule.setContent {
            SeshatTheme {
                TaskEditorBottomSheet(
                    task = task,
                    onDismiss = {},
                    onSave = { _, _ -> },
                    onToggleCrossOut = {},
                    onDelete = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Logged Thu, 3 Dec 2026").assertIsDisplayed()
        composeTestRule.onNodeWithText("by 18 Dec 2026").assertIsDisplayed()
    }

    @Test
    fun `archive list screen formats month headers using LocalLocale`() {
        val originalDefault = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val uiState =
                ArchiveUiState(
                    activeYearMonth = YearMonth.of(2026, Month.DECEMBER),
                    isLoadingList = false,
                    closedMonths =
                        listOf(
                            ArchivedMonthSummary(
                                yearMonth = YearMonth.of(2026, Month.NOVEMBER),
                                totalCount = 3,
                                doneCount = 2,
                                crossedOutCount = 0,
                                migratedCount = 1,
                            ),
                        ),
                )

            composeTestRule.setContent {
                CompositionLocalProvider(LocalProvidableLocaleList provides LocaleList("ja-JP")) {
                    SeshatTheme {
                        ArchiveListScreen(
                            uiState = uiState,
                            onSelectMonth = {},
                            onNavigateBack = {},
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            val expectedHeader = formatMonthHeader(YearMonth.of(2026, Month.NOVEMBER), Locale.JAPAN)
            composeTestRule.onNodeWithText(expectedHeader).assertIsDisplayed()
        } finally {
            Locale.setDefault(originalDefault)
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-rGB-w411dp-h915dp-xxhdpi")
    fun `uses Android configuration locale qualifier end to end`() {
        val task =
            sampleTask(
                id = "cfg-gb",
                title = "Book dentist appointment",
                targetDate = LocalDate.of(2026, Month.NOVEMBER, 22),
                carryoverCount = 1,
            )

        composeTestRule.setContent {
            SeshatTheme {
                Column {
                    DailyLogDateHeader(date = today, today = today)
                    TaskRow(
                        task = task,
                        today = today,
                        onToggleComplete = {},
                        onEditClick = {},
                        onToggleCrossOut = {},
                        onDelete = {},
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Today — Thu 3 Dec").assertIsDisplayed()
        composeTestRule.onNodeWithText("by 22 Nov", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription("Carried over 1 month", useUnmergedTree = true)
            .assertIsDisplayed()
    }
}
