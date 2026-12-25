package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class AccountSyncCardRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `renders identity fallbacks sync status and sign-out or delete availability across states`() {
        var account by mutableStateOf<UserAccount?>(
            UserAccount(
                uid = "uid-1",
                displayName = "Example User",
                email = "example@example.com",
            ),
        )
        var isOffline by mutableStateOf(false)
        var isExporting by mutableStateOf(false)
        var isDeleting by mutableStateOf(false)
        var exportClicks = 0
        var signOutClicks = 0
        var deleteClicks = 0

        composeTestRule.enableAccessibilityChecks()
        composeTestRule.setContent {
            SeshatTheme {
                AccountSyncCard(
                    userAccount = account,
                    isOffline = isOffline,
                    onExportDataClick = { exportClicks++ },
                    isExportingData = isExporting,
                    onSignOutClick = { signOutClicks++ },
                    onDeleteAccountClick = { deleteClicks++ },
                    isDeletingAccount = isDeleting,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Signed in + online: name, email, active sync pill, all actions enabled
        composeTestRule.onNodeWithTag("settings_account_name").assertTextEquals("Example User")
        composeTestRule.onNodeWithTag("settings_account_email").assertTextEquals("example@example.com")
        composeTestRule.onNodeWithText("Cloud sync active").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_delete_account_offline_note").assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_export_data_button").assertIsEnabled().performClick()
        composeTestRule.onNodeWithTag("settings_sign_out_button").assertIsEnabled().performClick()
        composeTestRule.onNodeWithTag("settings_delete_account_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, exportClicks)
        assertEquals(1, signOutClicks)
        assertEquals(1, deleteClicks)

        // Email-only account avoids duplicating email line
        composeTestRule.runOnUiThread {
            account = UserAccount(uid = "uid-2", displayName = null, email = "solo@example.com")
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_account_name").assertTextEquals("solo@example.com")
        composeTestRule.onNodeWithTag("settings_account_email").assertDoesNotExist()

        // Offline disables export & delete account buttons and surfaces offline note
        composeTestRule.runOnUiThread { isOffline = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Offline · changes saved locally").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_export_data_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_delete_account_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_delete_account_offline_note").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_sign_out_button").assertIsEnabled()

        // In-progress export disables all account actions and shows spinner label
        composeTestRule.runOnUiThread {
            isOffline = false
            isExporting = true
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_export_data_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_export_data_progress", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Exporting journal…").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_sign_out_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_delete_account_button").assertIsNotEnabled()

        // In-progress account deletion disables all actions and shows spinner label
        composeTestRule.runOnUiThread {
            isExporting = false
            isDeleting = true
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_export_data_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_sign_out_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_delete_account_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("settings_delete_account_progress", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Deleting account…").assertIsDisplayed()

        // Signed out fallback hides account action buttons
        composeTestRule.runOnUiThread {
            isDeleting = false
            account = null
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_account_name").assertTextEquals("Google Account")
        composeTestRule.onNodeWithTag("settings_export_data_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_sign_out_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("settings_delete_account_button").assertDoesNotExist()

        composeTestRule.onRoot().tryPerformAccessibilityChecks()
    }
}
