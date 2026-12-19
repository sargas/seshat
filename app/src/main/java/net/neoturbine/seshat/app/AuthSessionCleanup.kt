package net.neoturbine.seshat.app

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal class AuthSessionCleanup(
    initialUserId: String?,
    private val clearRolloverDraft: suspend (String) -> Unit,
    private val clearQuickCaptureDraft: suspend (String) -> Unit = {},
    private val clearActiveSession: () -> Unit,
    private val clearFirestorePersistence: suspend () -> Unit,
    private val onAccountTransition: (String?) -> Unit = {},
    private val onCleanupStateChanged: (Boolean) -> Unit = {},
) {
    private val lock = Any()
    private var observedUserId: String? = initialUserId

    suspend fun onAccountChanged(userId: String?) {
        val (previousUserId, changed) =
            synchronized(lock) {
                val previous = observedUserId
                observedUserId = userId
                previous to (previous != userId)
            }
        if (changed) {
            onAccountTransition(userId)
        }
        val signedOutUserId =
            previousUserId?.takeIf { it.isNotBlank() && userId == null } ?: return

        val firstFailure =
            withContext(NonCancellable) {
                onCleanupStateChanged(true)
                try {
                    val cleanupSteps: List<suspend () -> Unit> =
                        listOf(
                            { clearActiveSession() },
                            { clearRolloverDraft(signedOutUserId) },
                            { clearQuickCaptureDraft(signedOutUserId) },
                            { clearFirestorePersistence() },
                        )
                    var failure: Throwable? = null
                    for (step in cleanupSteps) {
                        runCatching { step() }.onFailure { error ->
                            if (failure == null) {
                                failure = error
                            } else {
                                failure.addSuppressed(error)
                            }
                        }
                    }
                    failure
                } finally {
                    onCleanupStateChanged(false)
                }
            }
        firstFailure?.let { throw it }
    }
}
