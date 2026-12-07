package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import net.neoturbine.seshat.data.local.QuickCaptureDraftStoreDto
import net.neoturbine.seshat.data.local.QuickCaptureDraftStoreSerializer
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.QuickCaptureDraftRepository
import java.io.IOException

private const val QUICK_CAPTURE_DRAFT_STORE_FILE = "seshat_quick_capture_drafts.json"

private val Context.quickCaptureDraftDataStore: DataStore<QuickCaptureDraftStoreDto> by dataStore(
    fileName = QUICK_CAPTURE_DRAFT_STORE_FILE,
    serializer = QuickCaptureDraftStoreSerializer,
    // Unfinished capture drafts are ephemeral local scratchpad state; recover cleanly if corrupted.
    corruptionHandler = ReplaceFileCorruptionHandler { QuickCaptureDraftStoreDto() },
)

/**
 * Local per-user [QuickCaptureDraftRepository] backed by a typed Jetpack [DataStore].
 *
 * Stored in a dedicated file excluded from Android Auto Backup and device-to-device transfers,
 * keeping unfinished Quick Capture text isolated by signed-in user ID and separate from
 * cold-start appearance preferences.
 */
class DataStoreQuickCaptureDraftRepository(
    private val dataStore: DataStore<QuickCaptureDraftStoreDto>,
    private val userId: String,
) : QuickCaptureDraftRepository {
    init {
        require(userId.isNotBlank()) { "User ID must not be blank for quick capture drafts." }
    }

    constructor(
        context: Context,
        userId: String,
    ) : this(
        dataStore = context.applicationContext.quickCaptureDraftDataStore,
        userId = userId,
    )

    override suspend fun getDraft(): String =
        dataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(QuickCaptureDraftStoreDto())
                } else {
                    throw exception
                }
            }.map { store ->
                store.draftsByUser[userId]
                    ?.take(Task.MAX_TITLE_LENGTH)
                    ?.takeUnless { it.isBlank() }
                    .orEmpty()
            }.first()

    override suspend fun saveDraft(text: String) {
        val sanitized = text.take(Task.MAX_TITLE_LENGTH)
        dataStore.updateData { current ->
            if (sanitized.isBlank()) {
                if (userId !in current.draftsByUser) {
                    current
                } else {
                    current.copy(draftsByUser = current.draftsByUser - userId)
                }
            } else if (current.draftsByUser[userId] == sanitized) {
                current
            } else {
                current.copy(draftsByUser = current.draftsByUser + (userId to sanitized))
            }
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
