package net.neoturbine.seshat.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
                listOf("session", "rollover:alice_uid_123", "capture:alice_uid_123", "firestore"),
                cleanupEvents,
            )
        }

    @Test
    fun `signed in to signed out transition clears session drafts and Firestore once`() =
        runTest {
            val cleanupEvents = mutableListOf<String>()
            val cleanup = cleanup(initialUserId = "alice_uid_123", cleanupEvents)

            cleanup.onAccountChanged("alice_uid_123")
            cleanup.onAccountChanged(null)
            cleanup.onAccountChanged(null)

            assertEquals(
                listOf("session", "rollover:alice_uid_123", "capture:alice_uid_123", "firestore"),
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
                        cleanupEvents.add("rollover")
                    },
                    clearQuickCaptureDraft = { cleanupEvents.add("capture") },
                    clearActiveSession = { cleanupEvents.add("session") },
                    clearFirestorePersistence = { cleanupEvents.add("firestore") },
                )

            val cleanupJob = launch { cleanup.onAccountChanged(null) }
            draftClearStarted.await()
            cleanupJob.cancel()
            finishDraftClear.complete(Unit)
            cleanupJob.join()

            assertEquals(listOf("session", "rollover", "capture", "firestore"), cleanupEvents)
        }

    @Test
    fun `subsequent cleanup steps still execute when rollover draft cleanup throws`() =
        runTest {
            val cleanupEvents = mutableListOf<String>()
            val stateChanges = mutableListOf<Boolean>()
            val cleanup =
                AuthSessionCleanup(
                    initialUserId = "alice_uid_123",
                    clearRolloverDraft = { throw IllegalStateException("Simulated rollover cleanup error") },
                    clearQuickCaptureDraft = { userId -> cleanupEvents.add("capture:$userId") },
                    clearActiveSession = { cleanupEvents.add("session") },
                    clearFirestorePersistence = { cleanupEvents.add("firestore") },
                    onCleanupStateChanged = { stateChanges.add(it) },
                )

            val failure = runCatching { cleanup.onAccountChanged(null) }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals(listOf("session", "capture:alice_uid_123", "firestore"), cleanupEvents)
            assertEquals(listOf(true, false), stateChanges)
        }

    @Test
    fun `multiple cleanup failures preserve primary exception with suppressed follow-ups`() =
        runTest {
            val cleanupEvents = mutableListOf<String>()
            val cleanup =
                AuthSessionCleanup(
                    initialUserId = "alice_uid_123",
                    clearRolloverDraft = { throw IllegalStateException("Rollover failure") },
                    clearQuickCaptureDraft = { throw IllegalArgumentException("Capture failure") },
                    clearActiveSession = { cleanupEvents.add("session") },
                    clearFirestorePersistence = { cleanupEvents.add("firestore") },
                )

            val failure = runCatching { cleanup.onAccountChanged(null) }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals(1, failure?.suppressedExceptions?.size)
            assertTrue(failure?.suppressedExceptions?.first() is IllegalArgumentException)
            assertEquals(listOf("session", "firestore"), cleanupEvents)
        }

    @Test
    fun `account transition callback fires on sign-in, direct account switch, and sign-out`() =
        runTest {
            val transitions = mutableListOf<String?>()
            val cleanup =
                AuthSessionCleanup(
                    initialUserId = null,
                    clearRolloverDraft = {},
                    clearQuickCaptureDraft = {},
                    clearActiveSession = {},
                    clearFirestorePersistence = {},
                    onAccountTransition = { transitions.add(it) },
                )

            cleanup.onAccountChanged(null)
            cleanup.onAccountChanged("alice_uid_123")
            cleanup.onAccountChanged("alice_uid_123")
            cleanup.onAccountChanged("bob_uid_456")
            cleanup.onAccountChanged(null)

            assertEquals(listOf("alice_uid_123", "bob_uid_456", null), transitions)
        }

    private fun cleanup(
        initialUserId: String?,
        events: MutableList<String>,
    ) = AuthSessionCleanup(
        initialUserId = initialUserId,
        clearRolloverDraft = { userId -> events.add("rollover:$userId") },
        clearQuickCaptureDraft = { userId -> events.add("capture:$userId") },
        clearActiveSession = { events.add("session") },
        clearFirestorePersistence = { events.add("firestore") },
    )
}
