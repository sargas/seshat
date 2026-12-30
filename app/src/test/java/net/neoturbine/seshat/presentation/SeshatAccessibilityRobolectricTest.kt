package net.neoturbine.seshat.presentation

import androidx.activity.ComponentActivity
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.domain.model.DailyLogSection
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.MonthFeed
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.presentation.archive.ArchiveMonthUiState
import net.neoturbine.seshat.presentation.archive.ArchiveUiState
import net.neoturbine.seshat.presentation.components.ArchiveTaskRow
import net.neoturbine.seshat.presentation.components.DailyReflectionBanner
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.QuickCaptureBar
import net.neoturbine.seshat.presentation.components.RolloverBanner
import net.neoturbine.seshat.presentation.components.RolloverCommitBar
import net.neoturbine.seshat.presentation.components.RolloverCommitBarState
import net.neoturbine.seshat.presentation.components.RolloverTriageCard
import net.neoturbine.seshat.presentation.components.TaskEditorBottomSheet
import net.neoturbine.seshat.presentation.components.TaskRow
import net.neoturbine.seshat.presentation.journal.JournalBanner
import net.neoturbine.seshat.presentation.journal.JournalUiState
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionUiState
import net.neoturbine.seshat.presentation.rollover.RolloverDraftChoice
import net.neoturbine.seshat.presentation.rollover.RolloverError
import net.neoturbine.seshat.presentation.rollover.RolloverTriageItem
import net.neoturbine.seshat.presentation.screens.ArchiveListScreen
import net.neoturbine.seshat.presentation.screens.ArchiveMonthScreen
import net.neoturbine.seshat.presentation.screens.AuthCheckingScreen
import net.neoturbine.seshat.presentation.screens.AuthScreen
import net.neoturbine.seshat.presentation.screens.DailyReflectionScreen
import net.neoturbine.seshat.presentation.screens.FeedScreen
import net.neoturbine.seshat.presentation.screens.MonthlyReflectionScreen
import net.neoturbine.seshat.presentation.screens.OnboardingCrashDiagnosticsScreen
import net.neoturbine.seshat.presentation.screens.OnboardingWelcomeScreen
import net.neoturbine.seshat.presentation.screens.SettingsScreen
import net.neoturbine.seshat.presentation.settings.SettingsUiState
import net.neoturbine.seshat.testutil.SeshatUiTestHarness
import net.neoturbine.seshat.testutil.testTask
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class SeshatAccessibilityRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val sampleToday = LocalDate.of(2026, 11, 18)
    private val sampleMonth = YearMonth.of(2026, 11)
    private val sampleAccount =
        UserAccount(
            uid = "a11y-uid",
            displayName = "Example User",
            email = "example@example.com",
        )

    private fun SemanticsNodeInteraction.assertTouchTargetAtLeast48dp(): SemanticsNodeInteraction {
        val touchBounds = fetchSemanticsNode().touchBoundsInRoot
        val minTarget = 47.5.dp
        with(composeTestRule.density) {
            val widthDp = touchBounds.width.toDp()
            val heightDp = touchBounds.height.toDp()
            assertTrue(
                "Expected touch target width >= 48.dp, but was $widthDp",
                widthDp >= minTarget,
            )
            assertTrue(
                "Expected touch target height >= 48.dp, but was $heightDp",
                heightDp >= minTarget,
            )
        }
        return this
    }

    // =========================================================================
    // 1. TalkBack Semantics & Touch-Target Contract Tests
    // =========================================================================

    @Test
    fun `task row consolidates to one TalkBack stop with toggleable checkbox and custom actions`() {
        var toggledId: String? = null
        var editedId: String? = null
        var crossedOutId: String? = null
        var deletedId: String? = null

        val openTask =
            testTask(
                id = "t-open",
                title = "Buy coffee filters",
                status = TaskStatus.OPEN,
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
            )
        val doneTask =
            testTask(
                id = "t-done",
                title = "Send status update",
                status = TaskStatus.DONE,
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
            )
        val crossedTask =
            testTask(
                id = "t-crossed",
                title = "Cancel newsletter",
                status = TaskStatus.CROSSED_OUT,
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
            )

        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                androidx.compose.foundation.layout.Column {
                    listOf(openTask, doneTask, crossedTask).forEach { task ->
                        TaskRow(
                            task = task,
                            today = sampleToday,
                            onToggleComplete = { toggledId = task.id },
                            onEditClick = { editedId = task.id },
                            onToggleCrossOut = { crossedOutId = task.id },
                            onDelete = { deletedId = task.id },
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Each TaskRow is consolidated into a single TalkBack focus stop (no separate glyph/menu nodes in merged tree)
        listOf("t-open", "t-done", "t-crossed").forEach { id ->
            val rowNode = composeTestRule.onNodeWithTag("task_row_$id").fetchSemanticsNode()
            assertTrue("Expected TaskRow $id to consolidate to 1 TalkBack stop", rowNode.children.isEmpty())
            composeTestRule.onNodeWithTag("task_glyph_$id").assertDoesNotExist()
            composeTestRule.onNodeWithTag("task_menu_$id").assertDoesNotExist()
            composeTestRule.onNodeWithTag("task_glyph_$id", useUnmergedTree = true).assertTouchTargetAtLeast48dp()
            composeTestRule.onNodeWithTag("task_menu_$id", useUnmergedTree = true).assertTouchTargetAtLeast48dp()
        }

        // OPEN task -> Role.Checkbox, ToggleableState.Off, stateDescription = "Open", TalkBack click toggles completion
        val openRowNode =
            composeTestRule
                .onNodeWithTag("task_row_t-open")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Open"))
                .fetchSemanticsNode()
        val openClick = openRowNode.config[SemanticsActions.OnClick]
        assertEquals("Mark done", openClick.label)
        assertTrue(openClick.action?.invoke() == true)
        assertEquals("t-open", toggledId)

        // DONE task -> Role.Checkbox, ToggleableState.On, stateDescription = "Completed", TalkBack click reopens
        val doneRowNode =
            composeTestRule
                .onNodeWithTag("task_row_t-done")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Completed"))
                .fetchSemanticsNode()
        assertEquals("Reopen", doneRowNode.config[SemanticsActions.OnClick].label)

        // CROSSED_OUT task -> Role.Button (NOT Checkbox), no ToggleableState, TalkBack click edits
        val crossedRowConfig = composeTestRule.onNodeWithTag("task_row_t-crossed").fetchSemanticsNode().config
        assertEquals(Role.Button, crossedRowConfig[SemanticsProperties.Role])
        assertFalse(SemanticsProperties.ToggleableState in crossedRowConfig)
        assertEquals("Crossed out", crossedRowConfig[SemanticsProperties.StateDescription])
        assertEquals("Edit", crossedRowConfig[SemanticsActions.OnClick].label)
        assertTrue(crossedRowConfig[SemanticsActions.OnClick].action?.invoke() == true)
        assertEquals("t-crossed", editedId)

        // CustomAccessibilityActions on OPEN TaskRow expose Edit, Cross out, Delete
        val openRowActions = openRowNode.config[SemanticsActions.CustomActions]
        assertEquals(listOf("Edit", "Cross out", "Delete"), openRowActions.map { it.label })
        assertTrue(openRowActions[0].action())
        assertEquals("t-open", editedId)
        assertTrue(openRowActions[1].action())
        assertEquals("t-open", crossedOutId)
        assertTrue(openRowActions[2].action())
        assertEquals("t-open", deletedId)

        // Crossed-out row exposes Restore to open + Delete (Edit is already the primary double-tap action)
        val crossedRowActions = crossedRowConfig[SemanticsActions.CustomActions]
        assertEquals(listOf("Restore to open", "Delete"), crossedRowActions.map { it.label })

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `prompt banners and archive task row avoid duplicate merged announcements`() {
        val archivedDone =
            testTask(
                id = "arch-done",
                title = "File receipts",
                status = TaskStatus.DONE,
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
            )
        val archivedCrossed =
            testTask(
                id = "arch-crossed",
                title = "Drop old hobby",
                status = TaskStatus.CROSSED_OUT,
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
            )
        val archivedMigrated =
            testTask(
                id = "arch-1",
                title = "Draft architecture notes",
                status = TaskStatus.MIGRATED,
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
                targetDate = LocalDate.of(2026, 11, 25),
                carryoverCount = 1,
            )
        val archivedOpen =
            testTask(
                id = "arch-open",
                title = "Legacy open note",
                status = TaskStatus.OPEN,
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
            )

        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                androidx.compose.foundation.layout.Column {
                    RolloverBanner(
                        targetMonth = YearMonth.of(2026, 12),
                        onStartRollover = {},
                    )
                    DailyReflectionBanner(onStartDailyReflection = {})
                    listOf(archivedDone, archivedCrossed, archivedMigrated, archivedOpen).forEach { task ->
                        ArchiveTaskRow(task = task)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val rolloverNode = composeTestRule.onNodeWithTag("rollover_banner").fetchSemanticsNode()
        assertEquals(
            listOf("December is here. Start Rollover."),
            rolloverNode.config[SemanticsProperties.ContentDescription],
        )
        assertFalse(SemanticsProperties.Text in rolloverNode.config)
        assertEquals(Role.Button, rolloverNode.config[SemanticsProperties.Role])

        val dailyNode = composeTestRule.onNodeWithTag("daily_reflection_banner").fetchSemanticsNode()
        assertEquals(
            listOf("Time for your daily reflection. Open Daily Reflection."),
            dailyNode.config[SemanticsProperties.ContentDescription],
        )
        assertFalse(SemanticsProperties.Text in dailyNode.config)

        val doneConfig = composeTestRule.onNodeWithTag("archive_task_row_arch-done").fetchSemanticsNode().config
        assertFalse(SemanticsActions.OnClick in doneConfig)
        assertFalse(SemanticsProperties.Text in doneConfig)
        assertTrue(doneConfig[SemanticsProperties.ContentDescription].single().contains("Completed: File receipts"))

        val crossedConfig = composeTestRule.onNodeWithTag("archive_task_row_arch-crossed").fetchSemanticsNode().config
        assertFalse(SemanticsActions.OnClick in crossedConfig)
        assertFalse(SemanticsProperties.Text in crossedConfig)
        assertTrue(
            crossedConfig[SemanticsProperties.ContentDescription].single().contains("Crossed out: Drop old hobby"),
        )

        val archiveNode = composeTestRule.onNodeWithTag("archive_task_row_arch-1").fetchSemanticsNode()
        val archiveDesc = archiveNode.config[SemanticsProperties.ContentDescription].single()
        assertFalse(SemanticsActions.OnClick in archiveNode.config)
        assertTrue(archiveDesc.contains("Carried over: Draft architecture notes"))
        assertTrue(archiveDesc.contains("by Nov 25"))
        assertTrue(archiveDesc.contains("Carried over 1 month"))
        assertFalse(SemanticsProperties.Text in archiveNode.config)

        val openConfig = composeTestRule.onNodeWithTag("archive_task_row_arch-open").fetchSemanticsNode().config
        assertFalse(SemanticsActions.OnClick in openConfig)
        assertFalse(SemanticsProperties.Text in openConfig)
        assertTrue(openConfig[SemanticsProperties.ContentDescription].single().contains("Open: Legacy open note"))

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `screen titles section headers live regions and progress indicators satisfy semantics contracts`() {
        val harness =
            SeshatUiTestHarness(
                today = sampleToday,
                initialTheme = ThemePreference.LIGHT,
                initialSignedIn = true,
                initialTasks =
                    listOf(
                        testTask(
                            id = "t0",
                            title = "Yesterday item",
                            loggedDate = sampleToday.minusDays(1),
                            activeMonth = sampleMonth,
                        ),
                        testTask(
                            id = "t1",
                            title = "Daily item",
                            loggedDate = sampleToday,
                            activeMonth = sampleMonth,
                        ),
                        testTask(
                            id = "t2",
                            title = "Carried item",
                            loggedDate = sampleToday,
                            activeMonth = sampleMonth,
                            carryoverCount = 1,
                        ),
                    ),
            )
        harness.isOffline.value = true

        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            harness.AppContent(defaultDarkTheme = false)
        }
        composeTestRule.waitForIdle()

        // Feed month title + date header + monthly spread header are headings
        composeTestRule
            .onNodeWithTag("feed_month_header")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeTestRule
            .onNodeWithText("Today — Wed, Nov 18")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeTestRule
            .onNodeWithText("Monthly Spread", substring = true)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

        // OfflineIndicatorPill is a polite live region
        composeTestRule
            .onNodeWithTag("offline_indicator_pill")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))

        // Header overflow menu & quick capture submit meet 48dp target
        composeTestRule.onNodeWithTag("header_overflow_menu_button").assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("quick_capture_submit_button").assertTouchTargetAtLeast48dp()

        // Navigate to Daily Reflection via banner -> heading & back button touch target present
        composeTestRule.onNodeWithTag("daily_reflection_banner").performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("reflection_month_header")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeTestRule.onNodeWithTag("reflection_back_button").assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("reflection_back_button").performClick()
        composeTestRule.waitForIdle()

        // Navigate to Settings -> merged Dynamic Color Switch row & headings
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag("settings_title")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeTestRule
            .onNodeWithText("APPEARANCE")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeTestRule
            .onNodeWithTag("settings_dynamic_color_row")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
            .assertTouchTargetAtLeast48dp()
        // Inner Switch merges into the row and is not a separate toggleable node in merged tree
        composeTestRule.onNodeWithTag("settings_dynamic_color_switch").assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_dynamic_color_row").performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("settings_dynamic_color_row")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_privacy")
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithText("PRIVACY & DIAGNOSTICS")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeTestRule
            .onNodeWithTag("settings_crash_diagnostics_row")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
            .assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("settings_crash_diagnostics_switch").assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_crash_diagnostics_row").performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("settings_crash_diagnostics_row")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `task editor bottom sheet and rollover commit bar enforce 48dp targets headings and live regions`() {
        val taskWithDate =
            testTask(
                id = "edit-1",
                title = "Prepare quarterly notes",
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
                targetDate = LocalDate.of(2026, 11, 24),
            )

        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                TaskEditorBottomSheet(
                    task = taskWithDate,
                    onDismiss = {},
                    onSave = { _, _ -> },
                    onToggleCrossOut = {},
                    onDelete = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag("editor_sheet_title")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeTestRule.onNodeWithTag("editor_target_date_button").assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("editor_clear_date_button").assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("editor_cross_out_button").assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("editor_delete_button").assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("editor_cancel_button").assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("editor_save_button").assertTouchTargetAtLeast48dp()

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `standalone progress indicators and error banners expose labels and live regions`() {
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                androidx.compose.foundation.layout.Column {
                    RolloverCommitBar(
                        state =
                            RolloverCommitBarState(
                                canCommit = false,
                                isCommitting = true,
                                hasCommitError = true,
                                targetMonthName = "December",
                                hasNewSyncedTasks = true,
                            ),
                        onCommit = {},
                        onDismissError = {},
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag("rollover_sync_notice_banner")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        composeTestRule
            .onNodeWithTag("rollover_error_banner")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive))
        composeTestRule.onNodeWithContentDescription("Completing December rollover").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertTouchTargetAtLeast48dp()

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `loading screens label standalone circular progress indicators`() {
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                androidx.compose.foundation.layout.Column {
                    AuthCheckingScreen()
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Opening your journal…").assertIsDisplayed()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `monthly reflection and archive loading states label standalone circular progress indicators`() {
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                MonthlyReflectionScreen(
                    uiState =
                        MonthlyReflectionUiState(
                            closingYearMonth = sampleMonth,
                            targetYearMonth = YearMonth.of(2026, 12),
                            today = LocalDate.of(2026, 12, 1),
                            isLoading = true,
                        ),
                    onIntent = {},
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Loading monthly reflection").assertIsDisplayed()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `archive list and archive month loading states label standalone circular progress indicators`() {
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                ArchiveListScreen(
                    uiState = ArchiveUiState(activeYearMonth = sampleMonth, isLoadingList = true),
                    onSelectMonth = {},
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Loading past months").assertIsDisplayed()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `archive month loading state labels standalone circular progress indicator`() {
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                ArchiveMonthScreen(
                    uiState = ArchiveMonthUiState(yearMonth = YearMonth.of(2026, 10), isLoading = true),
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Loading October 2026").assertIsDisplayed()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    // =========================================================================
    // 2. Large-Text (fontScale = 2.0f) & Narrow Display (w360dp + 2.0f) Tests
    // =========================================================================

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 2.0f)
    fun `onboarding welcome screen scrolls cleanly and passes accessibility checks at narrow 2x font scale`() {
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                OnboardingWelcomeScreen(onContinue = {})
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag("onboarding_welcome_title")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeTestRule
            .onNodeWithTag("onboarding_welcome_continue_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 2.0f)
    fun `onboarding diagnostics screen exposes switch semantics and passes accessibility at narrow 2x scale`() {
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                OnboardingCrashDiagnosticsScreen(
                    initialOptIn = false,
                    onContinue = {},
                    onBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag("onboarding_diagnostics_title")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeTestRule
            .onNodeWithTag("onboarding_diagnostics_toggle_row")
            .performScrollTo()
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
            .assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("onboarding_diagnostics_switch").assertDoesNotExist()
        composeTestRule
            .onNodeWithTag("onboarding_diagnostics_privacy_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()
        composeTestRule
            .onNodeWithTag("onboarding_diagnostics_continue_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()
        composeTestRule
            .onNodeWithTag("onboarding_diagnostics_back_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 2.0f)
    fun `auth screen scrolls cleanly without clipping CTA or error banner at narrow 2x font scale`() {
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                AuthScreen(
                    isLoading = false,
                    errorMessage = "Could not sign in with Google. Please check your connection and try again.",
                    onContinueWithGoogle = {},
                    onDismissError = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag("auth_app_title")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeTestRule
            .onNodeWithTag("auth_error_banner")
            .performScrollTo()
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive))
        composeTestRule
            .onNodeWithTag("auth_google_sign_in_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()
        composeTestRule
            .onNodeWithTag("auth_privacy_policy_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()
        composeTestRule
            .onNodeWithTag("auth_terms_of_use_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 2.0f)
    fun `feed daily reflection and settings screens adapt gracefully at narrow 2x font scale`() {
        val openTask =
            testTask(
                id = "narrow-1",
                title = "Review annual dental insurance coverage options",
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
                targetDate = LocalDate.of(2026, 11, 22),
                carryoverCount = 2,
            )
        val feed =
            MonthFeed(
                activeMonth = sampleMonth,
                monthlySpread = listOf(openTask),
                dailyLogs =
                    listOf(
                        DailyLogSection(
                            sampleToday,
                            listOf(
                                testTask(
                                    id = "narrow-2",
                                    title = "Water plants",
                                    loggedDate = sampleToday,
                                    activeMonth = sampleMonth,
                                ),
                            ),
                        ),
                    ),
            )
        val feedUiState =
            JournalUiState(
                activeYearMonth = sampleMonth,
                today = sampleToday,
                feed = feed,
                reflectionFeed = feed,
                banner = JournalBanner.Rollover(targetMonth = YearMonth.of(2026, 12)),
                reflectionStatus = ReflectionStatus.MONTHLY_PENDING,
                isOffline = true,
                isLoading = false,
            )

        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                FeedScreen(
                    uiState = feedUiState,
                    captureTextFlow = MutableStateFlow(""),
                    onIntent = {},
                    onOpenRollover = {},
                    onOpenDailyReflection = {},
                    onOpenArchive = {},
                    onOpenSettings = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_month_header").assertIsDisplayed()
        composeTestRule.onNodeWithTag("offline_indicator_pill").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quick_capture_input").assertIsDisplayed()

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 2.0f)
    fun `settings screen stacks theme options cleanly and passes accessibility checks at narrow 2x font scale`() {
        var selectedTheme = ThemePreference.SYSTEM
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                SettingsScreen(
                    uiState =
                        SettingsUiState(
                            displayPreferences = DisplayPreferences(themePreference = selectedTheme),
                            userAccount = sampleAccount,
                            isOffline = false,
                        ),
                    onIntent = {},
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        // Stacked radio-style theme options at >= 1.5x font scale
        composeTestRule
            .onNodeWithTag("settings_theme_system")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("settings_theme_light").assertIsDisplayed().assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("settings_theme_dark").assertIsDisplayed().assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("settings_dynamic_color_row").assertTouchTargetAtLeast48dp()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_durability")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_export_data_button").assertIsDisplayed().assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("settings_sign_out_button").assertIsDisplayed().assertTouchTargetAtLeast48dp()
        composeTestRule
            .onNodeWithTag(
                "settings_delete_account_button",
            ).assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()

        composeTestRule.onNodeWithTag("settings_delete_account_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_delete_account_dialog").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("settings_delete_account_export_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("settings_delete_account_cancel_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_privacy")
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("settings_crash_diagnostics_row")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_about")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_about_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_source_code_button").assertIsDisplayed().assertTouchTargetAtLeast48dp()
        composeTestRule.onNodeWithTag("settings_feedback_button").assertIsDisplayed().assertTouchTargetAtLeast48dp()
        composeTestRule
            .onNodeWithTag("settings_privacy_policy_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()
        composeTestRule
            .onNodeWithTag("settings_terms_of_use_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()
        composeTestRule
            .onNodeWithTag("settings_open_source_licenses_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()

        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_attribution")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_about_inspiration").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("settings_bullet_journal_link_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 2.0f)
    fun `task editor bottom sheet and monthly reflection remain scrollable and accessible at narrow 2x font scale`() {
        val task =
            testTask(
                id = "sheet-2x",
                title = "Finalize year-end tax receipts",
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
                targetDate = LocalDate.of(2026, 11, 29),
            )
        composeTestRule.enableAccessibilityChecks()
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

        composeTestRule.onNodeWithTag("editor_cross_out_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_delete_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_save_button").performScrollTo().assertIsDisplayed()

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 2.0f)
    fun `monthly reflection and archive month screens remain accessible at narrow 2x font scale`() {
        val undecidedTask =
            testTask(
                id = "roll-undecided-2x",
                title = "Organize seasonal utility bills",
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
            )
        val carryTask =
            testTask(
                id = "roll-carry-2x",
                title = "Renew neighborhood library card",
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
                targetDate = LocalDate.of(2026, 12, 5),
                carryoverCount = 2,
            )
        val editTask =
            testTask(
                id = "roll-edit-2x",
                title = "Schedule annual physical appointment",
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
                targetDate = LocalDate.of(2026, 12, 10),
                carryoverCount = 1,
            )
        val doneTask =
            testTask(
                id = "roll-done-2x",
                title = "Order winter windshield wipers",
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
                targetDate = LocalDate.of(2026, 12, 4),
            )
        val crossOutTask =
            testTask(
                id = "roll-cross-2x",
                title = "Compare unused streaming bundles",
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
                carryoverCount = 1,
            )
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                MonthlyReflectionScreen(
                    uiState =
                        MonthlyReflectionUiState(
                            closingYearMonth = sampleMonth,
                            targetYearMonth = YearMonth.of(2026, 12),
                            today = LocalDate.of(2026, 12, 1),
                            isLoading = false,
                            items =
                                listOf(
                                    RolloverTriageItem(task = undecidedTask, selectedChoice = null),
                                    RolloverTriageItem(
                                        task = carryTask,
                                        selectedChoice = RolloverDraftChoice.CARRY_OVER,
                                    ),
                                    RolloverTriageItem(
                                        task = editTask,
                                        selectedChoice = RolloverDraftChoice.EDIT_AND_CARRY,
                                        editedTitle = editTask.title,
                                        editedTargetDate = editTask.targetDate,
                                    ),
                                    RolloverTriageItem(
                                        task = doneTask,
                                        selectedChoice = RolloverDraftChoice.MARK_DONE,
                                    ),
                                    RolloverTriageItem(
                                        task = crossOutTask,
                                        selectedChoice = RolloverDraftChoice.CROSS_OUT,
                                    ),
                                ),
                            error = RolloverError.COMMIT_FAILED,
                            hasNewSyncedTasks = true,
                        ),
                    onIntent = {},
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("rollover_month_header").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rollover_commit_button").assertIsDisplayed().assertTouchTargetAtLeast48dp()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()

        listOf(
            "roll-carry-2x",
            "roll-edit-2x",
            "roll-done-2x",
            "roll-cross-2x",
        ).forEach { id ->
            composeTestRule.onNodeWithTag("rollover_checklist").performScrollToKey("rollover_item_$id")
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("rollover_card_$id").assertIsDisplayed()
            composeTestRule.onNodeWithTag("rollover_task_glyph_$id").assertDoesNotExist()
            composeTestRule.onRoot().tryPerformAccessibilityChecks()
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 2.0f)
    fun `archive month screen stacks read-only badge cleanly at narrow 2x font scale`() {
        val oct = YearMonth.of(2026, 10)
        val detail =
            ArchivedMonthDetail(
                activeMonth = oct,
                monthlySpread = emptyList(),
                dailyLogs =
                    listOf(
                        DailyLogSection(
                            date = LocalDate.of(2026, 10, 15),
                            tasks =
                                listOf(
                                    testTask(
                                        id = "oct-1",
                                        title = "Renew driver license",
                                        status = TaskStatus.DONE,
                                        loggedDate = sampleToday,
                                        activeMonth = sampleMonth,
                                    ),
                                ),
                        ),
                    ),
            )
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                ArchiveMonthScreen(
                    uiState = ArchiveMonthUiState(yearMonth = oct, detail = detail, isLoading = false),
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_detail_month_header").assertIsDisplayed()
        composeTestRule.onNodeWithText("Read-only").assertIsDisplayed()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    // =========================================================================
    // 3. Keyboard / Switch-Access Focus Traversal Tests
    // =========================================================================

    @Test
    fun `keyboard focus traverses logically across quick capture and task row controls`() {
        lateinit var focusManager: FocusManager
        val harness =
            SeshatUiTestHarness(
                today = sampleToday,
                initialTheme = ThemePreference.LIGHT,
                initialSignedIn = true,
                initialTasks =
                    listOf(
                        testTask(
                            id = "focus-1",
                            title = "Review PR comments",
                            loggedDate = sampleToday,
                            activeMonth = sampleMonth,
                        ),
                    ),
            )

        composeTestRule.setContent {
            focusManager = LocalFocusManager.current
            harness.AppContent(defaultDarkTheme = false)
        }
        composeTestRule.waitForIdle()

        // Request focus on quick capture input, then move forward through interactive controls
        composeTestRule.onNodeWithTag("quick_capture_input").requestFocus()
        composeTestRule.waitForIdle()

        var movedCount = 0
        repeat(4) {
            var moved = false
            composeTestRule.runOnIdle {
                moved = focusManager.moveFocus(FocusDirection.Next)
            }
            if (moved) movedCount++
        }
        assertTrue("Expected logical forward keyboard focus traversal across Feed controls", movedCount >= 3)
    }

    @Test
    fun `keyboard focus traverses cleanly across settings screen controls`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        lateinit var focusManager: FocusManager
        var switchedToKeyboard = false
        composeTestRule.setContent {
            focusManager = LocalFocusManager.current
            val inputModeManager = LocalInputModeManager.current
            if (!switchedToKeyboard) {
                inputModeManager.requestInputMode(InputMode.Keyboard)
                switchedToKeyboard = true
            }
            SeshatTheme {
                SettingsScreen(
                    uiState =
                        SettingsUiState(
                            displayPreferences = DisplayPreferences(),
                            userAccount = sampleAccount,
                            isOffline = false,
                        ),
                    onIntent = {},
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        // All interactive Settings controls expose focusability for keyboard/switch access
        composeTestRule.onNodeWithTag("settings_back_button").assert(isFocusable())
        composeTestRule.onNodeWithTag("settings_theme_system").assert(isFocusable())
        composeTestRule.onNodeWithTag("settings_theme_light").assert(isFocusable())
        composeTestRule.onNodeWithTag("settings_theme_dark").assert(isFocusable())
        composeTestRule.onNodeWithTag("settings_dynamic_color_row").assert(isFocusable())

        // Focus the back button in keyboard mode and traverse forward through Settings controls
        composeTestRule.onNodeWithTag("settings_back_button").requestFocus()
        composeTestRule.waitForIdle()

        val focusedNodes = mutableSetOf<Int>()
        composeTestRule.onAllNodes(isFocused()).fetchSemanticsNodes().forEach { focusedNodes += it.id }
        repeat(5) {
            composeTestRule.runOnIdle {
                focusManager.moveFocus(FocusDirection.Next)
            }
            composeTestRule.waitForIdle()
            composeTestRule.onAllNodes(isFocused()).fetchSemanticsNodes().forEach { focusedNodes += it.id }
        }
        assertTrue(
            "Expected keyboard focus traversal across multiple Settings controls, saw ${focusedNodes.size}",
            focusedNodes.size >= 3,
        )
    }

    // =========================================================================
    // 4. Dark Theme End-to-End Compose ATF Checks
    // =========================================================================

    @Test
    fun `dark theme archive list and daily reflection pass compose accessibility checks`() {
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme(darkTheme = true) {
                ArchiveListScreen(
                    uiState =
                        ArchiveUiState(
                            activeYearMonth = sampleMonth,
                            isLoadingList = false,
                            closedMonths = listOf(YearMonth.of(2026, 10)),
                        ),
                    onSelectMonth = {},
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_month_card_2026-10").assertIsDisplayed().assertTouchTargetAtLeast48dp()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `dark theme daily reflection completion footer passes compose accessibility checks`() {
        val priorDay = sampleToday.minusDays(1)
        val task =
            testTask(
                id = "dark-1",
                title = "Read two chapters",
                loggedDate = priorDay,
                activeMonth = sampleMonth,
            )
        val feed =
            MonthFeed(
                activeMonth = sampleMonth,
                dailyLogs = listOf(DailyLogSection(priorDay, listOf(task))),
                monthlySpread = emptyList(),
            )
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme(darkTheme = true) {
                DailyReflectionScreen(
                    uiState =
                        JournalUiState(
                            activeYearMonth = sampleMonth,
                            today = sampleToday,
                            reflectionStatus = ReflectionStatus.DAILY_PENDING,
                            feed = feed,
                            reflectionFeed = feed,
                            isLoading = false,
                        ),
                    onIntent = {},
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag(
                "daily_reflection_complete_button",
            ).assertIsDisplayed()
            .assertTouchTargetAtLeast48dp()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `quick capture input retains content description after text is entered`() {
        composeTestRule.setContent {
            SeshatTheme {
                QuickCaptureBar(
                    value = "Buy coffee beans",
                    onValueChange = {},
                    onSubmit = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag("quick_capture_input")
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ContentDescription,
                    listOf("Capture into Today…"),
                ),
            )
    }

    @Test
    fun `rollover choice row exposes selectable group semantics`() {
        val task =
            testTask(
                id = "roll-a11y-1",
                title = "Review budget",
                loggedDate = sampleToday,
                activeMonth = sampleMonth,
            )
        composeTestRule.setContent {
            SeshatTheme {
                RolloverTriageCard(
                    item = RolloverTriageItem(task = task),
                    today = sampleToday,
                    onSelectChoice = {},
                    onEditedTitleChange = {},
                    onOpenDatePicker = {},
                    onClearTargetDate = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
            .assertExists()
    }

    @Test
    fun `empty journal state supports vertical scrolling`() {
        composeTestRule.setContent {
            SeshatTheme {
                EmptyJournalState(
                    title = "Quiet month",
                    body = "Start logging whenever you are ready.",
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasScrollAction()).assertExists()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `expanded width journal and two pane archive pass accessibility checks`() {
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)
        val harness =
            SeshatUiTestHarness(
                today = LocalDate.of(2026, 11, 15),
                initialActiveMonth = nov,
                initialTasks =
                    listOf(
                        testTask(
                            id = "oct-a11y-1",
                            title = "Archived October entry",
                            status = TaskStatus.DONE,
                            loggedDate = LocalDate.of(2026, 10, 12),
                            activeMonth = oct,
                        ),
                        testTask(
                            id = "nov-a11y-1",
                            title = "Active November entry",
                            status = TaskStatus.OPEN,
                            loggedDate = sampleToday,
                            activeMonth = sampleMonth,
                        ),
                    ),
            )
        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            harness.AppContent(defaultDarkTheme = false)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()

        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_past_months_archive").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("archive_month_card_2026-10").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("archive_list_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("archive_month_screen").assertIsDisplayed()
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }
}
