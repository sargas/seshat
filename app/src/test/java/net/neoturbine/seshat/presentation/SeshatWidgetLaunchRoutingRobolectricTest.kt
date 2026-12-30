package net.neoturbine.seshat.presentation

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.SeshatUiTestHarness
import net.neoturbine.seshat.testutil.testTask
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class SeshatWidgetLaunchRoutingRobolectricTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setAppContent(
        harness: SeshatUiTestHarness,
        launchIdState: MutableState<Long?>,
        handledIds: MutableList<Long> = mutableListOf(),
    ): List<Long> {
        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    pendingReflectionLaunchId = launchIdState.value,
                    onConsumeReflectionLaunch = { id ->
                        handledIds += id
                        if (launchIdState.value == id) launchIdState.value = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()
        return handledIds
    }

    private fun openSettings() {
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
    }

    @Test
    fun `warm reflection launch from Settings opens Daily Reflection and back returns to Journal`() {
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = YearMonth.of(2026, 11),
                initialTasks =
                    listOf(
                        testTask(id = "nov-1", title = "Review notes", loggedDate = LocalDate.of(2026, 11, 12)),
                    ),
            )
        val launchIdState = mutableStateOf<Long?>(null)
        val handledIds = setAppContent(harness, launchIdState)

        openSettings()

        composeTestRule.runOnUiThread { launchIdState.value = 1L }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        assertEquals(listOf(1L), handledIds)

        composeTestRule.onNodeWithTag("reflection_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `warm reflection launch across month boundary refreshes clock and opens Monthly Reflection`() {
        val oct = YearMonth.of(2026, 10)
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 10, 31),
                initialActiveMonth = oct,
                initialTasks =
                    listOf(
                        testTask(
                            id = "oct-1",
                            title = "Finish quarterly review",
                            loggedDate = LocalDate.of(2026, 10, 25),
                        ),
                    ),
            )
        harness.lastDailyReflectionDate.value = LocalDate.of(2026, 10, 31)
        val launchIdState = mutableStateOf<Long?>(null)
        val handledIds = setAppContent(harness, launchIdState)

        openSettings()

        // Advance underlying clock to Nov 1 WITHOUT manually dispatching RefreshClock first
        harness.clock.jumpTo(LocalDate.of(2026, 11, 1))
        composeTestRule.runOnUiThread { launchIdState.value = 2L }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        assertEquals(listOf(2L), handledIds)

        composeTestRule.onNodeWithTag("rollover_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `stale reflection launch when already CLEAR returns to Journal and shows already caught up snackbar`() {
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = YearMonth.of(2026, 11),
                initialTasks =
                    listOf(
                        testTask(id = "nov-1", title = "Already reviewed", loggedDate = LocalDate.of(2026, 11, 12)),
                    ),
            )
        harness.lastDailyReflectionDate.value = LocalDate.of(2026, 11, 15)
        val launchIdState = mutableStateOf<Long?>(null)
        val handledIds = setAppContent(harness, launchIdState)

        openSettings()

        composeTestRule.runOnUiThread { launchIdState.value = 3L }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Already caught up").assertIsDisplayed()
        assertEquals(listOf(3L), handledIds)
    }

    @Test
    fun `warm reflection launch from Settings when journal has load error returns to Journal error UI`() {
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = YearMonth.of(2026, 11),
            )
        val launchIdState = mutableStateOf<Long?>(null)
        val handledIds = setAppContent(harness, launchIdState)

        openSettings()

        harness.taskRepository.failNext(FakeTaskRepository.Op.META_STREAM)
        harness.journalViewModel.onIntent(JournalIntent.RetryLoad)
        composeTestRule.waitForIdle()

        composeTestRule.runOnUiThread { launchIdState.value = 4L }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_load_error_state").assertIsDisplayed()
        assertEquals(listOf(4L), handledIds)
    }
}
