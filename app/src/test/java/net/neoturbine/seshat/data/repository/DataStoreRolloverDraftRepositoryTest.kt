package net.neoturbine.seshat.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.data.local.RolloverDraftStoreDto
import net.neoturbine.seshat.data.local.RolloverDraftStoreSerializer
import net.neoturbine.seshat.data.local.toDtoMap
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.RolloverDraftChoice
import net.neoturbine.seshat.domain.model.RolloverDraftEntry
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

@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreRolloverDraftRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `round-trips all choice types including blank edited title and cleared target date`() =
        runTest {
            val file = File(tempFolder.newFolder(), "rollover_drafts.json")
            val dataStore =
                DataStoreFactory.create(
                    serializer = RolloverDraftStoreSerializer,
                    corruptionHandler = ReplaceFileCorruptionHandler { RolloverDraftStoreDto() },
                    scope = backgroundScope,
                    produceFile = { file },
                )
            val repo = DataStoreRolloverDraftRepository(dataStore = dataStore, userId = "alice_uid_123")

            val draft =
                RolloverDraft(
                    entries =
                        mapOf(
                            "t-carry" to RolloverDraftEntry(choice = RolloverDraftChoice.CARRY_OVER),
                            "t-edit-date" to
                                RolloverDraftEntry(
                                    choice = RolloverDraftChoice.EDIT_AND_CARRY,
                                    editedTitle = "Break into smaller step",
                                    editedTargetDate = LocalDate.of(2026, 12, 20),
                                ),
                            "t-edit-blank-cleared" to
                                RolloverDraftEntry(
                                    choice = RolloverDraftChoice.EDIT_AND_CARRY,
                                    editedTitle = "",
                                    editedTargetDate = null,
                                ),
                            "t-done" to RolloverDraftEntry(choice = RolloverDraftChoice.MARK_DONE),
                            "t-cross" to RolloverDraftEntry(choice = RolloverDraftChoice.CROSS_OUT),
                        ),
                )

            repo.saveDraft(draft)

            val loaded = repo.getDraft()
            assertEquals(draft, loaded)
            assertEquals("", loaded.entries.getValue("t-edit-blank-cleared").editedTitle)
            assertNull(loaded.entries.getValue("t-edit-blank-cleared").editedTargetDate)

            repo.clearDraft()
            assertTrue(repo.getDraft().isEmpty)
        }

    @Test
    fun `isolates drafts strictly per signed-in user id`() =
        runTest {
            val file = File(tempFolder.newFolder(), "rollover_drafts_users.json")
            val dataStore =
                DataStoreFactory.create(
                    serializer = RolloverDraftStoreSerializer,
                    corruptionHandler = ReplaceFileCorruptionHandler { RolloverDraftStoreDto() },
                    scope = backgroundScope,
                    produceFile = { file },
                )
            val aliceRepo = DataStoreRolloverDraftRepository(dataStore = dataStore, userId = "alice_uid_123")
            val bobRepo = DataStoreRolloverDraftRepository(dataStore = dataStore, userId = "bob_uid_456")

            val aliceDraft =
                RolloverDraft(
                    mapOf("a-1" to RolloverDraftEntry(choice = RolloverDraftChoice.CARRY_OVER)),
                )
            val bobDraft =
                RolloverDraft(
                    mapOf("b-1" to RolloverDraftEntry(choice = RolloverDraftChoice.MARK_DONE)),
                )

            aliceRepo.saveDraft(aliceDraft)
            bobRepo.saveDraft(bobDraft)

            assertEquals(aliceDraft, aliceRepo.getDraft())
            assertEquals(bobDraft, bobRepo.getDraft())

            aliceRepo.clearDraft()
            assertTrue(aliceRepo.getDraft().isEmpty)
            assertEquals(bobDraft, bobRepo.getDraft())
        }

    @Test
    fun `recovers cleanly from corrupted json file and unknown enum choices`() =
        runTest {
            val corruptedFile = File(tempFolder.newFolder(), "corrupted.json")
            corruptedFile.writeText("{not-valid-json")

            val corruptedStore =
                DataStoreFactory.create(
                    serializer = RolloverDraftStoreSerializer,
                    corruptionHandler = ReplaceFileCorruptionHandler { RolloverDraftStoreDto() },
                    scope = backgroundScope,
                    produceFile = { corruptedFile },
                )
            val corruptedRepo =
                DataStoreRolloverDraftRepository(
                    dataStore = corruptedStore,
                    userId = "alice_uid_123",
                )
            assertEquals(RolloverDraft.EMPTY, corruptedRepo.getDraft())

            val unknownChoiceFile = File(tempFolder.newFolder(), "unknown_choice.json")
            unknownChoiceFile.writeText(
                """
                {
                  "draftsByUser": {
                    "alice_uid_123": {
                      "t-valid": { "choice": "MARK_DONE" },
                      "t-unknown": { "choice": "FUTURE_CHOICE" }
                    }
                  }
                }
                """.trimIndent(),
            )
            val unknownChoiceStore =
                DataStoreFactory.create(
                    serializer = RolloverDraftStoreSerializer,
                    corruptionHandler = ReplaceFileCorruptionHandler { RolloverDraftStoreDto() },
                    scope = backgroundScope,
                    produceFile = { unknownChoiceFile },
                )
            val unknownChoiceRepo =
                DataStoreRolloverDraftRepository(
                    dataStore = unknownChoiceStore,
                    userId = "alice_uid_123",
                )
            assertEquals(
                RolloverDraft(
                    mapOf("t-valid" to RolloverDraftEntry(choice = RolloverDraftChoice.MARK_DONE)),
                ),
                unknownChoiceRepo.getDraft(),
            )
        }

    @Test
    fun `recovers from IOException on read stream by emitting empty draft`() =
        runTest {
            val failingDataStore =
                object : DataStore<RolloverDraftStoreDto> {
                    override val data: Flow<RolloverDraftStoreDto> =
                        flow {
                            throw IOException("Simulated disk read error")
                        }

                    override suspend fun updateData(
                        transform: suspend (t: RolloverDraftStoreDto) -> RolloverDraftStoreDto,
                    ): RolloverDraftStoreDto = transform(RolloverDraftStoreDto())
                }

            val repo =
                DataStoreRolloverDraftRepository(
                    dataStore = failingDataStore,
                    userId = "alice_uid_123",
                )
            assertEquals(RolloverDraft.EMPTY, repo.observeDraft().first())
        }

    @Test
    fun `transient IOException emits empty draft then retries and continues streaming live updates`() =
        runTest {
            val savedDraft =
                RolloverDraft(
                    mapOf("t-1" to RolloverDraftEntry(choice = RolloverDraftChoice.CARRY_OVER)),
                )
            val backingFlow =
                MutableStateFlow(
                    RolloverDraftStoreDto(
                        draftsByUser = mapOf("alice_uid_123" to savedDraft.toDtoMap()),
                    ),
                )
            var attempts = 0
            val flakyDataStore =
                object : DataStore<RolloverDraftStoreDto> {
                    override val data: Flow<RolloverDraftStoreDto> =
                        flow {
                            if (attempts++ == 0) {
                                throw IOException("Transient rollover draft disk read error")
                            }
                            emitAll(backingFlow)
                        }

                    override suspend fun updateData(
                        transform: suspend (t: RolloverDraftStoreDto) -> RolloverDraftStoreDto,
                    ): RolloverDraftStoreDto = transform(backingFlow.value).also { backingFlow.value = it }
                }

            val repo =
                DataStoreRolloverDraftRepository(
                    dataStore = flakyDataStore,
                    userId = "alice_uid_123",
                )
            val emissions = mutableListOf<RolloverDraft>()
            val job =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    repo.observeDraft().collect { emissions += it }
                }

            assertEquals(listOf(RolloverDraft.EMPTY), emissions)

            advanceTimeBy(300L)
            assertEquals(listOf(RolloverDraft.EMPTY, savedDraft), emissions)

            val updatedDraft =
                RolloverDraft(
                    mapOf("t-1" to RolloverDraftEntry(choice = RolloverDraftChoice.MARK_DONE)),
                )
            repo.saveDraft(updatedDraft)
            assertEquals(listOf(RolloverDraft.EMPTY, savedDraft, updatedDraft), emissions)
            job.cancel()
        }

    @Test
    fun `rethrows non-IOException failures from rollover draft read stream`() {
        val failingDataStore =
            object : DataStore<RolloverDraftStoreDto> {
                override val data: Flow<RolloverDraftStoreDto> =
                    flow {
                        throw IllegalStateException("Unexpected draft serializer error")
                    }

                override suspend fun updateData(
                    transform: suspend (t: RolloverDraftStoreDto) -> RolloverDraftStoreDto,
                ): RolloverDraftStoreDto = transform(RolloverDraftStoreDto())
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
