package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.RolloverDraft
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
            corruptFile.writeBytes(CORRUPT_PROTO_BYTES)

            val prefsRepo = DataStorePreferencesRepository(context)
            assertEquals(
                DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false),
                prefsRepo.observeDisplayPreferences().first(),
            )
        }

    @Test
    fun `draft repositories recover cleanly from corrupted seshat_drafts file`() =
        runTest {
            val context: Context = ApplicationProvider.getApplicationContext()
            val corruptFile = File(context.filesDir, "datastore/seshat_drafts.preferences_pb")
            corruptFile.parentFile?.mkdirs()
            corruptFile.writeBytes(CORRUPT_PROTO_BYTES)

            val captureRepo = DataStoreQuickCaptureDraftRepository(context = context, userId = "alice_uid_123")
            val rolloverRepo = DataStoreRolloverDraftRepository(context = context, userId = "alice_uid_123")
            assertEquals("", captureRepo.getDraft())
            assertEquals(RolloverDraft.EMPTY, rolloverRepo.getDraft())
        }

    private companion object {
        val CORRUPT_PROTO_BYTES = byteArrayOf(0x01, 0x02, 0x03, 0x7F, -0x01, 0x55)
    }
}
