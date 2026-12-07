package net.neoturbine.seshat.testutil

import kotlinx.coroutines.flow.MutableStateFlow
import net.neoturbine.seshat.domain.port.QuickCaptureDraftRepository

/**
 * Shared in-memory [QuickCaptureDraftRepository] fake for unit, ViewModel, and Robolectric UI tests.
 */
class FakeQuickCaptureDraftRepository(
    initialDraft: String = "",
) : QuickCaptureDraftRepository {
    val draftFlow = MutableStateFlow(initialDraft)

    var saveCalls: Int = 0
        private set
    var clearCalls: Int = 0
        private set
    var failNextRead: Boolean = false
    var failNextWrite: Boolean = false

    val currentDraft: String
        get() = draftFlow.value

    override suspend fun getDraft(): String {
        if (failNextRead) {
            failNextRead = false
            throw IllegalStateException("Simulated quick capture draft read failure")
        }
        return draftFlow.value
    }

    override suspend fun saveDraft(text: String) {
        if (failNextWrite) {
            failNextWrite = false
            throw IllegalStateException("Simulated quick capture draft write failure")
        }
        saveCalls++
        draftFlow.value = text
    }

    override suspend fun clearDraft() {
        if (failNextWrite) {
            failNextWrite = false
            throw IllegalStateException("Simulated quick capture draft clear failure")
        }
        clearCalls++
        draftFlow.value = ""
    }
}
