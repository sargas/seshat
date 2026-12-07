package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DataStorePreferencesRepositoryRobolectricTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `DataStorePreferencesRepository recovers cleanly from corrupted preferences file`() =
        runTest {
            val context: Context = ApplicationProvider.getApplicationContext()
            val corruptFile = File(context.filesDir, "datastore/seshat_preferences.preferences_pb")
            corruptFile.parentFile?.mkdirs()
            corruptFile.writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x7F, -0x01, 0x55))

            val prefsRepo = DataStorePreferencesRepository(context)
            val prefs = prefsRepo.observeDisplayPreferences().first()
            assertEquals(DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false), prefs)
        }

    @Test
    fun `emits default preferences and persists theme and dynamicColor updates independently`() =
        runTest {
            val dataStore =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(tempFolder.newFolder(), "display_prefs.preferences_pb") },
                )
            val repo = DataStorePreferencesRepository(dataStore)

            assertEquals(
                DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false),
                repo.observeDisplayPreferences().first(),
            )

            repo.setThemePreference(ThemePreference.DARK)
            assertEquals(
                DisplayPreferences(ThemePreference.DARK, dynamicColor = false),
                repo.observeDisplayPreferences().first(),
            )

            repo.setDynamicColor(true)
            assertEquals(
                DisplayPreferences(ThemePreference.DARK, dynamicColor = true),
                repo.observeDisplayPreferences().first(),
            )

            repo.setThemePreference(ThemePreference.LIGHT)
            assertEquals(
                DisplayPreferences(ThemePreference.LIGHT, dynamicColor = true),
                repo.observeDisplayPreferences().first(),
            )

            repo.setDynamicColor(false)
            repo.setThemePreference(ThemePreference.SYSTEM)
            assertEquals(
                DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false),
                repo.observeDisplayPreferences().first(),
            )
        }

    @Test
    fun `silent sign in suppression persists across DataStore recreation and can be cleared`() =
        runTest {
            val file = File(tempFolder.newFolder(), "auth_prefs.preferences_pb")
            val firstScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val firstDataStore =
                PreferenceDataStoreFactory.create(
                    scope = firstScope,
                    produceFile = { file },
                )
            val firstRepository = DataStorePreferencesRepository(firstDataStore)

            assertEquals(false, firstRepository.isSilentSignInSuppressed())
            firstRepository.setSilentSignInSuppressed(true)
            assertEquals(true, firstRepository.isSilentSignInSuppressed())
            firstScope.cancel()

            val restartedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val restartedDataStore =
                    PreferenceDataStoreFactory.create(
                        scope = restartedScope,
                        produceFile = { file },
                    )
                val restartedRepository = DataStorePreferencesRepository(restartedDataStore)

                assertEquals(true, restartedRepository.isSilentSignInSuppressed())
                restartedRepository.setSilentSignInSuppressed(false)
                assertEquals(false, restartedRepository.isSilentSignInSuppressed())
            } finally {
                restartedScope.cancel()
            }
        }

    @Test
    fun `falls back to SYSTEM theme when stored theme preference string is unrecognized`() =
        runTest {
            val dataStore =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(tempFolder.newFolder(), "unknown_enum.preferences_pb") },
                )
            dataStore.edit { preferences ->
                preferences[stringPreferencesKey("theme_preference")] = "LEGACY_SEPIA_THEME"
                preferences[booleanPreferencesKey("dynamic_color")] = true
            }

            val repo = DataStorePreferencesRepository(dataStore)
            assertEquals(
                DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = true),
                repo.observeDisplayPreferences().first(),
            )
        }

    @Test
    fun `recovers from IOException on read stream by emitting default preferences`() =
        runTest {
            val failingDataStore =
                object : DataStore<Preferences> {
                    override val data: Flow<Preferences> =
                        flow {
                            throw IOException("Simulated disk read error")
                        }

                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                        transform(emptyPreferences())
                }

            val repo = DataStorePreferencesRepository(failingDataStore)
            assertEquals(
                DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false),
                repo.observeDisplayPreferences().first(),
            )
        }

    @Test
    fun `transient IOException emits defaults then retries and continues streaming live updates`() =
        runTest {
            val backingFlow =
                MutableStateFlow(
                    androidx.datastore.preferences.core.preferencesOf(
                        stringPreferencesKey("theme_preference") to ThemePreference.DARK.name,
                        booleanPreferencesKey("dynamic_color") to true,
                    ),
                )
            var attempts = 0
            val flakyDataStore =
                object : DataStore<Preferences> {
                    override val data: Flow<Preferences> =
                        flow {
                            if (attempts++ == 0) {
                                throw IOException("Transient disk read error")
                            }
                            emitAll(backingFlow)
                        }

                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                        transform(backingFlow.value).also { backingFlow.value = it }
                }

            val repo = DataStorePreferencesRepository(dataStore = flakyDataStore)
            val emissions = mutableListOf<DisplayPreferences>()
            val job =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    repo.observeDisplayPreferences().collect { emissions += it }
                }

            // Immediate fallback emission on first IOException
            assertEquals(listOf(DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false)), emissions)

            // After backoff delay, retries and emits persisted preferences
            advanceTimeBy(300L)
            assertEquals(
                listOf(
                    DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false),
                    DisplayPreferences(ThemePreference.DARK, dynamicColor = true),
                ),
                emissions,
            )

            // Stream remains alive for subsequent preference updates
            repo.setThemePreference(ThemePreference.LIGHT)
            assertEquals(
                listOf(
                    DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false),
                    DisplayPreferences(ThemePreference.DARK, dynamicColor = true),
                    DisplayPreferences(ThemePreference.LIGHT, dynamicColor = true),
                ),
                emissions,
            )
            job.cancel()
        }

    @Test
    fun `rethrows non-IOException failures from read stream`() {
        val failingDataStore =
            object : DataStore<Preferences> {
                override val data: Flow<Preferences> =
                    flow {
                        throw IllegalStateException("Unexpected serialization failure")
                    }

                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                    transform(emptyPreferences())
            }

        val repo = DataStorePreferencesRepository(failingDataStore)
        assertThrows(IllegalStateException::class.java) {
            runTest {
                repo.observeDisplayPreferences().first()
            }
        }
    }
}
