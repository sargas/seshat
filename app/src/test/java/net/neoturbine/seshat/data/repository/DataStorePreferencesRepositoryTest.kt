package net.neoturbine.seshat.data.repository

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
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
import java.io.IOException

class DataStorePreferencesRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `emits default preferences and persists theme and dynamicColor updates independently`() =
        runTest {
            val dataStore = testPreferencesDataStore(tempFolder, "display_prefs")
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
    fun `falls back to SYSTEM theme when stored theme preference string is unrecognized`() =
        runTest {
            val dataStore = testPreferencesDataStore(tempFolder, "unknown_enum")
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
    fun `safeData emits emptyPreferences on IOException and rethrows non-IO errors`() =
        runTest {
            val recovered =
                failingPreferencesDataStore(readError = IOException("disk read error"))
                    .safeData
                    .first()
            assertEquals(emptyPreferences(), recovered)

            assertThrows(IllegalStateException::class.java) {
                runTest {
                    failingPreferencesDataStore(readError = IllegalStateException("unexpected failure"))
                        .safeData
                        .first()
                }
            }
        }

    @Test
    fun `getEnumOrDefault resolves valid enum names and falls back on missing or unknown values`() {
        val key = stringPreferencesKey("theme_preference")
        assertEquals(ThemePreference.SYSTEM, emptyPreferences().getEnumOrDefault(key, ThemePreference.SYSTEM))
        assertEquals(
            ThemePreference.DARK,
            preferencesOf(key to "DARK").getEnumOrDefault(key, ThemePreference.SYSTEM),
        )
        assertEquals(
            ThemePreference.SYSTEM,
            preferencesOf(key to "UNKNOWN_THEME").getEnumOrDefault(key, ThemePreference.SYSTEM),
        )
    }

    @Test
    fun `recovers from IOException on read stream by emitting default preferences`() =
        runTest {
            val repo =
                DataStorePreferencesRepository(failingPreferencesDataStore(readError = IOException("disk error")))
            assertEquals(
                DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false),
                repo.observeDisplayPreferences().first(),
            )
        }
}
