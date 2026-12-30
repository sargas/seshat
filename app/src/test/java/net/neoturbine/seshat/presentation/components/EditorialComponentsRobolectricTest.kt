package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-xxhdpi")
class EditorialComponentsRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `openExternalUrl invokes override without UriHandler and swallows IllegalArgumentException`() {
        val openedByHandler = mutableListOf<String>()
        val openedByOverride = mutableListOf<String>()
        val recordingHandler =
            object : UriHandler {
                override fun openUri(uri: String) {
                    openedByHandler += uri
                }
            }
        val throwingHandler =
            object : UriHandler {
                override fun openUri(uri: String): Unit = throw IllegalArgumentException("No browser installed")
            }

        openExternalUrl(recordingHandler, "https://example.com/a") { openedByOverride += it }
        assertEquals(listOf("https://example.com/a"), openedByOverride)
        assertEquals(emptyList<String>(), openedByHandler)

        openExternalUrl(recordingHandler, "https://example.com/b", onOpenExternalUrl = null)
        assertEquals(listOf("https://example.com/b"), openedByHandler)

        // Must not throw when no browser can handle the URI
        openExternalUrl(throwingHandler, "https://example.com/c", onOpenExternalUrl = null)
    }

    @Test
    fun `EditorialSwitchRow toggles when enabled and ignores clicks when disabled`() {
        var checked by mutableStateOf(false)
        var enabled by mutableStateOf(true)
        var linkClicks = 0

        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    EditorialCard {
                        EditorialSwitchRow(
                            title = "Dynamic color",
                            subtitle = "Match your wallpaper",
                            checked = checked,
                            enabled = enabled,
                            onCheckedChange = { checked = it },
                            rowTestTag = "test_switch_row",
                            switchTestTag = "test_switch",
                        )
                    }
                    EditorialLinkButton(
                        label = "Read policy",
                        onClick = { linkClicks++ },
                        testTag = "test_link_button",
                        showExternalIcon = true,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("test_switch_row").performClick()
        composeTestRule.waitForIdle()
        assertEquals(true, checked)

        composeTestRule.runOnUiThread { enabled = false }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("test_switch_row").performClick()
        composeTestRule.waitForIdle()
        assertEquals(true, checked)

        composeTestRule.onNodeWithTag("test_link_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, linkClicks)
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `ThemePreferenceSelector renders segmented controls in normal font and radio buttons in large font`() {
        var selected by mutableStateOf(ThemePreference.SYSTEM)
        var isLargeFont by mutableStateOf(false)

        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                ThemePreferenceSelector(
                    selectedPreference = selected,
                    isLargeFont = isLargeFont,
                    onSelect = { selected = it },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_theme_dark").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals(ThemePreference.DARK, selected)

        composeTestRule.runOnUiThread { isLargeFont = true }
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("settings_theme_light")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(ThemePreference.LIGHT, selected)
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun `empty journal state supports vertical scrolling`() {
        composeTestRule.enableAccessibilityChecks()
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
        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }
}
