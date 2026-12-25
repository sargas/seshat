package net.neoturbine.seshat.presentation.settings

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.testutil.FakeAuthSessionRepository
import net.neoturbine.seshat.testutil.FakeConnectivityRepository
import net.neoturbine.seshat.testutil.FakeJournalPreferencesRepository
import net.neoturbine.seshat.testutil.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val sampleAccount =
        UserAccount(
            uid = "uid-123",
            displayName = "Example User",
            email = "example@example.com",
        )

    @Test
    fun `observes display preferences account sync state and updates theme and dynamic color`() =
        runTest {
            val prefs = FakeJournalPreferencesRepository()
            val authRepo = FakeAuthSessionRepository(sampleAccount)
            val connectivityRepo = FakeConnectivityRepository()

            val viewModel =
                SettingsViewModel(
                    preferencesRepository = prefs,
                    authSessionRepository = authRepo,
                    connectivityRepository = connectivityRepo,
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            val initial = viewModel.uiState.value
            assertEquals(ThemePreference.SYSTEM, initial.displayPreferences.themePreference)
            assertFalse(initial.displayPreferences.dynamicColor)
            assertEquals(sampleAccount, initial.userAccount)
            assertFalse(initial.isOffline)

            viewModel.onIntent(SettingsIntent.SelectThemePreference(ThemePreference.DARK))
            viewModel.onIntent(SettingsIntent.SetDynamicColor(true))
            connectivityRepo.setOffline(true)
            advanceUntilIdle()

            val updated = viewModel.uiState.value
            assertEquals(ThemePreference.DARK, updated.displayPreferences.themePreference)
            assertTrue(updated.displayPreferences.dynamicColor)
            assertTrue(updated.isOffline)

            viewModel.onIntent(SettingsIntent.SelectThemePreference(ThemePreference.LIGHT))
            viewModel.onIntent(SettingsIntent.SetDynamicColor(false))
            connectivityRepo.setOffline(false)
            advanceUntilIdle()

            assertEquals(ThemePreference.LIGHT, viewModel.uiState.value.displayPreferences.themePreference)
            assertFalse(viewModel.uiState.value.displayPreferences.dynamicColor)
            assertFalse(viewModel.uiState.value.isOffline)
        }

    @Test
    fun `tracks account sign-out cleanly`() =
        runTest {
            val authRepo = FakeAuthSessionRepository(sampleAccount)
            val viewModel =
                SettingsViewModel(
                    preferencesRepository = FakeJournalPreferencesRepository(),
                    authSessionRepository = authRepo,
                    connectivityRepository = FakeConnectivityRepository(),
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            assertEquals(sampleAccount, viewModel.uiState.value.userAccount)

            authRepo.setAccount(null)
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.userAccount)
        }

    @Test
    fun `propagates preference write IO exceptions loudly`() {
        val prefs = FakeJournalPreferencesRepository().apply { failWrites = true }
        val viewModel =
            SettingsViewModel(
                preferencesRepository = prefs,
                authSessionRepository = FakeAuthSessionRepository(),
                connectivityRepository = FakeConnectivityRepository(),
            )

        assertThrows(IOException::class.java) {
            runTest(mainDispatcherRule.testDispatcher) {
                viewModel.onIntent(SettingsIntent.SelectThemePreference(ThemePreference.DARK))
                advanceUntilIdle()
            }
        }

        assertThrows(IOException::class.java) {
            runTest(mainDispatcherRule.testDispatcher) {
                viewModel.onIntent(SettingsIntent.SetDynamicColor(true))
                advanceUntilIdle()
            }
        }
    }
}
