package net.neoturbine.seshat.data.remote

import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FirestoreErrorHandlerTest {
    @Test
    fun `redactFirestorePath redacts user UID segment while preserving collection and doc IDs`() {
        assertEquals(
            "users/<redacted>/tasks/task-123",
            redactFirestorePath("users/alice_uid_123/tasks/task-123"),
        )
        assertEquals(
            "users/<redacted>/journal_meta/state",
            redactFirestorePath("users/alice_uid_123/journal_meta/state"),
        )
    }

    @Test
    fun `redactFirestorePath preserves unauthenticated sentinel non-user paths null and blank paths`() {
        assertEquals(
            "users/unauthenticated/journal_meta/state",
            redactFirestorePath("users/unauthenticated/journal_meta/state"),
        )
        assertEquals("system/health", redactFirestorePath("system/health"))
        assertNull(redactFirestorePath(null))
        assertEquals("", redactFirestorePath(""))
        assertEquals("   ", redactFirestorePath("   "))
    }

    @Test
    fun `findFirestoreException returns matching cause or null when absent`() {
        val firestoreError =
            FirebaseFirestoreException(
                "Permission denied",
                FirebaseFirestoreException.Code.PERMISSION_DENIED,
            )
        val wrapped = CancellationException("cancelled", firestoreError)
        assertSame(firestoreError, findFirestoreException(wrapped))
        assertNull(findFirestoreException(IllegalArgumentException("no firestore cause")))
    }

    @Test
    fun `logFirestoreFailureInternal skips cancellation and transient network errors`() {
        val logged = mutableListOf<Pair<String, String>>()
        val reported = mutableListOf<String>()
        val logger: (String, String) -> Unit = { tag, msg -> logged += tag to msg }
        val reporter =
            DiagnosticReporter { category, message, _, _ ->
                reported += "$category:$message"
            }

        logFirestoreFailureInternal(
            path = "users/alice_uid_123/tasks/task-1",
            error = CancellationException("scope cancelled"),
            logger = logger,
            diagnosticReporter = reporter,
        )
        logFirestoreFailureInternal(
            path = "users/alice_uid_123/tasks/task-1",
            error = FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE),
            logger = logger,
            diagnosticReporter = reporter,
        )
        logFirestoreFailureInternal(
            path = "users/alice_uid_123/tasks/task-1",
            error = FirebaseFirestoreException("timeout", FirebaseFirestoreException.Code.DEADLINE_EXCEEDED),
            logger = logger,
            diagnosticReporter = reporter,
        )
        logFirestoreFailureInternal(
            path = "users/alice_uid_123/tasks/task-1",
            error =
                CancellationException(
                    "stream cancelled",
                    FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE),
                ),
            logger = logger,
            diagnosticReporter = reporter,
        )

        assertTrue("Expected no logs for cancellation or transient errors, got: $logged", logged.isEmpty())
        assertTrue(
            "Expected no diagnostic reports for cancellation or transient errors, got: $reported",
            reported.isEmpty(),
        )
    }

    @Test
    fun `logFirestoreFailureInternal logs fatal firestore errors with redacted path and message`() {
        val logged = mutableListOf<Pair<String, String>>()
        val reported = mutableListOf<Triple<String, Throwable, Map<String, String>>>()
        val error =
            FirebaseFirestoreException(
                "Missing permissions for users/alice_uid_123/tasks/task-99",
                FirebaseFirestoreException.Code.PERMISSION_DENIED,
            )

        logFirestoreFailureInternal(
            path = "users/alice_uid_123/tasks/task-99",
            error = error,
            logger = { tag, msg -> logged += tag to msg },
            diagnosticReporter = { category, _, recordedError, attributes ->
                reported += Triple(category, recordedError, attributes)
            },
        )

        assertEquals(1, logged.size)
        val (tag, message) = logged.single()
        assertEquals("FirestoreError", tag)
        assertFalse("Log must not contain raw uid", message.contains("alice_uid_123"))
        assertTrue(message.contains("[PERMISSION_DENIED]"))
        assertTrue(message.contains("users/<redacted>/tasks/task-99"))
        assertTrue(message.contains("Missing permissions for users/<redacted>/tasks/task-99"))

        assertEquals(1, reported.size)
        val (category, recordedError, attributes) = reported.single()
        assertEquals("firestore", category)
        assertSame(error, recordedError)
        assertEquals("PERMISSION_DENIED", attributes["firestore_code"])
        assertEquals("users/<redacted>/tasks/task-99", attributes["firestore_path"])
    }

    @Test
    fun `logFirestoreFailureInternal unwraps firestore cause from cancellation and handles null path`() {
        val logged = mutableListOf<Pair<String, String>>()
        val firestoreError =
            FirebaseFirestoreException(
                "Invalid payload",
                FirebaseFirestoreException.Code.INVALID_ARGUMENT,
            )

        logFirestoreFailureInternal(
            path = null,
            error = CancellationException("outer", firestoreError),
            logger = { tag, msg -> logged += tag to msg },
        )

        assertEquals(1, logged.size)
        assertEquals(
            "Firestore failure [INVALID_ARGUMENT] at <unknown>: Invalid payload",
            logged.single().second,
        )
    }

    @Test
    fun `logFirestoreFailureInternal logs non-firestore errors with class name and redacted path`() {
        val logged = mutableListOf<Pair<String, String>>()

        logFirestoreFailureInternal(
            path = "users/bob_uid_456/journal_meta/state",
            error = IllegalStateException("Corrupt cache"),
            logger = { tag, msg -> logged += tag to msg },
        )

        assertEquals(1, logged.size)
        assertEquals(
            "Firestore failure [IllegalStateException] at users/<redacted>/journal_meta/state: Corrupt cache",
            logged.single().second,
        )
    }
}
