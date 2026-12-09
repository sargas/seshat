package net.neoturbine.seshat.presentation.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `observes display preferences account sync state and updates theme and dynamic color`() =
        runTest {
            val prefs = FakeSettingsPrefsRepo()
            val sampleAccount =
                UserAccount(
                    uid = "uid-123",
                    displayName = "Example User",
                    email = "example@example.com",
                )
            val authRepo = FakeAuthSessionRepo(sampleAccount)
            val connectivityRepo = FakeConnectivityRepo(initialOffline = false)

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
            val prefs = FakeSettingsPrefsRepo()
            val sampleAccount =
                UserAccount(
                    uid = "uid-123",
                    displayName = "Example User",
                    email = "example@example.com",
                )
            val authRepo = FakeAuthSessionRepo(sampleAccount)
            val connectivityRepo = FakeConnectivityRepo(initialOffline = false)

            val viewModel =
                SettingsViewModel(
                    preferencesRepository = prefs,
                    authSessionRepository = authRepo,
                    connectivityRepository = connectivityRepo,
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
        val prefs = FakeSettingsPrefsRepo().apply { failWrites = true }
        val viewModel =
            SettingsViewModel(
                preferencesRepository = prefs,
                authSessionRepository = FakeAuthSessionRepo(null),
                connectivityRepository = FakeConnectivityRepo(initialOffline = false),
            )

        assertThrows(IOException::class.java) {
            runTest(testDispatcher) {
                viewModel.onIntent(SettingsIntent.SelectThemePreference(ThemePreference.DARK))
                advanceUntilIdle()
            }
        }

        assertThrows(IOException::class.java) {
            runTest(testDispatcher) {
                viewModel.onIntent(SettingsIntent.SetDynamicColor(true))
                advanceUntilIdle()
            }
        }
    }

    private class FakeSettingsPrefsRepo : JournalPreferencesRepository {
        private val displayFlow = MutableStateFlow(DisplayPreferences())
        var failWrites: Boolean = false

        override fun observeDisplayPreferences(): Flow<DisplayPreferences> = displayFlow

        override suspend fun setThemePreference(preference: ThemePreference) {
            if (failWrites) throw IOException("Simulated preference write error")
            displayFlow.value = displayFlow.value.copy(themePreference = preference)
        }

        override suspend fun setDynamicColor(enabled: Boolean) {
            if (failWrites) throw IOException("Simulated preference write error")
            displayFlow.value = displayFlow.value.copy(dynamicColor = enabled)
        }
    }

    private class FakeAuthSessionRepo(
        initial: UserAccount?,
    ) : AuthSessionRepository {
        private val accountFlow = MutableStateFlow(initial)

        override fun observeSignedInAccount(): Flow<UserAccount?> = accountFlow

        override fun currentAccount(): UserAccount? = accountFlow.value

        fun setAccount(account: UserAccount?) {
            accountFlow.value = account
        }
    }

    private class FakeConnectivityRepo(
        initialOffline: Boolean,
    ) : ConnectivityRepository {
        private val offlineFlow = MutableStateFlow(initialOffline)

        override fun observeIsOffline(): Flow<Boolean> = offlineFlow

        override fun isCurrentlyOffline(): Boolean = offlineFlow.value

        fun setOffline(offline: Boolean) {
            offlineFlow.value = offline
        }
    }
}
