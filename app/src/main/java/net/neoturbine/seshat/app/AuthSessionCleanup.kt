package net.neoturbine.seshat.app

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal class AuthSessionCleanup(
    initialUserId: String?,
    private val clearRolloverDraft: suspend (String) -> Unit,
    private val clearQuickCaptureDraft: suspend (String) -> Unit = {},
    private val clearActiveSession: () -> Unit,
    private val clearFirestorePersistence: suspend () -> Unit,
    private val onCleanupStateChanged: (Boolean) -> Unit = {},
) {
    private val lock = Any()
    private var observedUserId: String? = initialUserId

    suspend fun onAccountChanged(userId: String?) {
        val signedOutUserId =
            synchronized(lock) {
                val previousUserId = observedUserId
                observedUserId = userId
                previousUserId?.takeIf { it.isNotBlank() && userId == null }
            } ?: return

        withContext(NonCancellable) {
            onCleanupStateChanged(true)
            try {
                try {
                    clearActiveSession()
                } finally {
                    try {
                        clearRolloverDraft(signedOutUserId)
                    } finally {
                        try {
                            clearQuickCaptureDraft(signedOutUserId)
                        } finally {
                            clearFirestorePersistence()
                        }
                    }
                }
            } finally {
                onCleanupStateChanged(false)
            }
        }
    }
}

internal class SignOutReentrancyGuard {
    private val lock = Any()
    private var isSigningOut = false

    fun tryStart(): Boolean =
        synchronized(lock) {
            if (isSigningOut) {
                false
            } else {
                isSigningOut = true
                true
            }
        }

    fun reset() {
        synchronized(lock) {
            isSigningOut = false
        }
    }
}
