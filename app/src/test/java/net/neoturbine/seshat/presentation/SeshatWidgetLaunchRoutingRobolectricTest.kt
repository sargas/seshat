package net.neoturbine.seshat.presentation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import net.neoturbine.seshat.domain.model.AppLaunchRequest
import net.neoturbine.seshat.domain.model.AppLaunchTarget
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.testutil.SeshatUiTestHarness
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
class SeshatWidgetLaunchRoutingRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `reflection widget launch opens Daily Reflection when daily reflection is pending`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = nov,
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Review notes",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 12),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )
        val handledIds = mutableListOf<Long>()
        var request by mutableStateOf<AppLaunchRequest?>(
            AppLaunchRequest(id = 1L, target = AppLaunchTarget.REFLECTION),
        )

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    launchRequest = request,
                    onConsumeLaunchRequest = { id ->
                        handledIds += id
                        if (request?.id == id) request = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        assertEquals(listOf(1L), handledIds)
    }

    @Test
    fun `reflection widget launch opens Monthly Reflection with Journal underneath for back navigation`() {
        val oct = YearMonth.of(2026, 10)
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 2),
                initialActiveMonth = oct,
                initialTasks =
                    listOf(
                        Task(
                            id = "oct-1",
                            title = "Schedule car service",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 10, 20),
                            activeMonth = oct,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )
        val handledIds = mutableListOf<Long>()
        var request by mutableStateOf<AppLaunchRequest?>(
            AppLaunchRequest(id = 1L, target = AppLaunchTarget.REFLECTION),
        )

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    launchRequest = request,
                    onConsumeLaunchRequest = { id ->
                        handledIds += id
                        if (request?.id == id) request = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        assertEquals(listOf(1L), handledIds)

        composeTestRule.onNodeWithTag("rollover_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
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
                        Task(
                            id = "oct-1",
                            title = "Renew membership",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 10, 18),
                            activeMonth = oct,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )
        var request by mutableStateOf<AppLaunchRequest?>(null)

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    launchRequest = request,
                    onConsumeLaunchRequest = { id ->
                        if (request?.id == id) request = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()

        composeTestRule.runOnUiThread {
            request = AppLaunchRequest(id = 2L, target = AppLaunchTarget.REFLECTION)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()

        composeTestRule.onNodeWithTag("rollover_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `stale reflection widget launch when already CLEAR returns to Journal and shows already caught up snackbar`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = nov,
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Already reviewed",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 12),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )
        harness.lastDailyReflectionDate.value = LocalDate.of(2026, 11, 15)
        var request by mutableStateOf<AppLaunchRequest?>(null)

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    launchRequest = request,
                    onConsumeLaunchRequest = { id ->
                        if (request?.id == id) request = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()

        // Navigate into Settings first to verify warm launch also returns cleanly to Journal
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()

        composeTestRule.runOnUiThread {
            request = AppLaunchRequest(id = 3L, target = AppLaunchTarget.REFLECTION)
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
                        Task(
                            id = "oct-1",
                            title = "Finish quarterly review",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 10, 25),
                            activeMonth = oct,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )
        harness.lastDailyReflectionDate.value = LocalDate.of(2026, 10, 31)
        var request by mutableStateOf<AppLaunchRequest?>(null)

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    launchRequest = request,
                    onConsumeLaunchRequest = { id ->
                        if (request?.id == id) request = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()

        // Advance underlying clock to Nov 1 WITHOUT manually dispatching RefreshClock first
        harness.clock.jumpTo(LocalDate.of(2026, 11, 1))
        composeTestRule.runOnUiThread {
            request = AppLaunchRequest(id = 4L, target = AppLaunchTarget.REFLECTION)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
    }

    @Test
    fun `same launchRequest id does not replay navigation after user returns to Journal`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = nov,
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Review notes",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 12),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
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

        // User switches back to Journal tab and recomposition runs -> must not jump back to Reflection
        composeTestRule.onNodeWithTag("nav_tab_feed").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { triggerRecompose = 1 }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        assertEquals(listOf(7L), handledIds)
    }

    @Test
    fun `reflection widget launch consumes request safely and stays on error UI when journal fails to load`() {
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = YearMonth.of(2026, 11),
            )
        harness.taskRepository.failNextMetaStream = true
        val handledIds = mutableListOf<Long>()
        var request by mutableStateOf<AppLaunchRequest?>(
            AppLaunchRequest(id = 9L, target = AppLaunchTarget.REFLECTION),
        )

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    launchRequest = request,
                    onConsumeLaunchRequest = { id ->
                        handledIds += id
                        if (request?.id == id) request = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_load_error_state").assertIsDisplayed()
        assertEquals(listOf(9L), handledIds)
    }

    @Test
    fun `stale cache syncing external rollover completion pops Monthly Reflection back to Journal`() {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 12, 2),
                initialActiveMonth = nov,
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Finalize budget",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 20),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )
        var request by mutableStateOf<AppLaunchRequest?>(
            AppLaunchRequest(id = 10L, target = AppLaunchTarget.REFLECTION),
        )

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    launchRequest = request,
                    onConsumeLaunchRequest = { id ->
                        if (request?.id == id) request = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()

        // Simulate Firestore syncing a completed December rollover from another device
        composeTestRule.runOnUiThread {
            harness.taskRepository.setActiveMonth(dec)
        }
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
        var request by mutableStateOf<AppLaunchRequest?>(null)
        val handledIds = mutableListOf<Long>()

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    launchRequest = request,
                    onConsumeLaunchRequest = { id ->
                        handledIds += id
                        if (request?.id == id) request = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()

        // Navigate into Settings, then trigger a journal load error via RetryLoad
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()

        harness.taskRepository.failNextMetaStream = true
        harness.journalViewModel.onIntent(net.neoturbine.seshat.presentation.journal.JournalIntent.RetryLoad)
        composeTestRule.waitForIdle()

        composeTestRule.runOnUiThread {
            request = AppLaunchRequest(id = 11L, target = AppLaunchTarget.REFLECTION)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_load_error_state").assertIsDisplayed()
        assertEquals(listOf(11L), handledIds)
    }

    @Test
    fun `external completion during late-synced recovery pops back to Journal with recovery snackbar`() {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val lateTask =
            Task(
                id = "late-nov-1",
                title = "Synced from offline tablet",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 11, 29),
                activeMonth = nov,
                createdAt = Instant.ofEpochMilli(100L),
            )
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 12, 4),
                initialActiveMonth = dec,
                initialTasks = listOf(lateTask),
            )
        var request by mutableStateOf<AppLaunchRequest?>(
            AppLaunchRequest(id = 12L, target = AppLaunchTarget.REFLECTION),
        )

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    launchRequest = request,
                    onConsumeLaunchRequest = { id ->
                        if (request?.id == id) request = null
                    },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()

        // Simulate another device marking the late-synced item done
        composeTestRule.runOnUiThread {
            harness.store.value =
                mapOf(
                    lateTask.id to
                        lateTask.copy(
                            status = TaskStatus.DONE,
                            resolvedAt = Instant.ofEpochMilli(200L),
                        ),
                )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Earlier items already reviewed").assertIsDisplayed()
    }
}
