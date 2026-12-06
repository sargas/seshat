package net.neoturbine.seshat.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthSessionCleanupTest {
    @Test
    fun `initial unauthenticated state is ignored while later signed out transition cleans once`() =
        runTest {
            val cleanupEvents = mutableListOf<String>()
            val cleanup = cleanup(initialUserId = null, cleanupEvents)

            cleanup.onAccountChanged(null)
            cleanup.onAccountChanged("alice_uid_123")
            cleanup.onAccountChanged(null)
            cleanup.onAccountChanged(null)

            assertEquals(
                listOf("draft:alice_uid_123", "session", "firestore"),
                cleanupEvents,
            )
        }

    @Test
    fun `signed in to signed out transition clears draft session and Firestore once`() =
        runTest {
            val cleanupEvents = mutableListOf<String>()
            val cleanup = cleanup(initialUserId = "alice_uid_123", cleanupEvents)

            cleanup.onAccountChanged("alice_uid_123")
            cleanup.onAccountChanged(null)
            cleanup.onAccountChanged(null)

            assertEquals(
                listOf("draft:alice_uid_123", "session", "firestore"),
                cleanupEvents,
            )
        }

    @Test
    fun `cleanup state remains active until non cancellable cleanup finishes`() =
        runTest {
            val cleanupEvents = mutableListOf<String>()
            val draftClearStarted = CompletableDeferred<Unit>()
            val finishDraftClear = CompletableDeferred<Unit>()
            val cleanup =
                AuthSessionCleanup(
                    initialUserId = "alice_uid_123",
                    clearRolloverDraft = {
                        draftClearStarted.complete(Unit)
                        finishDraftClear.await()
                        cleanupEvents.add("draft")
                    },
                    clearActiveSession = { cleanupEvents.add("session") },
                    clearFirestorePersistence = { cleanupEvents.add("firestore") },
                )

            val cleanupJob = launch { cleanup.onAccountChanged(null) }
            draftClearStarted.await()
            cleanupJob.cancel()
            finishDraftClear.complete(Unit)
            cleanupJob.join()

            assertEquals(listOf("draft", "session", "firestore"), cleanupEvents)
        }

    @Test
    fun `sign out reentrancy guard accepts only one concurrent request`() {
        val guard = SignOutReentrancyGuard()

        assertTrue(guard.tryStart())
        assertFalse(guard.tryStart())

        guard.reset()

        assertTrue(guard.tryStart())
    }

    private fun cleanup(
        initialUserId: String?,
        events: MutableList<String>,
    ) = AuthSessionCleanup(
        initialUserId = initialUserId,
        clearRolloverDraft = { userId -> events.add("draft:$userId") },
        clearActiveSession = { events.add("session") },
        clearFirestorePersistence = { events.add("firestore") },
    )
}
