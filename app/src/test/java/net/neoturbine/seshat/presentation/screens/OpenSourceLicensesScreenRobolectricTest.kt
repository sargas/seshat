package net.neoturbine.seshat.presentation.screens

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import net.neoturbine.seshat.presentation.licenses.OpenSourceLicensesIntent
import net.neoturbine.seshat.presentation.licenses.OpenSourceLicensesUiState
import net.neoturbine.seshat.testutil.SeshatUiTestHarness
import net.neoturbine.seshat.testutil.sampleOpenSourceLibraries
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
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
    fun `error state renders retry button and dispatches RetryLoad intent`() {
        composeTestRule.enableAccessibilityChecks()
        var retried = false

        composeTestRule.setContent {
            SeshatTheme {
                OpenSourceLicensesScreen(
                    uiState = OpenSourceLicensesUiState(isLoading = false, hasLoadError = true),
                    onIntent = { intent ->
                        if (intent == OpenSourceLicensesIntent.RetryLoad) retried = true
                    },
                    onNavigateBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("licenses_load_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("licenses_retry_button").performClick()
        assertTrue(retried)
    }

    @Test
    fun `detail dialog invokes website handler when website link is tapped`() {
        composeTestRule.enableAccessibilityChecks()
        val library = sampleOpenSourceLibraries().first { it.id == "font:jetbrains-mono" }
        var openedUrl: String? = null

        composeTestRule.setContent {
            SeshatTheme {
                OpenSourceLicensesScreen(
                    uiState =
                        OpenSourceLicensesUiState(
                            isLoading = false,
                            libraries = listOf(library),
                            selectedLibrary = library,
                        ),
                    onIntent = {},
                    onNavigateBack = {},
                    onOpenWebsite = { openedUrl = it },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("license_detail_website_button").performClick()
        assertEquals("https://github.com/JetBrains/JetBrainsMono", openedUrl)
    }
}
