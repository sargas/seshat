package net.neoturbine.seshat.domain.port

import kotlinx.coroutines.flow.Flow
import net.neoturbine.seshat.domain.model.RolloverDraft

/**
 * Outbound port for persisting uncommitted Monthly Reflection triage drafts locally per signed-in user.
 */
interface RolloverDraftRepository {
    fun observeDraft(): Flow<RolloverDraft>

    suspend fun getDraft(): RolloverDraft

    suspend fun saveDraft(draft: RolloverDraft)

    suspend fun clearDraft()
}
