package net.neoturbine.seshat.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.RolloverDraftChoice
import net.neoturbine.seshat.domain.model.RolloverDraftEntry
import net.neoturbine.seshat.domain.model.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class DataStoreQuickCaptureDraftRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `round-trips draft text including trailing spaces and clears cleanly on blank or clearDraft`() =
        runTest {
            val file = File(tempFolder.newFolder(), "seshat_drafts.preferences_pb")
            val dataStore =
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    scope = backgroundScope,
                    produceFile = { file },
                )
            val repo = DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "alice_uid_123")

            assertEquals("", repo.getDraft())

            repo.saveDraft("Buy groceries ")
            assertEquals("Buy groceries ", repo.getDraft())

            // Saving whitespace-only text removes the stored draft entry.
            repo.saveDraft("   ")
            assertEquals("", repo.getDraft())

            repo.saveDraft("Call electrician")
            assertEquals("Call electrician", repo.getDraft())

            repo.clearDraft()
            assertEquals("", repo.getDraft())
        }

    @Test
    fun `clamps oversized draft text to Task MAX_TITLE_LENGTH on write and read`() =
        runTest {
            val file = File(tempFolder.newFolder(), "quick_capture_clamped.preferences_pb")
            val dataStore =
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    scope = backgroundScope,
                    produceFile = { file },
                )
            val repo = DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "alice_uid_123")

            val oversized = "a".repeat(Task.MAX_TITLE_LENGTH + 40)
            repo.saveDraft(oversized)
            assertEquals(Task.MAX_TITLE_LENGTH, repo.getDraft().length)

            // Also verify direct oversized payload in preferences is clamped on read.
            val bOversized = "b".repeat(Task.MAX_TITLE_LENGTH + 25)
            dataStore.edit { preferences ->
                preferences[stringPreferencesKey("quick_capture_alice_uid_123")] = bOversized
            }
            assertEquals(Task.MAX_TITLE_LENGTH, repo.getDraft().length)
        }

    @Test
    fun `isolates drafts per user and shares store cleanly with rollover drafts`() =
        runTest {
            val file = File(tempFolder.newFolder(), "shared_drafts.preferences_pb")
            val dataStore =
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    scope = backgroundScope,
                    produceFile = { file },
                )

            assertThrows(IllegalArgumentException::class.java) {
                DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "   ")
            }

            val aliceCapture = DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "alice_uid_123")
            val bobCapture = DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "bob_uid_456")
            val aliceRollover = DataStoreRolloverDraftRepository(dataStore = dataStore, userId = "alice_uid_123")

            val rolloverDraft =
                RolloverDraft(
                    mapOf("t-1" to RolloverDraftEntry(choice = RolloverDraftChoice.CARRY_OVER)),
                )

            aliceCapture.saveDraft("Alice unfinished note")
            bobCapture.saveDraft("Bob unfinished note")
            aliceRollover.saveDraft(rolloverDraft)

            assertEquals("Alice unfinished note", aliceCapture.getDraft())
            assertEquals("Bob unfinished note", bobCapture.getDraft())
            assertEquals(rolloverDraft, aliceRollover.getDraft())

            aliceCapture.clearDraft()
            assertEquals("", aliceCapture.getDraft())
            assertEquals("Bob unfinished note", bobCapture.getDraft())
            assertEquals(rolloverDraft, aliceRollover.getDraft())
        }

    @Test
    fun `recovers cleanly from corrupted preferences file`() =
        runTest {
            val corruptedFile = File(tempFolder.newFolder(), "corrupted.preferences_pb")
            corruptedFile.writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x7F, -0x01, 0x55))

            val corruptedStore =
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    scope = backgroundScope,
                    produceFile = { corruptedFile },
                )
            val corruptedRepo =
                DataStoreQuickCaptureDraftRepository(
                    dataStore = corruptedStore,
                    userId = "alice_uid_123",
                )
            assertEquals("", corruptedRepo.getDraft())
        }

    @Test
    fun `recovers from IOException on read stream by returning empty draft`() =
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

            val repo =
                DataStoreQuickCaptureDraftRepository(
                    dataStore = failingDataStore,
                    userId = "alice_uid_123",
                )
            assertEquals("", repo.getDraft())
        }

    @Test
    fun `rethrows non-IOException failures from quick capture draft read stream`() {
        val failingDataStore =
            object : DataStore<Preferences> {
                override val data: Flow<Preferences> =
                    flow {
                        throw IllegalStateException("Unexpected read failure")
                    }

                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                    transform(emptyPreferences())
            }

        val repo =
            DataStoreQuickCaptureDraftRepository(
                dataStore = failingDataStore,
                userId = "alice_uid_123",
            )
        assertThrows(IllegalStateException::class.java) {
            runTest {
                repo.getDraft()
            }
        }
    }
}
