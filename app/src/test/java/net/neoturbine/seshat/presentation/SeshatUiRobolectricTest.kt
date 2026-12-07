package net.neoturbine.seshat.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.domain.model.DailyLogSection
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.MonthFeed
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DispatcherProvider
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.journal.JournalUiState
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.presentation.navigation.SeshatRoute
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModel
import net.neoturbine.seshat.presentation.screens.ArchiveMonthScreen
import net.neoturbine.seshat.presentation.screens.AuthCheckingScreen
import net.neoturbine.seshat.presentation.screens.AuthScreen
import net.neoturbine.seshat.presentation.screens.DailyReflectionScreen
import net.neoturbine.seshat.presentation.screens.FeedScreen
import net.neoturbine.seshat.presentation.screens.SettingsScreen
import net.neoturbine.seshat.presentation.settings.AccountDeletionError
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import net.neoturbine.seshat.presentation.settings.SettingsUiState
import net.neoturbine.seshat.presentation.settings.SettingsViewModel
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeRolloverDraftRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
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
        val taskRepo =
            FakeTaskRepository(
                initialMonth = initialActiveMonth,
                initialTasks = initialTasks,
            )
        val rolloverDraftRepo = FakeRolloverDraftRepository()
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

        val clock =
            FakeClockProvider(
                today = today,
                now = Instant.parse("2026-12-01T18:00:00Z"),
            )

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
                override val default: CoroutineDispatcher = UnconfinedTestDispatcher()
            }

        val journalViewModel =
            JournalViewModel(
                taskRepository = taskRepo,
                buildMonthFeedUseCase = BuildMonthFeedUseCase(),
                clockProvider = clock,
                connectivityRepository = connectivityRepo,
                rolloverDraftRepository = rolloverDraftRepo,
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
                        rolloverDraftRepository = rolloverDraftRepo,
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

        // 1. Clean empty state on launch with three-mark triad emblem & no task count pill or banners
        composeTestRule.onNodeWithTag("feed_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("empty_state_brand_mark").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_open_count").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("daily_reflection_banner").assertDoesNotExist()

        // 2. Quick capture plain text
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput("Buy espresso beans")
        composeTestRule.onNodeWithTag("quick_capture_submit_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("task_title_ui-1", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Buy espresso beans").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_open_count").assertDoesNotExist()

        // 3. Toggle done via bullet glyph -> updates row semantics to Completed without showing task counts
        composeTestRule.onNodeWithTag("task_glyph_ui-1", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("task_row_ui-1")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Completed"))
        composeTestRule.onNodeWithTag("feed_open_count").assertDoesNotExist()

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
        composeTestRule.onNodeWithText("Update LinkedIn", useUnmergedTree = true).assertIsDisplayed()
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
            .onNodeWithTag("settings_preview_palette_label", useUnmergedTree = true)
            .assertTextContains("Warm Paper & Ink")

        // 3. Switch Theme to Dark and enable Dynamic Color
        composeTestRule.onNodeWithTag("settings_theme_dark").performClick()
        composeTestRule.onNodeWithTag("settings_dynamic_color_row").performClick()
        composeTestRule.waitForIdle()

        assertEquals(ThemePreference.DARK, harness.displayPrefs.value.themePreference)
        assertTrue(harness.displayPrefs.value.dynamicColor)
        composeTestRule
            .onNodeWithTag("settings_preview_palette_label", useUnmergedTree = true)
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
        composeTestRule.onNodeWithTag("settings_privacy_policy_button").assertIsDisplayed()

        // 5. Navigate back to Feed
        composeTestRule.onNodeWithTag("settings_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `welcome and session restore screens display three-mark brand emblem`() {
        var showWelcome by mutableStateOf(false)
        var privacyPolicyOpened by mutableStateOf(false)
        composeTestRule.setContent {
            SeshatTheme {
                if (showWelcome) {
                    AuthScreen(
                        isLoading = false,
                        errorMessage = null,
                        onContinueWithGoogle = {},
                        onDismissError = {},
                        onOpenPrivacyPolicy = { privacyPolicyOpened = true },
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
        composeTestRule.onNodeWithTag("auth_privacy_policy_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_privacy_policy_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(privacyPolicyOpened)
    }

    @Test
    fun `auth screen displays account deleted status banner and dismisses it on click`() {
        var statusMessage by mutableStateOf<String?>(
            "Your Seshat account and cloud journal have been permanently deleted.",
        )
        composeTestRule.setContent {
            SeshatTheme {
                AuthScreen(
                    isLoading = false,
                    errorMessage = null,
                    statusMessage = statusMessage,
                    onContinueWithGoogle = {},
                    onDismissError = {},
                    onDismissStatus = { statusMessage = null },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auth_status_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_status_dismiss_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auth_status_banner").assertDoesNotExist()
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

    @Test
    fun `monthly reflection quietly saves draft updates banner to continue and auto-refreshes on sync conflict`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            TestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 12, 2),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-open-1",
                            title = "Update portfolio",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 5),
                            activeMonth = nov,
                            targetDate = LocalDate.of(2026, 12, 18),
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                        Task(
                            id = "nov-open-2",
                            title = "Pay water bill",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 14),
                            activeMonth = nov,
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

        // 1. Fresh rollover banner shows "Start Rollover"
        composeTestRule
            .onNodeWithTag("rollover_banner_action", useUnmergedTree = true)
            .assertTextContains("Start Rollover")
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()

        // 2. Edit first task, clear its upcoming target date, and navigate back without any dialog
        composeTestRule.onNodeWithTag("rollover_choice_edit_nov-open-1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_edit_input_nov-open-1").performTextClearance()
        composeTestRule
            .onNodeWithTag("rollover_edit_input_nov-open-1")
            .performTextInput("Publish updated case studies")
        composeTestRule
            .onNodeWithTag("rollover_edit_clear_date_button_nov-open-1")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_back_button").performClick()
        composeTestRule.waitForIdle()

        // 3. Feed immediately displays "Continue" on the rollover banner
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("rollover_banner_action", useUnmergedTree = true)
            .assertTextContains("Continue")

        // 4. Re-open Monthly Reflection -> saved choice, edited title, and cleared target date are restored
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("rollover_edit_input_nov-open-1")
            .assertTextContains("Publish updated case studies")
        composeTestRule
            .onNodeWithTag("rollover_edit_target_date_button_nov-open-1")
            .performScrollTo()
            .assertTextContains("Set target date")
        composeTestRule.onNodeWithTag("rollover_edit_clear_date_button_nov-open-1").assertDoesNotExist()

        // 5. Decide second task so commit becomes enabled
        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_nov-open-2")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_choice_done_nov-open-2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()

        // 6. Another device syncs an open prior-month task right before commit
        val syncedTask =
            Task(
                id = "nov-synced-3",
                title = "Mail passport renewal",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 11, 20),
                activeMonth = nov,
                createdAt = Instant.ofEpochMilli(300L),
            )
        harness.taskRepo.store.value = harness.taskRepo.store.value + (syncedTask.id to syncedTask)

        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()

        // 7. Auto-refreshes queue with calm notice, keeps prior choices, and adds the new undecided task
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_sync_notice_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsNotEnabled()

        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_nov-synced-3")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Mail passport renewal").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("rollover_choice_cross_nov-synced-3")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        // 8. Deciding the newly synced task clears the notice and enables commit
        composeTestRule.onNodeWithTag("rollover_sync_notice_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("rollover_commit_button").performClick()
        composeTestRule.waitForIdle()

        // 9. Feed advances to December with the refined carried-over wording and cleared local draft
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_month_header").assertTextContains("December 2026")
        composeTestRule.onNodeWithText("Publish updated case studies").assertIsDisplayed()
        assertTrue(harness.rolloverDraftRepo.draftFlow.value.isEmpty)
    }

    @Test
    fun `task counts are hidden across feed monthly spread rollover and archive`() {
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)
        val harness =
            TestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 12, 3),
                initialTasks =
                    listOf(
                        Task(
                            id = "oct-done",
                            title = "Closed October task",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 10, 5),
                            activeMonth = oct,
                            createdAt = Instant.ofEpochMilli(10L),
                        ),
                        Task(
                            id = "nov-spread-1",
                            title = "Carried task one",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 10, 12),
                            activeMonth = nov,
                            carryoverCount = 1,
                            originTaskId = "oct-origin-1",
                            createdAt = Instant.ofEpochMilli(20L),
                        ),
                        Task(
                            id = "nov-spread-2",
                            title = "Carried task two",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 9, 10),
                            activeMonth = nov,
                            carryoverCount = 2,
                            originTaskId = "oct-origin-2",
                            createdAt = Instant.ofEpochMilli(30L),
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

        // 1. Feed hides open count pill and Monthly Spread item count, while keeping per-task carryover badges
        composeTestRule.onNodeWithTag("feed_open_count").assertDoesNotExist()
        composeTestRule.onNodeWithText("Carried over", substring = false).assertIsDisplayed()
        composeTestRule.onNodeWithText("Carried over ·", substring = true).assertDoesNotExist()
        composeTestRule
            .onNodeWithContentDescription("Carried over 2 months", useUnmergedTree = true)
            .assertIsDisplayed()

        // 2. Monthly Reflection hides progress and tally counters while keeping per-task carryover history
        composeTestRule.onNodeWithTag("rollover_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("monthly_reflection_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_progress_text").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_tally_text").assertDoesNotExist()
        composeTestRule.onNodeWithText("decided", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("rollover_history_badge_nov-spread-2").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("rollover_checklist")
            .performScrollToKey("rollover_item_nov-spread-1")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rollover_history_badge_nov-spread-1").assertIsDisplayed()

        // 3. Past Months Archive list cards omit done/carried/dropped counts
        composeTestRule.onNodeWithTag("rollover_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").assertIsDisplayed()
        composeTestRule.onNodeWithText("October 2026").assertIsDisplayed()
        composeTestRule.onNodeWithText("done ·", substring = true).assertDoesNotExist()
    }

    @Test
    fun `re-tapping active tab smooth scrolls feed and reflection to top while preserving scroll across switches`() {
        val nov = YearMonth.of(2026, 11)
        val today = LocalDate.of(2026, 11, 20)
        val spreadTasks =
            (1..6).map { index ->
                Task(
                    id = "spread-$index",
                    title = "Carried spread item $index",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 10, index),
                    activeMonth = nov,
                    carryoverCount = 1,
                    originTaskId = "origin-$index",
                    createdAt = Instant.ofEpochMilli(index.toLong()),
                )
            }
        val dailyTasks =
            (1..24).map { index ->
                val day = 1 + ((index - 1) / 2)
                Task(
                    id = "daily-$index",
                    title = "Daily task entry $index",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, day),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(100L + index),
                )
            }
        val harness =
            TestHarness(
                initialActiveMonth = nov,
                today = today,
                initialTasks = spreadTasks + dailyTasks,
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

        // Feed opens at the newest daily task (daily-24)
        composeTestRule.onNodeWithTag("task_row_daily-24").assertIsDisplayed()

        // Quiet no-op when re-tapping active Feed tab while already at the top
        composeTestRule.onNodeWithTag("nav_tab_feed").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_row_daily-24").assertIsDisplayed()

        // Scroll Feed down to the Monthly Spread at the bottom
        composeTestRule
            .onNodeWithTag("feed_list")
            .performScrollToKey("feed_spread_spread-6")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_row_spread-6").assertIsDisplayed()
        composeTestRule.onNodeWithTag("task_row_daily-24").assertDoesNotExist()

        // Switch to Daily Reflection and scroll down to the bottom (newest daily task)
        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_monthly_spread_header").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("reflection_list")
            .performScrollToKey("reflection_task_daily-24")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_row_daily-24").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reflection_monthly_spread_header").assertDoesNotExist()

        // Switch back to Feed -> preserves scrolled position instead of resetting
        composeTestRule.onNodeWithTag("nav_tab_feed").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_row_spread-6").assertIsDisplayed()
        composeTestRule.onNodeWithTag("task_row_daily-24").assertDoesNotExist()

        // Re-tap active Feed tab -> smooth-scrolls Feed back to the top
        composeTestRule.onNodeWithTag("nav_tab_feed").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_row_daily-24").assertIsDisplayed()

        // Switch back to Daily Reflection -> preserves its scrolled position
        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_row_daily-24").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reflection_monthly_spread_header").assertDoesNotExist()

        // Re-tap active Daily Reflection tab -> smooth-scrolls Reflection back to the top
        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_monthly_spread_header").assertIsDisplayed()
    }

    @Test
    fun `feed and daily reflection show retryable load error state and recover on retry`() {
        val harness =
            TestHarness(
                initialActiveMonth = YearMonth.of(2026, 11),
                today = LocalDate.of(2026, 11, 27),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Recoverable entry",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 27),
                            activeMonth = YearMonth.of(2026, 11),
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )
        harness.taskRepo.failNextActiveMonthStream = true

        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_load_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("feed_retry_button").assertIsDisplayed()

        // Daily Reflection also displays the retryable load error state
        composeTestRule.onNodeWithTag("nav_tab_reflection").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_load_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reflection_retry_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reflection_load_error_state").assertDoesNotExist()
        composeTestRule.onNodeWithTag("task_row_nov-1").assertIsDisplayed()
    }

    @Test
    fun `archive list and month detail show retryable load errors and clear detail listener on back`() {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val harness =
            TestHarness(
                initialActiveMonth = dec,
                today = LocalDate.of(2026, 12, 5),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Archived November task",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 11, 10),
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

        // Fail archive list load on first open, then recover via Retry
        harness.taskRepo.failNextClosedMonthsStream = true
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_load_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_list_retry_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_month_card_2026-11").assertIsDisplayed()

        // Fail archive month detail load, then recover via Retry
        harness.taskRepo.failNextMonthDetailStream = true
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_month_load_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_retry_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Archived November task", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(1, harness.taskRepo.activeMonthDetailSubscriptions)

        // Navigating back from ArchiveMonth clears the selected month listener
        composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        assertEquals(0, harness.taskRepo.activeMonthDetailSubscriptions)
    }

    @Test
    fun `settings sign out confirmation dialog survives state restoration`() {
        val restorationTester = StateRestorationTester(composeTestRule)
        val uiState =
            SettingsUiState(
                userAccount =
                    UserAccount(
                        uid = "test-uid-1",
                        displayName = "Example User",
                        email = "example@example.com",
                    ),
            )

        restorationTester.setContent {
            SeshatTheme {
                SettingsScreen(
                    uiState = uiState,
                    onIntent = {},
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_durability")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sign_out_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_sign_out_dialog").assertIsDisplayed()

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_sign_out_dialog").assertIsDisplayed()
    }

    @Test
    fun `settings delete account dialog confirms deletion, disables when offline, and surfaces errors`() {
        var deleteConfirmed = false
        var errorDismissed = false
        var isOffline by mutableStateOf(true)
        var deletionState by mutableStateOf(AccountDeletionUiState())
        val sampleAccount =
            UserAccount(
                uid = "test-uid-1",
                displayName = "Example User",
                email = "example@example.com",
            )

        composeTestRule.setContent {
            SeshatTheme {
                SettingsScreen(
                    uiState = SettingsUiState(userAccount = sampleAccount, isOffline = isOffline),
                    onIntent = {},
                    onNavigateBack = {},
                    accountDeletionState = deletionState,
                    onDeleteAccount = { deleteConfirmed = true },
                    onDismissDeleteAccountError = { errorDismissed = true },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_about")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_delete_account_offline_note").assertIsDisplayed()

        // Go online -> button enables and opens confirmation dialog
        isOffline = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_dialog").assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_delete_account_confirm_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(deleteConfirmed)

        // Show in-progress state -> sign-out and delete buttons disabled, progress indicator visible
        deletionState = AccountDeletionUiState(isDeleting = true)
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("settings_delete_account_progress", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_sign_out_button").assertIsNotEnabled()

        // Show error dialog and dismiss
        deletionState = AccountDeletionUiState(error = AccountDeletionError.WRONG_ACCOUNT)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_error_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_delete_account_error_dismiss_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(errorDismissed)
    }

    @Test
    fun `double tapping archive detail back button pops only once and launchSingleTop deduplicates month route`() {
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)
        val harness =
            TestHarness(
                initialActiveMonth = dec,
                today = LocalDate.of(2026, 12, 5),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Archived November task",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 11, 10),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )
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

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()

        // Rapid double-tap on the same archive month card should not push duplicate ArchiveMonth entries
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").performClick()
        composeTestRule.mainClock.advanceTimeBy(16L)
        composeTestRule.onNodeWithTag("archive_month_card_2026-11").performClick()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_month_screen").assertIsDisplayed()

        // Rapid double-tap on back during exit transition should pop ArchiveMonth once and stay on Archive
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(16L)
        composeTestRule.onNodeWithTag("archive_detail_back_button").performClick()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        assertEquals(0, harness.taskRepo.activeMonthDetailSubscriptions)
    }

    @Test
    fun `feed and daily reflection screens render loading indicators while loading`() {
        val month = YearMonth.of(2026, 11)
        val loadingState =
            JournalUiState(
                activeYearMonth = month,
                today = LocalDate.of(2026, 11, 20),
                pendingRolloverTarget = null,
                feed = MonthFeed(month, emptyList(), emptyList(), openTaskCount = 0),
                reflectionFeed = MonthFeed(month, emptyList(), emptyList(), openTaskCount = 0),
                isLoading = true,
            )

        var showReflection by mutableStateOf(false)
        composeTestRule.setContent {
            SeshatTheme {
                if (showReflection) {
                    DailyReflectionScreen(
                        uiState = loadingState,
                        onIntent = {},
                        onOpenArchive = {},
                        onOpenSettings = {},
                    )
                } else {
                    FeedScreen(
                        uiState = loadingState,
                        captureTextFlow = MutableStateFlow(""),
                        onIntent = {},
                        onOpenRollover = {},
                        onOpenDailyReflection = {},
                        onOpenArchive = {},
                        onOpenSettings = {},
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_loading_indicator").assertIsDisplayed()

        composeTestRule.runOnUiThread { showReflection = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reflection_loading_indicator").assertIsDisplayed()
    }

    @Test
    fun `task row exposes state description and carryover pill announces plural history`() {
        val nov = YearMonth.of(2026, 11)
        val harness =
            TestHarness(
                initialActiveMonth = nov,
                today = LocalDate.of(2026, 11, 20),
                initialTasks =
                    listOf(
                        Task(
                            id = "a11y-1",
                            title = "Carry over task",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 10, 5),
                            activeMonth = nov,
                            carryoverCount = 1,
                            originTaskId = "orig-1",
                            createdAt = Instant.ofEpochMilli(10L),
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

        composeTestRule
            .onNodeWithTag("task_row_a11y-1")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Open"))
        composeTestRule.onNodeWithContentDescription("Carried over 1 month").assertIsDisplayed()
    }

    @Test
    fun `archive month screen hides stale detail from previous month while loading new month`() {
        val october = YearMonth.of(2026, 10)
        val november = YearMonth.of(2026, 11)
        val staleOctoberDetail =
            ArchivedMonthDetail(
                yearMonth = october,
                monthlySpread = emptyList(),
                dailyLogs =
                    listOf(
                        DailyLogSection(
                            date = LocalDate.of(2026, 10, 12),
                            tasks =
                                listOf(
                                    Task(
                                        id = "oct-task-1",
                                        title = "Stale October task",
                                        status = TaskStatus.DONE,
                                        loggedDate = LocalDate.of(2026, 10, 12),
                                        activeMonth = october,
                                        createdAt = Instant.ofEpochMilli(10L),
                                    ),
                                ),
                        ),
                    ),
            )

        composeTestRule.setContent {
            SeshatTheme {
                ArchiveMonthScreen(
                    yearMonth = november,
                    detail = staleOctoberDetail,
                    isLoading = false,
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_detail_month_header").assertTextContains("November 2026")
        composeTestRule.onNodeWithText("Stale October task").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Loading November 2026").assertIsDisplayed()
    }
}
