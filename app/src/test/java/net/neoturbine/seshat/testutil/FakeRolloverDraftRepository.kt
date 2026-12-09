package net.neoturbine.seshat.testutil

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.port.RolloverDraftRepository
import java.io.IOException

/**
 * Shared in-memory [RolloverDraftRepository] fake for unit, ViewModel, Robolectric UI, and screenshot tests.
 */
class FakeRolloverDraftRepository(
    initialDraft: RolloverDraft = RolloverDraft.EMPTY,
) : RolloverDraftRepository {
    val draftFlow = MutableStateFlow(initialDraft)

    var saveCalls: Int = 0
        private set
    var clearCalls: Int = 0
        private set
    var failNextRead: Boolean = false
    var failNextWrite: Boolean = false

    val currentDraft: RolloverDraft
        get() = draftFlow.value

    override fun observeDraft(): Flow<RolloverDraft> = draftFlow

    override suspend fun getDraft(): RolloverDraft {
        if (failNextRead) {
            failNextRead = false
            throw IOException("Simulated draft read failure")
        }
        return draftFlow.value
    }

    override suspend fun saveDraft(draft: RolloverDraft) {
        if (failNextWrite) {
            failNextWrite = false
            throw IOException("Simulated draft write failure")
        }
        saveCalls++
        draftFlow.value = draft
    }

    override suspend fun clearDraft() {
        if (failNextWrite) {
            failNextWrite = false
            throw IOException("Simulated draft clear failure")
        }
        clearCalls++
        draftFlow.value = RolloverDraft.EMPTY
    }
}
