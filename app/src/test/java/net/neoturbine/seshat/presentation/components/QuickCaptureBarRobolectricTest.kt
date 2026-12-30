package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class QuickCaptureBarRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `gates submit on non-blank text clamps max length and handles button and IME submit`() {
        var value by mutableStateOf("")
        var submitCount = 0

        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                QuickCaptureBar(
                    value = value,
                    onValueChange = { value = it },
                    onSubmit = { submitCount++ },
                )
            }
        }
        composeTestRule.waitForIdle()

        // Empty state shows placeholder and disables submit
        composeTestRule.onNodeWithText("Capture into Today…", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("quick_capture_submit_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("quick_capture_input").performImeAction()
        composeTestRule.waitForIdle()
        assertEquals(0, submitCount)

        // Whitespace-only text keeps submit disabled and ignores IME Done
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput("   ")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("quick_capture_submit_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("quick_capture_input").performImeAction()
        composeTestRule.waitForIdle()
        assertEquals(0, submitCount)

        // Non-blank text hides placeholder, enables submit, and submits via both button & IME Done
        composeTestRule.runOnUiThread { value = "" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput("Buy espresso filters")
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("quick_capture_input")
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ContentDescription,
                    listOf("Capture into Today…"),
                ),
            )
        composeTestRule.onNodeWithText("Capture into Today…", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("quick_capture_submit_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, submitCount)

        composeTestRule.onNodeWithTag("quick_capture_input").performImeAction()
        composeTestRule.waitForIdle()
        assertEquals(2, submitCount)

        // Input longer than Task.MAX_TITLE_LENGTH is clamped cleanly
        composeTestRule.runOnUiThread { value = "" }
        composeTestRule.waitForIdle()
        val oversized = "a".repeat(Task.MAX_TITLE_LENGTH + 30)
        composeTestRule.onNodeWithTag("quick_capture_input").performTextInput(oversized)
        composeTestRule.waitForIdle()
        assertEquals(Task.MAX_TITLE_LENGTH, value.length)

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }
}
