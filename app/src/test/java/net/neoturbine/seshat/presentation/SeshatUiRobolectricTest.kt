package net.neoturbine.seshat.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DispatcherProvider
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.presentation.navigation.SeshatRoute
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModel
import net.neoturbine.seshat.presentation.screens.AuthCheckingScreen
import net.neoturbine.seshat.presentation.screens.AuthScreen
import net.neoturbine.seshat.presentation.settings.SettingsViewModel
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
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
@Config(sdk = [36])
class SeshatUiRobolectricTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private class TestHarness(
        initialActiveMonth: YearMonth = YearMonth.of(2026, 11),
        today: LocalDate = LocalDate.of(2026, 11, 27),
        initialTasks: List<Task> = emptyList(),
    ) {
        val store = MutableStateFlow(initialTasks.associateBy { it.id })
        val month = MutableStateFlow(initialActiveMonth)
        val lastDailyReflectionDate = MutableStateFlow<LocalDate?>(null)
        val displayPrefs = MutableStateFlow(DisplayPreferences())
        val isOffline = MutableStateFlow(false)
        val signedInAccount =
            MutableStateFlow<UserAccount?>(
                UserAccount(
                    uid = "test-uid-1",
                    displayName = "Example User",
                    email = "example@example.com",
                ),
            )
        private var nextId = 1

        val taskRepo: TaskRepository =
            object : TaskRepository {
                override fun observeActiveYearMonth(): Flow<YearMonth> = month

                override fun observeLastDailyReflectionDate(): Flow<LocalDate?> = lastDailyReflectionDate

                override suspend fun setLastDailyReflectionDate(date: LocalDate?) {
                    lastDailyReflectionDate.value = date
                }

                override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
                    store.map { entries ->
                        entries.values.filter { t ->
                            !t.activeMonth.isBefore(activeMonth) && t.status != TaskStatus.MIGRATED
                        }
                    }

                override suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task> =
                    store.value.values.filter { task ->
                        !task.activeMonth.isBefore(activeMonth) && task.status != TaskStatus.MIGRATED
                    }

                override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> =
                    store.value.values.filter { task ->
                        task.activeMonth.isBefore(beforeMonth) && task.status == TaskStatus.OPEN
                    }

                override suspend fun getTaskById(id: String): Task? = store.value[id]

                override suspend fun upsertTask(task: Task) {
                    store.value = store.value + (task.id to task)
                }

                override suspend fun deleteTask(id: String) {
                    store.value = store.value - id
                }

                override suspend fun applyRollover(
                    targetMonth: YearMonth,
                    updatedClosingTasks: List<Task>,
                    insertedTargetTasks: List<Task>,
                    dailyReflectionDate: LocalDate,
                ) {
                    val next = store.value.toMutableMap()
                    updatedClosingTasks.forEach { next[it.id] = it }
                    insertedTargetTasks.forEach { next[it.id] = it }
                    store.value = next
                    month.value = targetMonth
                    lastDailyReflectionDate.value = dailyReflectionDate
                }

                override fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>> =
                    store.map { it.values.filter { t -> t.activeMonth.isBefore(beforeMonth) } }

                override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
                    store.map { it.values.filter { t -> t.activeMonth == yearMonth } }

                override fun observeTotalTaskCount(): Flow<Int> = store.map { it.size }

                override fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int> =
                    store.map { map ->
                        map.values
                            .filter { it.activeMonth.isBefore(beforeMonth) }
                            .map { it.activeMonth }
                            .distinct()
                            .size
                    }
            }

        val prefsRepo: JournalPreferencesRepository =
            object : JournalPreferencesRepository {
                override fun observeDisplayPreferences(): Flow<DisplayPreferences> = displayPrefs

                override suspend fun setThemePreference(preference: ThemePreference) {
                    displayPrefs.value = displayPrefs.value.copy(themePreference = preference)
                }

                override suspend fun setDynamicColor(enabled: Boolean) {
                    displayPrefs.value = displayPrefs.value.copy(dynamicColor = enabled)
                }
            }

        val clock: ClockProvider =
            object : ClockProvider {
                override fun today(): LocalDate = today

                override fun currentYearMonth(): YearMonth = YearMonth.from(today)

                override fun now(): Instant = Instant.parse("2026-12-01T18:00:00Z")
            }

        val authSessionRepo: AuthSessionRepository =
            object : AuthSessionRepository {
                override fun observeSignedInAccount(): Flow<UserAccount?> = signedInAccount

                override fun currentAccount(): UserAccount? = signedInAccount.value
            }

        val connectivityRepo: ConnectivityRepository =
            object : ConnectivityRepository {
                override fun observeIsOffline(): Flow<Boolean> = isOffline

                override fun isCurrentlyOffline(): Boolean = isOffline.value
            }

        val dispatchers =
            object : DispatcherProvider {
                override val default: CoroutineDispatcher = Dispatchers.Unconfined
                override val io: CoroutineDispatcher = Dispatchers.Unconfined
            }

        val journalViewModel =
            JournalViewModel(
                taskRepository = taskRepo,
                buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                clockProvider = clock,
                connectivityRepository = connectivityRepo,
                idGenerator = { "ui-${nextId++}" },
                dispatcherProvider = dispatchers,
            )

        val viewModelFactory: ViewModelProvider.Factory =
            viewModelFactory {
                initializer { journalViewModel }
                initializer {
                    val queueUseCase = BuildRolloverQueueUseCase()
                    val executeUseCase =
                        ExecuteMonthlyReflectionUseCase(
                            taskRepository = taskRepo,
                            buildRolloverQueueUseCase = queueUseCase,
                            clockProvider = clock,
                            idGenerator = { "carried-${nextId++}" },
                        )
                    MonthlyReflectionViewModel(
                        taskRepository = taskRepo,
                        buildRolloverQueueUseCase = queueUseCase,
                        executeMonthlyReflectionUseCase = executeUseCase,
                        clockProvider = clock,
                    )
                }
                initializer {
                    ArchiveViewModel(
                        taskRepository = taskRepo,
                        buildArchiveUseCase = BuildArchiveUseCase(),
                        clockProvider = clock,
                        dispatcherProvider = dispatchers,
                    )
                }
                initializer {
                    SettingsViewModel(
                        preferencesRepository = prefsRepo,
                        authSessionRepository = authSessionRepo,
                        connectivityRepository = connectivityRepo,
                    )
                }
            }
    }

    @Test
    fun `quick capture toggle done edit in bottom sheet and switch to reflection tab`() {
        val harness = TestHarness()

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Clean empty state on launch with three-mark triad emblem & no rollover/reflection banners
        composeTestRule.onNodeWithTag("feed_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("empty_state_brand_mark").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_open_count").assertTextContains("0 open")
        composeTestRule.onNodeWithTag("rollover_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()

        // 2. Quick capture plain text
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput("Buy espresso beans")
        composeTestRule.onNodeWithTag("quick_capture_submit_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("task_title_ui-1", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Buy espresso beans").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_open_count").assertTextContains("1 open")

        // 3. Toggle done via bullet glyph -> shows x glyph and 0 open
        composeTestRule.onNodeWithTag("task_glyph_ui-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_open_count").assertTextContains("0 open")

        // 4. Tap row to edit title via bottom sheet
        composeTestRule.onNodeWithTag("task_row_ui-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_title_input").performTextClearance()
        composeTestRule.onNodeWithTag("editor_title_input").performTextInput("Buy light-roast beans")
        composeTestRule.onNodeWithTag("editor_save_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Buy light-roast beans").assertIsDisplayed()

        // 5. Switch to Daily Reflection tab and return via Feed tab
        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Buy light-roast beans").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_tab_feed").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `pre-rollover capture in new month appears in feed and stays out of rollover triage`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            TestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 12, 2),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-open-1",
                            title = "Old November task",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 18),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Capture a brand-new December task BEFORE running November rollover
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput("Buy winter gloves")
        composeTestRule.onNodeWithTag("quick_capture_submit_button").performClick()
        composeTestRule.waitForIdle()

        // Immediately visible in Feed alongside November's task
        composeTestRule.onNodeWithText("Buy winter gloves").assertIsDisplayed()
        composeTestRule.onNodeWithText("Old November task").assertIsDisplayed()

        // Open Monthly Reflection -> only November's task needs triage, NOT the Dec 2 capture
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_card_nov-open-1").assertIsDisplayed()
        composeTestRule.onNodeWithText("Buy winter gloves").assertDoesNotExist()

        // Complete rollover marking November's task done
        composeTestRule.onNodeWithTag("rollover_choice_done_nov-open-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()

        // Back on December Feed -> Dec 2 capture remains cleanly in Daily Log (no Monthly Spread header)
        composeTestRule.onNodeWithTag("feed_month_header").assertTextContains("December 2026")
        composeTestRule.onNodeWithText("Buy winter gloves").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_monthly_spread_header").assertDoesNotExist()
    }

    @Test
    fun `guilt-free rollover banner checklist triage edit commit and read-only archive viewer`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            TestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 12, 2),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-open-1",
                            title = "Update LinkedIn",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 5),
                            activeMonth = nov,
                            targetDate = LocalDate.of(2026, 12, 18),
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                        Task(
                            id = "nov-open-2",
                            title = "Schedule emissions test",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 14),
                            activeMonth = nov,
                            targetDate = LocalDate.of(2026, 11, 20),
                            createdAt = Instant.ofEpochMilli(200L),
                        ),
                    ),
            )

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Guilt-free rollover banner appears naming only December; overflow menu omits Monthly Reflection
        composeTestRule.onNodeWithTag("rollover_banner").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("rollover_banner_title", useUnmergedTree = true)
            .assertTextContains("December is here")
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_monthly_reflection").assertDoesNotExist()
        composeTestRule.onNodeWithTag("menu_past_months_archive").assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_settings").assertIsDisplayed()
        // 2. Tap banner -> opens Monthly Reflection screen titled solely with December 2026
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_month_header").assertTextContains("December 2026")
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsNotEnabled()

        // 3. Edit & Carry first task (upcoming target date preserved by default); Mark Done second task
        composeTestRule.onNodeWithTag("rollover_choice_edit_nov-open-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_edit_input_nov-open-1").performTextClearance()
        composeTestRule
            .onNodeWithTag("rollover_edit_input_nov-open-1")
            .performTextInput("Draft 3 bullet points for current role")
        composeTestRule
            .onNodeWithTag("rollover_edit_target_date_button_nov-open-1")
            .performScrollTo()
            .assertTextContains("by Dec 18, 2026")
        composeTestRule
            .onNodeWithTag("rollover_edit_clear_date_button_nov-open-1")
            .performScrollTo()
            .assertIsDisplayed()

        // Briefly inspect second task Edit & Carry -> past Nov 20 date defaults to no target (no clear button)
        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_nov-open-2")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_choice_edit_nov-open-2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("rollover_edit_target_date_button_nov-open-2")
            .assertTextContains("Set target date")
        composeTestRule.onNodeWithTag("rollover_edit_clear_date_button_nov-open-2").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_choice_done_nov-open-2").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()

        // 4. Feed advances to December 2026 seeded with carried-over Monthly Spread item;
        //    Monthly Reflection also covered today's Daily Reflection so no daily banner pops up.
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_month_header").assertTextContains("December 2026")
        composeTestRule.onNodeWithTag("rollover_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("feed_monthly_spread_header").assertIsDisplayed()
        composeTestRule.onNodeWithText("Draft 3 bullet points for current role").assertIsDisplayed()

        // 5. Open single overflow menu -> Past Months Archive -> November 2026
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_monthly_reflection").assertDoesNotExist()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").performClick()
        composeTestRule.waitForIdle()

        // 6. Read-only archive shows original unedited wording with '>' glyph & completed 'x' glyph
        composeTestRule.onNodeWithTag("archive_month_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_detail_month_header").assertTextContains("November 2026")
        composeTestRule.onNodeWithText("Update LinkedIn").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("archive_task_glyph_nov-open-1", useUnmergedTree = true)
            .assertTextContains(">")
        composeTestRule
            .onNodeWithTag("archive_task_glyph_nov-open-2", useUnmergedTree = true)
            .assertTextContains("x")
    }

    @Test
    fun `navigates to settings toggles theme and dynamic color and shows account sync card and offline state`() {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val harness =
            TestHarness(
                initialActiveMonth = dec,
                today = LocalDate.of(2026, 12, 4),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-done-1",
                            title = "Archived task",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 11, 10),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                        Task(
                            id = "dec-open-1",
                            title = "Current task",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 12, 4),
                            activeMonth = dec,
                            createdAt = Instant.ofEpochMilli(200L),
                        ),
                    ),
            )
        var signedOutTriggered = false

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    onSignOut = { signedOutTriggered = true },
                )
            }
        }
        composeTestRule.waitForIdle()

        // Quiet offline pill is hidden while online, appears when offline
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertDoesNotExist()
        harness.isOffline.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertIsDisplayed()
        harness.isOffline.value = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertDoesNotExist()

        // 1. Open overflow menu -> Settings
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()

        // 2. Settings screen renders Appearance & Live Ink Preview
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_live_preview_card").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("settings_preview_palette_label")
            .assertTextContains("Warm Paper & Ink")

        // 3. Switch Theme to Dark and enable Dynamic Color
        composeTestRule.onNodeWithTag("settings_theme_dark").performClick()
        composeTestRule.onNodeWithTag("settings_dynamic_color_switch").performClick()
        composeTestRule.waitForIdle()

        assertEquals(ThemePreference.DARK, harness.displayPrefs.value.themePreference)
        assertTrue(harness.displayPrefs.value.dynamicColor)
        composeTestRule
            .onNodeWithTag("settings_preview_palette_label")
            .assertTextContains("Material You")

        // 4. Scroll to Account & Sync section and verify signed-in Google account and sign-out dialog
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_durability")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_account_sync_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_account_name").assertTextContains("Example User")
        composeTestRule.onNodeWithTag("settings_account_email").assertTextContains("example@example.com")
        composeTestRule.onNodeWithTag("settings_sync_status_pill").assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_sign_out_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sign_out_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_sign_out_confirm_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(signedOutTriggered)

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_about")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_about_brand_mark").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_about_version").assertIsDisplayed()

        // 5. Navigate back to Feed
        composeTestRule.onNodeWithTag("settings_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `welcome and session restore screens display three-mark brand emblem`() {
        var showWelcome by mutableStateOf(false)
        composeTestRule.setContent {
            SeshatTheme {
                if (showWelcome) {
                    AuthScreen(
                        isLoading = false,
                        errorMessage = null,
                        onContinueWithGoogle = {},
                        onDismissError = {},
                    )
                } else {
                    AuthCheckingScreen()
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_checking_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_checking_brand_mark").assertIsDisplayed()

        showWelcome = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_brand_mark").assertIsDisplayed()
    }

    @Test
    fun `malformed archive month route safely pops back to previous screen`() {
        val harness = TestHarness()
        lateinit var navController: NavHostController

        composeTestRule.setContent {
            navController = rememberNavController()
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                    navController = navController,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Navigate to Archive, then push a malformed ArchiveMonth route parameter
        composeTestRule.runOnUiThread {
            navController.navigate(SeshatRoute.Archive)
            navController.navigate(SeshatRoute.ArchiveMonth("not-a-valid-month"))
        }
        composeTestRule.waitForIdle()

        // Invalid-route guard pops malformed destination cleanly back to ArchiveListScreen
        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_screen").assertDoesNotExist()
    }

    @Test
    fun `daily reflection banner opens reflection tab marks read returns to feed and supports undo`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            TestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 11, 27),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Review quarterly budget",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 20),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Guilt-free banner appears without blocking quick capture or toggling done
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("daily_reflection_banner_title", useUnmergedTree = true)
            .assertTextContains("Time for your daily reflection")
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput("Water indoor plants")
        composeTestRule.onNodeWithTag("quick_capture_submit_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Water indoor plants").assertIsDisplayed()

        // 2. Tapping banner switches to Daily Reflection and exposes end-of-list completion button
        composeTestRule.onNodeWithTag("daily_reflection_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("reflection_list")
            .performScrollToKey("reflection_completion_footer")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").assertIsDisplayed()

        // 3. Marking reflection read returns to Feed, hides banner, and shows Undo snackbar
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()
        composeTestRule.onNodeWithText("Daily reflection complete").assertIsDisplayed()

        // 4. Pressing Undo restores both the banner on Feed and the completion footer on Reflection
        composeTestRule.onNodeWithText("Undo").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertIsDisplayed()

        composeTestRule.onNodeWithTag("daily_reflection_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("reflection_list")
            .performScrollToKey("reflection_completion_footer")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").assertIsDisplayed()

        // 5. Completing again without Undo removes footer when returning to Daily Reflection
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").assertDoesNotExist()
    }

    @Test
    fun `pending monthly rollover hides both daily reflection banner and completion footer`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            TestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 12, 2),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Finish November report",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 15),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Feed shows Monthly Rollover banner only, never Daily Reflection banner
        composeTestRule.onNodeWithTag("rollover_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()

        // Daily Reflection screen also omits the mark-as-read completion footer
        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_reflection_complete_button").assertDoesNotExist()
    }
}
