package net.neoturbine.seshat.presentation

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import net.neoturbine.seshat.domain.model.AppLaunchRequest
import net.neoturbine.seshat.domain.model.AppLaunchTarget
import net.neoturbine.seshat.domain.model.TaskStatus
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
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class SeshatWidgetLaunchRoutingRobolectricTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setAppContent(
        harness: SeshatUiTestHarness,
        requestState: MutableState<AppLaunchRequest?>,
        handledIds: MutableList<Long> = mutableListOf(),
    ): List<Long> {
        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    launchRequest = requestState.value,
                    onConsumeLaunchRequest = { id ->
                        handledIds += id
                        if (requestState.value?.id == id) requestState.value = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()
        return handledIds
    }

    @Test
    fun `reflection widget launch opens Daily Reflection when daily reflection is pending`() {
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = YearMonth.of(2026, 11),
                initialTasks =
                    listOf(
                        testTask(id = "nov-1", title = "Review notes", loggedDate = LocalDate.of(2026, 11, 12)),
                    ),
            )
        val requestState =
            mutableStateOf<AppLaunchRequest?>(AppLaunchRequest(id = 1L, target = AppLaunchTarget.REFLECTION))
        val handledIds = setAppContent(harness, requestState)

        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        assertEquals(listOf(1L), handledIds)
    }

    @Test
    fun `warm reflection launch from Settings pops drill-down so back from Monthly Reflection returns to Journal`() {
        val oct = YearMonth.of(2026, 10)
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 2),
                initialActiveMonth = oct,
                initialTasks =
                    listOf(
                        testTask(id = "oct-1", title = "Renew membership", loggedDate = LocalDate.of(2026, 10, 18)),
                    ),
            )
        val requestState = mutableStateOf<AppLaunchRequest?>(null)
        val handledIds = setAppContent(harness, requestState)

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()

        composeTestRule.runOnUiThread {
            requestState.value = AppLaunchRequest(id = 2L, target = AppLaunchTarget.REFLECTION)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        assertEquals(listOf(2L), handledIds)

        composeTestRule.onNodeWithTag("rollover_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `stale reflection widget launch when already CLEAR returns to Journal and shows already caught up snackbar`() {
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
        val requestState = mutableStateOf<AppLaunchRequest?>(null)
        setAppContent(harness, requestState)

        // Navigate into Settings first to verify warm launch also returns cleanly to Journal
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()

        composeTestRule.runOnUiThread {
            requestState.value = AppLaunchRequest(id = 3L, target = AppLaunchTarget.REFLECTION)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Already caught up").assertIsDisplayed()
    }

    @Test
    fun `warm reflection launch across month boundary refreshes clock before routing to Monthly Reflection`() {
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
        val requestState = mutableStateOf<AppLaunchRequest?>(null)
        setAppContent(harness, requestState)
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()

        // Advance underlying clock to Nov 1 WITHOUT manually dispatching RefreshClock first
        harness.clock.jumpTo(LocalDate.of(2026, 11, 1))
        composeTestRule.runOnUiThread {
            requestState.value = AppLaunchRequest(id = 4L, target = AppLaunchTarget.REFLECTION)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
    }

    @Test
    fun `same launchRequest id does not replay navigation after user returns to Journal`() {
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = YearMonth.of(2026, 11),
                initialTasks =
                    listOf(
                        testTask(id = "nov-1", title = "Review notes", loggedDate = LocalDate.of(2026, 11, 12)),
                    ),
            )
        val stickyRequest = AppLaunchRequest(id = 7L, target = AppLaunchTarget.REFLECTION)
        val handledIds = mutableListOf<Long>()
        var triggerRecompose by mutableIntStateOf(0)

        composeTestRule.setContent {
            // Read triggerRecompose to force recomposition while keeping the same launchRequest instance
            val currentTick = triggerRecompose
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    launchRequest = if (currentTick >= 0) stickyRequest else null,
                    onConsumeLaunchRequest = { handledIds += it },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        assertEquals(listOf(7L), handledIds)

        // User navigates back to Journal and recomposition runs -> must not jump back to Reflection
        composeTestRule.onNodeWithTag("reflection_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { triggerRecompose = 1 }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        assertEquals(listOf(7L), handledIds)
    }

    @Test
    fun `warm reflection launch from Settings pops drill-down so back from Daily Reflection returns to Journal`() {
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = YearMonth.of(2026, 11),
                initialTasks =
                    listOf(
                        testTask(id = "nov-1", title = "Review notes", loggedDate = LocalDate.of(2026, 11, 12)),
                    ),
            )
        val requestState = mutableStateOf<AppLaunchRequest?>(null)
        val handledIds = setAppContent(harness, requestState)

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()

        composeTestRule.runOnUiThread {
            requestState.value = AppLaunchRequest(id = 8L, target = AppLaunchTarget.REFLECTION)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        assertEquals(listOf(8L), handledIds)

        composeTestRule.onNodeWithTag("reflection_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `reflection widget launch consumes request safely and stays on error UI when journal fails to load`() {
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = YearMonth.of(2026, 11),
            )
        harness.taskRepository.failNext(FakeTaskRepository.Op.META_STREAM)
        val requestState =
            mutableStateOf<AppLaunchRequest?>(AppLaunchRequest(id = 9L, target = AppLaunchTarget.REFLECTION))
        val handledIds = setAppContent(harness, requestState)

        composeTestRule.onNodeWithTag("feed_load_error_state").assertIsDisplayed()
        assertEquals(listOf(9L), handledIds)
    }

    @Test
    fun `stale cache syncing external rollover completion pops Monthly Reflection back to Journal`() {
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 12, 2),
                initialActiveMonth = YearMonth.of(2026, 11),
                initialTasks = listOf(testTask(id = "nov-1", title = "Finalize budget")),
            )
        val requestState =
            mutableStateOf<AppLaunchRequest?>(AppLaunchRequest(id = 10L, target = AppLaunchTarget.REFLECTION))
        setAppContent(harness, requestState)
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()

        // Simulate Firestore syncing a completed December rollover from another device
        composeTestRule.runOnUiThread { harness.taskRepository.setActiveMonth(YearMonth.of(2026, 12)) }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Monthly reflection already complete").assertIsDisplayed()
    }

    @Test
    fun `warm reflection launch from Settings when journal has load error returns to Journal error UI`() {
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = YearMonth.of(2026, 11),
            )
        val requestState = mutableStateOf<AppLaunchRequest?>(null)
        val handledIds = setAppContent(harness, requestState)

        // Navigate into Settings, then trigger a journal load error via RetryLoad
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()

        harness.taskRepository.failNext(FakeTaskRepository.Op.META_STREAM)
        harness.journalViewModel.onIntent(JournalIntent.RetryLoad)
        composeTestRule.waitForIdle()

        composeTestRule.runOnUiThread {
            requestState.value = AppLaunchRequest(id = 11L, target = AppLaunchTarget.REFLECTION)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_load_error_state").assertIsDisplayed()
        assertEquals(listOf(11L), handledIds)
    }

    @Test
    fun `external completion during late-synced recovery pops back to Journal with recovery snackbar`() {
        val lateTask =
            testTask(
                id = "late-nov-1",
                title = "Synced from offline tablet",
                loggedDate = LocalDate.of(2026, 11, 29),
            )
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 12, 4),
                initialActiveMonth = YearMonth.of(2026, 12),
                initialTasks = listOf(lateTask),
            )
        val requestState =
            mutableStateOf<AppLaunchRequest?>(AppLaunchRequest(id = 12L, target = AppLaunchTarget.REFLECTION))
        setAppContent(harness, requestState)
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()

        // Simulate another device marking the late-synced item done
        composeTestRule.runOnUiThread {
            harness.store.value =
                mapOf(lateTask.id to lateTask.copy(status = TaskStatus.DONE, resolvedAt = Instant.ofEpochMilli(200L)))
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Earlier items already reviewed").assertIsDisplayed()
    }
}
