package net.neoturbine.seshat.testutil

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.port.UserDraftsRepository
import java.io.IOException

/**
 * Shared in-memory [UserDraftsRepository] fake for unit, ViewModel, Robolectric UI, and screenshot tests.
 */
class FakeUserDraftsRepository(
    initialQuickCaptureDraft: String = "",
    initialRolloverDraft: RolloverDraft = RolloverDraft.EMPTY,
) : UserDraftsRepository {
    val quickCaptureDraftFlow = MutableStateFlow(initialQuickCaptureDraft)
    val rolloverDraftFlow = MutableStateFlow(initialRolloverDraft)

    var quickCaptureSaveCalls: Int = 0
        private set
    var quickCaptureClearCalls: Int = 0
        private set
    var rolloverSaveCalls: Int = 0
        private set
    var rolloverClearCalls: Int = 0
        private set
    var clearAllCalls: Int = 0
        private set

    var failNextQuickCaptureRead: Boolean = false
    var failNextQuickCaptureWrite: Boolean = false
    var failNextRolloverRead: Boolean = false
    var failNextRolloverWrite: Boolean = false

    val currentQuickCaptureDraft: String
        get() = quickCaptureDraftFlow.value

    val currentRolloverDraft: RolloverDraft
        get() = rolloverDraftFlow.value

    override suspend fun getQuickCaptureDraft(): String {
        if (failNextQuickCaptureRead) {
            failNextQuickCaptureRead = false
            throw IOException("Simulated quick capture draft read failure")
        }
        return quickCaptureDraftFlow.value
    }

    override suspend fun saveQuickCaptureDraft(text: String) {
        if (failNextQuickCaptureWrite) {
            failNextQuickCaptureWrite = false
            throw IOException("Simulated quick capture draft write failure")
        }
        quickCaptureSaveCalls++
        quickCaptureDraftFlow.value = text
    }

    override suspend fun clearQuickCaptureDraft() {
        if (failNextQuickCaptureWrite) {
            failNextQuickCaptureWrite = false
            throw IOException("Simulated quick capture draft clear failure")
        }
        quickCaptureClearCalls++
        quickCaptureDraftFlow.value = ""
    }

    override fun observeRolloverDraft(): Flow<RolloverDraft> = rolloverDraftFlow

    override suspend fun getRolloverDraft(): RolloverDraft {
        if (failNextRolloverRead) {
            failNextRolloverRead = false
            throw IOException("Simulated draft read failure")
        }
        return rolloverDraftFlow.value
    }

    override suspend fun saveRolloverDraft(draft: RolloverDraft) {
        if (failNextRolloverWrite) {
            failNextRolloverWrite = false
            throw IOException("Simulated draft write failure")
        }
        rolloverSaveCalls++
        rolloverDraftFlow.value = draft
    }

    override suspend fun clearRolloverDraft() {
        if (failNextRolloverWrite) {
            failNextRolloverWrite = false
            throw IOException("Simulated draft clear failure")
        }
        rolloverClearCalls++
        rolloverDraftFlow.value = RolloverDraft.EMPTY
    }

    override suspend fun clearAllDrafts() {
        if (failNextQuickCaptureWrite || failNextRolloverWrite) {
            failNextQuickCaptureWrite = false
            failNextRolloverWrite = false
            throw IOException("Simulated user drafts clear failure")
        }
        clearAllCalls++
        quickCaptureDraftFlow.value = ""
        rolloverDraftFlow.value = RolloverDraft.EMPTY
    }
}
