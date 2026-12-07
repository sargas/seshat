package net.neoturbine.seshat.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.data.local.QuickCaptureDraftStoreDto
import net.neoturbine.seshat.data.local.QuickCaptureDraftStoreSerializer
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
            val file = File(tempFolder.newFolder(), "quick_capture_drafts.json")
            val dataStore =
                DataStoreFactory.create(
                    serializer = QuickCaptureDraftStoreSerializer,
                    corruptionHandler = ReplaceFileCorruptionHandler { QuickCaptureDraftStoreDto() },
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
            val file = File(tempFolder.newFolder(), "quick_capture_clamped.json")
            val dataStore =
                DataStoreFactory.create(
                    serializer = QuickCaptureDraftStoreSerializer,
                    corruptionHandler = ReplaceFileCorruptionHandler { QuickCaptureDraftStoreDto() },
                    scope = backgroundScope,
                    produceFile = { file },
                )
            val repo = DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "alice_uid_123")

            val oversized = "a".repeat(Task.MAX_TITLE_LENGTH + 40)
            repo.saveDraft(oversized)
            assertEquals(Task.MAX_TITLE_LENGTH, repo.getDraft().length)

            // Also verify direct oversized payload on disk is clamped on read.
            val rawOversizedFile = File(tempFolder.newFolder(), "quick_capture_raw_oversized.json")
            val bOversized = "b".repeat(Task.MAX_TITLE_LENGTH + 25)
            rawOversizedFile.writeText("""{"draftsByUser":{"alice_uid_123":"$bOversized"}}""")
            val rawStore =
                DataStoreFactory.create(
                    serializer = QuickCaptureDraftStoreSerializer,
                    corruptionHandler = ReplaceFileCorruptionHandler { QuickCaptureDraftStoreDto() },
                    scope = backgroundScope,
                    produceFile = { rawOversizedFile },
                )
            val rawRepo = DataStoreQuickCaptureDraftRepository(dataStore = rawStore, userId = "alice_uid_123")
            assertEquals(Task.MAX_TITLE_LENGTH, rawRepo.getDraft().length)
        }

    @Test
    fun `isolates drafts strictly per signed-in user id and rejects blank user id`() =
        runTest {
            val file = File(tempFolder.newFolder(), "quick_capture_users.json")
            val dataStore =
                DataStoreFactory.create(
                    serializer = QuickCaptureDraftStoreSerializer,
                    corruptionHandler = ReplaceFileCorruptionHandler { QuickCaptureDraftStoreDto() },
                    scope = backgroundScope,
                    produceFile = { file },
                )

            assertThrows(IllegalArgumentException::class.java) {
                DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "   ")
            }

            val aliceRepo = DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "alice_uid_123")
            val bobRepo = DataStoreQuickCaptureDraftRepository(dataStore = dataStore, userId = "bob_uid_456")

            aliceRepo.saveDraft("Alice unfinished note")
            bobRepo.saveDraft("Bob unfinished note")

            assertEquals("Alice unfinished note", aliceRepo.getDraft())
            assertEquals("Bob unfinished note", bobRepo.getDraft())

            aliceRepo.clearDraft()
            assertEquals("", aliceRepo.getDraft())
            assertEquals("Bob unfinished note", bobRepo.getDraft())
        }

    @Test
    fun `recovers cleanly from corrupted json and blank files`() =
        runTest {
            val corruptedFile = File(tempFolder.newFolder(), "corrupted.json")
            corruptedFile.writeText("{not-valid-json")

            val corruptedStore =
                DataStoreFactory.create(
                    serializer = QuickCaptureDraftStoreSerializer,
                    corruptionHandler = ReplaceFileCorruptionHandler { QuickCaptureDraftStoreDto() },
                    scope = backgroundScope,
                    produceFile = { corruptedFile },
                )
            val corruptedRepo =
                DataStoreQuickCaptureDraftRepository(
                    dataStore = corruptedStore,
                    userId = "alice_uid_123",
                )
            assertEquals("", corruptedRepo.getDraft())

            val blankFile = File(tempFolder.newFolder(), "blank.json")
            blankFile.writeText("   ")
            val blankStore =
                DataStoreFactory.create(
                    serializer = QuickCaptureDraftStoreSerializer,
                    corruptionHandler = ReplaceFileCorruptionHandler { QuickCaptureDraftStoreDto() },
                    scope = backgroundScope,
                    produceFile = { blankFile },
                )
            val blankRepo =
                DataStoreQuickCaptureDraftRepository(
                    dataStore = blankStore,
                    userId = "alice_uid_123",
                )
            assertEquals("", blankRepo.getDraft())
        }

    @Test
    fun `recovers from IOException on read stream by returning empty draft`() =
        runTest {
            val failingDataStore =
                object : DataStore<QuickCaptureDraftStoreDto> {
                    override val data: Flow<QuickCaptureDraftStoreDto> =
                        flow {
                            throw IOException("Simulated disk read error")
                        }

                    override suspend fun updateData(
                        transform: suspend (t: QuickCaptureDraftStoreDto) -> QuickCaptureDraftStoreDto,
                    ): QuickCaptureDraftStoreDto = transform(QuickCaptureDraftStoreDto())
                }

            val repo =
                DataStoreQuickCaptureDraftRepository(
                    dataStore = failingDataStore,
                    userId = "alice_uid_123",
                )
            assertEquals("", repo.getDraft())
        }
}
