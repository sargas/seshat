package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import net.neoturbine.seshat.data.local.RolloverDraftStoreDto
import net.neoturbine.seshat.data.local.RolloverDraftStoreSerializer
import net.neoturbine.seshat.data.local.toDomainDraft
import net.neoturbine.seshat.data.local.toDtoMap
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.port.RolloverDraftRepository
import java.io.IOException

private const val ROLLOVER_DRAFT_STORE_FILE = "seshat_rollover_drafts.json"

private val Context.rolloverDraftDataStore: DataStore<RolloverDraftStoreDto> by dataStore(
    fileName = ROLLOVER_DRAFT_STORE_FILE,
    serializer = RolloverDraftStoreSerializer,
    // Uncommitted drafts are ephemeral local scratchpad state; recover cleanly if corrupted.
    corruptionHandler = ReplaceFileCorruptionHandler { RolloverDraftStoreDto() },
)

/**
 * Local per-user [RolloverDraftRepository] backed by a typed Jetpack [DataStore].
 *
 * Stored in a dedicated file excluded from Android Auto Backup and device-to-device transfers,
 * keeping uncommitted triage choices isolated by signed-in user ID and separate from
 * cold-start appearance preferences.
 */
class DataStoreRolloverDraftRepository(
    private val dataStore: DataStore<RolloverDraftStoreDto>,
    private val userId: String,
) : RolloverDraftRepository {
    init {
        require(userId.isNotBlank()) { "User ID must not be blank for rollover drafts." }
    }

    constructor(
        context: Context,
        userId: String,
    ) : this(
        dataStore = context.applicationContext.rolloverDraftDataStore,
        userId = userId,
    )

    private val safeStoreFlow: Flow<RolloverDraftStoreDto> =
        dataStore.data.catch { exception ->
            if (exception is IOException) {
                emit(RolloverDraftStoreDto())
            } else {
                throw exception
            }
        }

    override fun observeDraft(): Flow<RolloverDraft> =
        safeStoreFlow
            .map { store ->
                store.draftsByUser[userId]?.toDomainDraft() ?: RolloverDraft.EMPTY
            }.distinctUntilChanged()

    override suspend fun getDraft(): RolloverDraft = observeDraft().first()

    override suspend fun saveDraft(draft: RolloverDraft) {
        val dtoEntries = draft.toDtoMap()
        dataStore.updateData { current ->
            val updatedByUser =
                if (dtoEntries.isEmpty()) {
                    current.draftsByUser - userId
                } else {
                    current.draftsByUser + (userId to dtoEntries)
                }
            current.copy(draftsByUser = updatedByUser)
        }
    }

    override suspend fun clearDraft() {
        dataStore.updateData { current ->
            if (userId !in current.draftsByUser) {
                current
            } else {
                current.copy(draftsByUser = current.draftsByUser - userId)
            }
        }
    }
}
