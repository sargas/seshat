package net.neoturbine.seshat.domain.port

import kotlinx.coroutines.flow.Flow
import net.neoturbine.seshat.domain.model.RolloverDraft

/**
 * Outbound port for persisting uncommitted local Quick Capture and Monthly Reflection drafts
 * per signed-in user.
 */
interface UserDraftsRepository {
    suspend fun getQuickCaptureDraft(): String

    suspend fun saveQuickCaptureDraft(text: String)

    suspend fun clearQuickCaptureDraft()

    fun observeRolloverDraft(): Flow<RolloverDraft>

    suspend fun getRolloverDraft(): RolloverDraft

    suspend fun saveRolloverDraft(draft: RolloverDraft)

    suspend fun clearRolloverDraft()

    suspend fun clearAllDrafts()
}
