package net.neoturbine.seshat.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverDraft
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

    private fun TestScope.testDataStore(name: String) =
        PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(tempFolder.newFolder(), "$name.preferences_pb") },
        )

    @Test
    fun `round-trips draft text including trailing spaces and clears cleanly on blank or clearDraft`() =
        runTest {
            val repo =
                DataStoreQuickCaptureDraftRepository(dataStore = testDataStore("drafts"), userId = "alice_uid_123")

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
            val dataStore = testDataStore("clamped")
            val repo = DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "alice_uid_123")

            repo.saveDraft("a".repeat(Task.MAX_TITLE_LENGTH + 40))
            assertEquals(Task.MAX_TITLE_LENGTH, repo.getDraft().length)

            // Also verify direct oversized payload in preferences is clamped on read.
            dataStore.edit { preferences ->
                preferences[stringPreferencesKey("quick_capture_alice_uid_123")] =
                    "b".repeat(Task.MAX_TITLE_LENGTH + 25)
            }
            assertEquals(Task.MAX_TITLE_LENGTH, repo.getDraft().length)
        }

    @Test
    fun `isolates drafts per user and shares store cleanly with rollover drafts`() =
        runTest {
            val dataStore = testDataStore("shared")

            assertThrows(IllegalArgumentException::class.java) {
                DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "   ")
            }

            val aliceCapture = DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "alice_uid_123")
            val bobCapture = DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "bob_uid_456")
            val aliceRollover = DataStoreRolloverDraftRepository(dataStore = dataStore, userId = "alice_uid_123")
            val rolloverDraft = RolloverDraft(mapOf("t-1" to RolloverDecision.CarryOver))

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
    fun `recovers from IOException on read stream by returning empty draft`() =
        runTest {
            val repo =
                DataStoreQuickCaptureDraftRepository(
                    dataStore = failingPreferencesDataStore(IOException("Simulated disk read error")),
                    userId = "alice_uid_123",
                )
            assertEquals("", repo.getDraft())
        }
}
