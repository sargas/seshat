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

@RunWith(RobolectricTestRunner::class)
class FirestoreErrorHandlerTest {
    private data class ReportedFailure(
        val category: String,
        val message: String,
        val error: Throwable,
        val attributes: Map<String, String>,
    )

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
    fun `logFirestoreFailure skips cancellation and transient network errors`() {
        val reported = mutableListOf<ReportedFailure>()
        val reporter =
            DiagnosticReporter { category, message, error, attributes ->
                reported += ReportedFailure(category, message, error, attributes)
            }

        logFirestoreFailure(
            path = "users/alice_uid_123/tasks/task-1",
            error = CancellationException("scope cancelled"),
            diagnosticReporter = reporter,
        )
        logFirestoreFailure(
            path = "users/alice_uid_123/tasks/task-1",
            error = FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE),
            diagnosticReporter = reporter,
        )
        logFirestoreFailure(
            path = "users/alice_uid_123/tasks/task-1",
            error = FirebaseFirestoreException("timeout", FirebaseFirestoreException.Code.DEADLINE_EXCEEDED),
            diagnosticReporter = reporter,
        )
        logFirestoreFailure(
            path = "users/alice_uid_123/tasks/task-1",
            error =
                CancellationException(
                    "stream cancelled",
                    FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE),
                ),
            diagnosticReporter = reporter,
        )

        assertTrue(
            "Expected no diagnostic reports for cancellation or transient errors, got: $reported",
            reported.isEmpty(),
        )
    }

    @Test
    fun `logFirestoreFailure reports fatal firestore errors with redacted path and message`() {
        val reported = mutableListOf<ReportedFailure>()
        val error =
            FirebaseFirestoreException(
                "Missing permissions for example@example.com at users/alice_uid_123/tasks/task-99",
                FirebaseFirestoreException.Code.PERMISSION_DENIED,
            )

        logFirestoreFailure(
            path = "users/alice_uid_123/tasks/task-99",
            error = error,
            diagnosticReporter = { category, message, recordedError, attributes ->
                reported += ReportedFailure(category, message, recordedError, attributes)
            },
        )

        assertEquals(1, reported.size)
        val failure = reported.single()
        assertEquals("firestore", failure.category)
        assertFalse("Diagnostic must not contain raw uid", failure.message.contains("alice_uid_123"))
        assertFalse("Diagnostic must not contain raw email", failure.message.contains("example@example.com"))
        assertTrue(failure.message.contains("[PERMISSION_DENIED]"))
        assertTrue(failure.message.contains("users/<redacted>/tasks/task-99"))
        assertTrue(failure.message.contains("<redacted-email>"))
        assertTrue(
            failure.message.contains(
                "Missing permissions for <redacted-email> at users/<redacted>/tasks/task-99",
            ),
        )
        assertSame(error, failure.error)
        assertEquals("PERMISSION_DENIED", failure.attributes["firestore_code"])
        assertEquals("users/<redacted>/tasks/task-99", failure.attributes["firestore_path"])
    }

    @Test
    fun `logFirestoreFailure unwraps firestore cause from cancellation and handles null path`() {
        val reported = mutableListOf<ReportedFailure>()
        val firestoreError =
            FirebaseFirestoreException(
                "Invalid payload",
                FirebaseFirestoreException.Code.INVALID_ARGUMENT,
            )

        logFirestoreFailure(
            path = null,
            error = CancellationException("outer", firestoreError),
            diagnosticReporter = { category, message, recordedError, attributes ->
                reported += ReportedFailure(category, message, recordedError, attributes)
            },
        )

        assertEquals(1, reported.size)
        val failure = reported.single()
        assertEquals(
            "Firestore failure [INVALID_ARGUMENT] at <unknown>: Invalid payload",
            failure.message,
        )
        assertSame(firestoreError, failure.error)
        assertEquals("<unknown>", failure.attributes["firestore_path"])
    }

    @Test
    fun `logFirestoreFailure reports non-firestore errors with class name and redacted path`() {
        val reported = mutableListOf<ReportedFailure>()
        val error = IllegalStateException("Corrupt cache")

        logFirestoreFailure(
            path = "users/bob_uid_456/journal_meta/state",
            error = error,
            diagnosticReporter = { category, message, recordedError, attributes ->
                reported += ReportedFailure(category, message, recordedError, attributes)
            },
        )

        assertEquals(1, reported.size)
        val failure = reported.single()
        assertEquals(
            "Firestore failure [IllegalStateException] at users/<redacted>/journal_meta/state: Corrupt cache",
            failure.message,
        )
        assertSame(error, failure.error)
        assertEquals("IllegalStateException", failure.attributes["firestore_code"])
        assertEquals("users/<redacted>/journal_meta/state", failure.attributes["firestore_path"])
    }
}
