package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DataStorePreferencesRepositoryRobolectricTest {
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
}
