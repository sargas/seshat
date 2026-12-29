package net.neoturbine.seshat.data.repository

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.LocalDate

class DataStoreUserDraftsRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `round-trips quick capture draft including trailing spaces and clears on blank or clearQuickCaptureDraft`() =
        runTest {
            val repo =
                DataStoreUserDraftsRepository(
                    dataStore = testPreferencesDataStore(tempFolder, "drafts"),
                    userId = "alice_uid_123",
                )

            assertEquals("", repo.getQuickCaptureDraft())

            repo.saveQuickCaptureDraft("Buy groceries ")
            assertEquals("Buy groceries ", repo.getQuickCaptureDraft())

            // Saving whitespace-only text removes the stored draft entry.
            repo.saveQuickCaptureDraft("   ")
            assertEquals("", repo.getQuickCaptureDraft())

            repo.saveQuickCaptureDraft("Call electrician")
            assertEquals("Call electrician", repo.getQuickCaptureDraft())

            repo.clearQuickCaptureDraft()
            assertEquals("", repo.getQuickCaptureDraft())
        }

    @Test
    fun `clamps oversized quick capture draft to Task MAX_TITLE_LENGTH on write and read using legacy key`() =
        runTest {
            val dataStore = testPreferencesDataStore(tempFolder, "clamped")
            val repo = DataStoreUserDraftsRepository(dataStore = dataStore, userId = "alice_uid_123")

            repo.saveQuickCaptureDraft("a".repeat(Task.MAX_TITLE_LENGTH + 40))
            assertEquals(Task.MAX_TITLE_LENGTH, repo.getQuickCaptureDraft().length)

            // Verify legacy key payload is clamped on read.
            dataStore.edit { preferences ->
                preferences[stringPreferencesKey("quick_capture_alice_uid_123")] =
                    "b".repeat(Task.MAX_TITLE_LENGTH + 25)
            }
            assertEquals(Task.MAX_TITLE_LENGTH, repo.getQuickCaptureDraft().length)
        }

    @Test
    fun `round-trips all rollover choice types including blank edited title and cleared target date`() =
        runTest {
            val repo =
                DataStoreUserDraftsRepository(
                    dataStore = testPreferencesDataStore(tempFolder, "rollover"),
                    userId = "alice_uid_123",
                )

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

            repo.saveRolloverDraft(draft)

            val loaded = repo.getRolloverDraft()
            assertEquals(draft, loaded)
            val blankCleared =
                loaded.entries.getValue("t-edit-blank-cleared") as RolloverDecision.EditAndCarryOver
            assertEquals("", blankCleared.newTitle)
            assertNull(blankCleared.targetDate)

            repo.clearRolloverDraft()
            assertTrue(repo.getRolloverDraft().isEmpty)
        }

    @Test
    fun `recovers cleanly from malformed rollover json and unknown enum choices using legacy key`() =
        runTest {
            val dataStore = testPreferencesDataStore(tempFolder, "rollover_malformed")
            val repo = DataStoreUserDraftsRepository(dataStore = dataStore, userId = "alice_uid_123")

            dataStore.edit { preferences ->
                preferences[stringPreferencesKey("rollover_alice_uid_123")] = "{not-valid-json"
            }
            assertEquals(RolloverDraft.EMPTY, repo.getRolloverDraft())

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
                repo.getRolloverDraft(),
            )
        }

    @Test
    fun `isolates drafts per user, rejects blank userId, and clearAllDrafts atomically clears only target user`() =
        runTest {
            val dataStore = testPreferencesDataStore(tempFolder, "shared_drafts")
            assertThrows(IllegalArgumentException::class.java) {
                DataStoreUserDraftsRepository(dataStore = dataStore, userId = "   ")
            }

            val alice = DataStoreUserDraftsRepository(dataStore = dataStore, userId = "alice_uid_123")
            val bob = DataStoreUserDraftsRepository(dataStore = dataStore, userId = "bob_uid_456")
            val aliceRollover = RolloverDraft(mapOf("a-1" to RolloverDecision.CarryOver))
            val bobRollover = RolloverDraft(mapOf("b-1" to RolloverDecision.MarkDone))

            alice.saveQuickCaptureDraft("Alice note")
            alice.saveRolloverDraft(aliceRollover)
            bob.saveQuickCaptureDraft("Bob note")
            bob.saveRolloverDraft(bobRollover)

            alice.clearAllDrafts()

            assertEquals("", alice.getQuickCaptureDraft())
            assertTrue(alice.getRolloverDraft().isEmpty)
            assertEquals("Bob note", bob.getQuickCaptureDraft())
            assertEquals(bobRollover, bob.getRolloverDraft())
        }

    @Test
    fun `recovers from IOException on read stream by returning empty drafts`() =
        runTest {
            val repo =
                DataStoreUserDraftsRepository(
                    dataStore = failingPreferencesDataStore(IOException("Simulated disk read error")),
                    userId = "alice_uid_123",
                )
            assertEquals("", repo.getQuickCaptureDraft())
            assertEquals(RolloverDraft.EMPTY, repo.observeRolloverDraft().first())
            assertEquals(RolloverDraft.EMPTY, repo.getRolloverDraft())
        }
}
