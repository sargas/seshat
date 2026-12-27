package net.neoturbine.seshat.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

internal fun failingPreferencesDataStore(error: Throwable): DataStore<Preferences> =
    object : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { throw error }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(emptyPreferences())
    }

class DataStorePreferencesRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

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
            val firstJob = SupervisorJob()
            val firstScope = CoroutineScope(firstJob + Dispatchers.IO)
            val firstDataStore =
                PreferenceDataStoreFactory.create(
                    scope = firstScope,
                    produceFile = { file },
                )
            val firstRepository = DataStorePreferencesRepository(firstDataStore)

            assertEquals(false, firstRepository.isSilentSignInSuppressed())
            firstRepository.setSilentSignInSuppressed(true)
            assertEquals(true, firstRepository.isSilentSignInSuppressed())
            firstJob.cancelAndJoin()

            val restartedJob = SupervisorJob()
            val restartedScope = CoroutineScope(restartedJob + Dispatchers.IO)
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
                restartedJob.cancelAndJoin()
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
    fun `catchIoAsEmpty emits emptyPreferences on IOException and rethrows other exceptions`() =
        runTest {
            val recovered =
                flow<Preferences> { throw IOException("Simulated disk read error") }
                    .catchIoAsEmpty()
                    .first()
            assertEquals(emptyPreferences(), recovered)

            assertThrows(IllegalStateException::class.java) {
                runTest {
                    flow<Preferences> { throw IllegalStateException("Unexpected serialization failure") }
                        .catchIoAsEmpty()
                        .first()
                }
            }
        }

    @Test
    fun `recovers from IOException on read stream by emitting default preferences and unsuppressed sign-in`() =
        runTest {
            val repo = DataStorePreferencesRepository(failingPreferencesDataStore(IOException("disk error")))
            assertEquals(
                DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false),
                repo.observeDisplayPreferences().first(),
            )
            assertEquals(false, repo.isSilentSignInSuppressed())
        }
}
