package net.neoturbine.seshat.presentation.screens

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import net.neoturbine.seshat.testutil.FakeOpenSourceLicensesRepository
import net.neoturbine.seshat.testutil.SeshatUiTestHarness
import net.neoturbine.seshat.testutil.sampleOpenSourceLibraries
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class OpenSourceLicensesScreenRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `settings navigates to open source licenses shows detail dialog and returns cleanly`() {
        composeTestRule.enableAccessibilityChecks()
        val harness = SeshatUiTestHarness()

        composeTestRule.setContent {
            harness.AppContent()
        }
        composeTestRule.waitForIdle()

        // Navigate Feed -> Settings -> Open-source licenses
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_list").performScrollToKey("section_about")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_open_source_licenses_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("licenses_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("licenses_intro").assertIsDisplayed()
        composeTestRule.onNodeWithTag("licenses_list").performScrollToKey("license_item_font:jetbrains-mono")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("license_item_font:jetbrains-mono").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("license_detail_dialog").assertIsDisplayed()
        composeTestRule
            .onNodeWithTag(
                "license_detail_text",
            ).assertTextContains("SIL OPEN FONT LICENSE", substring = true)
        composeTestRule.onNodeWithTag("license_detail_close_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("license_detail_dialog").assertDoesNotExist()

        composeTestRule.onNodeWithTag("licenses_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
    }

    @Test
    fun `error state renders retry button and recovers when retry succeeds`() {
        composeTestRule.enableAccessibilityChecks()
        val repository = FakeOpenSourceLicensesRepository(failNextLoad = true)

        composeTestRule.setContent {
            SeshatTheme {
                OpenSourceLicensesScreen(
                    licensesRepository = repository,
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("licenses_load_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("licenses_retry_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("licenses_list").assertIsDisplayed()
        assertEquals(2, repository.loadCount)
    }

    @Test
    fun `detail dialog persists selection across state restoration and invokes website handler`() {
        composeTestRule.enableAccessibilityChecks()
        val restorationTester = StateRestorationTester(composeTestRule)
        val library = sampleOpenSourceLibraries().first { it.id == "font:jetbrains-mono" }
        val repository = FakeOpenSourceLicensesRepository(libraries = listOf(library))
        var openedUrl: String? = null

        restorationTester.setContent {
            SeshatTheme {
                OpenSourceLicensesScreen(
                    licensesRepository = repository,
                    onNavigateBack = {},
                    onOpenWebsite = { openedUrl = it },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("license_item_font:jetbrains-mono").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("license_detail_dialog").assertIsDisplayed()

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("license_detail_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("license_detail_website_button").performClick()
        assertEquals("https://github.com/JetBrains/JetBrainsMono", openedUrl)
    }
}
