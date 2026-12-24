package net.neoturbine.seshat.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate

class DataStoreRolloverDraftRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `round-trips all choice types including blank edited title and cleared target date`() =
        runTest {
            val file = File(tempFolder.newFolder(), "rollover_drafts.preferences_pb")
            val dataStore =
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    scope = backgroundScope,
                    produceFile = { file },
                )
            val repo = DataStoreRolloverDraftRepository(dataStore = dataStore, userId = "alice_uid_123")

            val draft =
                RolloverDraft(
                    entries =
                        mapOf(
                            "t-carry" to RolloverDecision.CarryOver,
                            "t-edit-date" to
                                RolloverDecision.EditAndCarryOver(
                                    newTitle = "Break into smaller step",
                                    targetDate = LocalDate.of(2026, 12, 20),
                                ),
                            "t-edit-blank-cleared" to
                                RolloverDecision.EditAndCarryOver(
                                    newTitle = "",
                                    targetDate = null,
                                ),
                            "t-done" to RolloverDecision.MarkDone,
                            "t-cross" to RolloverDecision.CrossOut,
                        ),
                )

            repo.saveDraft(draft)

            val loaded = repo.getDraft()
            assertEquals(draft, loaded)
            val blankCleared =
                loaded.entries.getValue("t-edit-blank-cleared") as RolloverDecision.EditAndCarryOver
            assertEquals("", blankCleared.newTitle)
            assertNull(blankCleared.targetDate)

            repo.clearDraft()
            assertTrue(repo.getDraft().isEmpty)
        }

    @Test
    fun `isolates drafts strictly per signed-in user id and rejects blank user id`() =
        runTest {
            val file = File(tempFolder.newFolder(), "rollover_drafts_users.preferences_pb")
            val dataStore =
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    scope = backgroundScope,
                    produceFile = { file },
                )

            assertThrows(IllegalArgumentException::class.java) {
                DataStoreRolloverDraftRepository(dataStore = dataStore, userId = "   ")
            }

            val aliceRepo = DataStoreRolloverDraftRepository(dataStore = dataStore, userId = "alice_uid_123")
            val bobRepo = DataStoreRolloverDraftRepository(dataStore = dataStore, userId = "bob_uid_456")

            val aliceDraft = RolloverDraft(mapOf("a-1" to RolloverDecision.CarryOver))
            val bobDraft = RolloverDraft(mapOf("b-1" to RolloverDecision.MarkDone))

            aliceRepo.saveDraft(aliceDraft)
            bobRepo.saveDraft(bobDraft)

            assertEquals(aliceDraft, aliceRepo.getDraft())
            assertEquals(bobDraft, bobRepo.getDraft())

            aliceRepo.clearDraft()
            assertTrue(aliceRepo.getDraft().isEmpty)
            assertEquals(bobDraft, bobRepo.getDraft())
        }

    @Test
    fun `recovers cleanly from malformed json and unknown enum choices`() =
        runTest {
            val file = File(tempFolder.newFolder(), "rollover_malformed.preferences_pb")
            val dataStore =
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    scope = backgroundScope,
                    produceFile = { file },
                )
            val repo = DataStoreRolloverDraftRepository(dataStore = dataStore, userId = "alice_uid_123")

            dataStore.edit { preferences ->
                preferences[stringPreferencesKey("rollover_alice_uid_123")] = "{not-valid-json"
            }
            assertEquals(RolloverDraft.EMPTY, repo.getDraft())

            dataStore.edit { preferences ->
                preferences[stringPreferencesKey("rollover_alice_uid_123")] =
                    """
                    {
                      "t-valid": { "choice": "MARK_DONE" },
                      "t-unknown": { "choice": "FUTURE_CHOICE" },
                      "t-edit-missing-title": { "choice": "EDIT_AND_CARRY" }
                    }
                    """.trimIndent()
            }
            assertEquals(
                RolloverDraft(mapOf("t-valid" to RolloverDecision.MarkDone)),
                repo.getDraft(),
            )
        }

    @Test
    fun `recovers from IOException on read stream by emitting empty draft`() =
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
                DataStoreRolloverDraftRepository(
                    dataStore = failingDataStore,
                    userId = "alice_uid_123",
                )
            assertEquals(RolloverDraft.EMPTY, repo.observeDraft().first())
        }

    @Test
    fun `rethrows non-IOException failures from rollover draft read stream`() {
        val failingDataStore =
            object : DataStore<Preferences> {
                override val data: Flow<Preferences> =
                    flow {
                        throw IllegalStateException("Unexpected draft serializer error")
                    }

                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                    transform(emptyPreferences())
            }

        val repo =
            DataStoreRolloverDraftRepository(
                dataStore = failingDataStore,
                userId = "alice_uid_123",
            )
        assertThrows(IllegalStateException::class.java) {
            runTest {
                repo.observeDraft().first()
            }
        }
    }
}
