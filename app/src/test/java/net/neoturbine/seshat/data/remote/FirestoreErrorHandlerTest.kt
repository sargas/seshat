package net.neoturbine.seshat.data.remote

import android.os.Looper
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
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
    fun `isFatalFirestoreWriteCode and isFatalFirestoreWriteFailure classify enum codes and throwables`() {
        val codeCases =
            listOf(
                Triple(FirebaseFirestoreException.Code.UNAVAILABLE, false, false),
                Triple(FirebaseFirestoreException.Code.DEADLINE_EXCEEDED, false, false),
                Triple(FirebaseFirestoreException.Code.NOT_FOUND, false, true),
                Triple(FirebaseFirestoreException.Code.NOT_FOUND, true, false),
                Triple(FirebaseFirestoreException.Code.PERMISSION_DENIED, true, true),
                Triple(FirebaseFirestoreException.Code.INVALID_ARGUMENT, false, true),
                Triple(FirebaseFirestoreException.Code.FAILED_PRECONDITION, false, true),
                Triple(FirebaseFirestoreException.Code.INTERNAL, false, true),
                Triple(FirebaseFirestoreException.Code.DATA_LOSS, false, true),
            )
        codeCases.forEach { (code, ignoreNotFound, expectedFatal) ->
            assertEquals(
                "code=$code ignoreNotFound=$ignoreNotFound",
                expectedFatal,
                isFatalFirestoreWriteCode(code, ignoreNotFound = ignoreNotFound),
            )
            assertEquals(
                "exception code=$code ignoreNotFound=$ignoreNotFound",
                expectedFatal,
                isFatalFirestoreWriteFailure(
                    FirebaseFirestoreException("err", code),
                    ignoreNotFound = ignoreNotFound,
                ),
            )
        }
        assertFalse(isFatalFirestoreWriteFailure(CancellationException("scope cancelled")))
        assertFalse(
            isFatalFirestoreWriteFailure(
                CancellationException(
                    "wrapped",
                    FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE),
                ),
            ),
        )
        assertTrue(
            isFatalFirestoreWriteFailure(
                CancellationException(
                    "wrapped",
                    FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
                ),
            ),
        )
        assertTrue(isFatalFirestoreWriteFailure(IOException("SQLite disk I/O error")))
        assertTrue(isFatalFirestoreWriteFailure(IllegalStateException("Corrupt local cache")))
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

    @Test
    fun `commitFirestoreWrite crashes and rethrows without logging on online fatal failure`() =
        runTest {
            val fatalErrors = mutableListOf<Throwable>()
            val reported = mutableListOf<Throwable>()
            val error = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)

            val thrown =
                runCatching {
                    commitFirestoreWrite(
                        task = Tasks.forException<Void>(error),
                        isOffline = false,
                        path = "users/alice_uid_123/tasks/task-1",
                        isSameSignedInUser = { true },
                        onFatalWriteError = { fatalErrors += it },
                        diagnosticReporter = DiagnosticReporter { _, _, recorded, _ -> reported += recorded },
                    )
                }.exceptionOrNull()

            assertSame(error, thrown)
            assertEquals(listOf<Throwable>(error), fatalErrors)
            assertTrue(reported.isEmpty())
        }

    @Test
    fun `commitFirestoreWrite ignores transient UNAVAILABLE without crashing or logging`() =
        runTest {
            val fatalErrors = mutableListOf<Throwable>()
            val reported = mutableListOf<Throwable>()
            val unavailable = FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE)

            val thrown =
                runCatching {
                    commitFirestoreWrite(
                        task = Tasks.forException<Void>(unavailable),
                        isOffline = false,
                        path = "users/alice_uid_123/tasks/task-1",
                        isSameSignedInUser = { true },
                        onFatalWriteError = { fatalErrors += it },
                        diagnosticReporter = DiagnosticReporter { _, _, recorded, _ -> reported += recorded },
                    )
                }.exceptionOrNull()

            assertSame(unavailable, thrown)
            assertTrue(fatalErrors.isEmpty())
            assertTrue(reported.isEmpty())
        }

    @Test
    fun `commitFirestoreWrite logs once and invokes onFatalWriteError on offline async fatal failure`() =
        runTest {
            val fatalErrors = mutableListOf<Throwable>()
            val reported = mutableListOf<Throwable>()
            val error = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)

            commitFirestoreWrite(
                task = Tasks.forException<Void>(error),
                isOffline = true,
                path = "users/alice_uid_123/tasks/task-1",
                isSameSignedInUser = { true },
                onFatalWriteError = { fatalErrors += it },
                diagnosticReporter = DiagnosticReporter { _, _, recorded, _ -> reported += recorded },
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(listOf<Throwable>(error), fatalErrors)
            assertEquals(listOf<Throwable>(error), reported)
        }

    @Test
    fun `commitFirestoreWrite attaches failure listener after online ack timeout and respects user switch`() =
        runTest {
            val permissionDenied =
                FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)

            // Same user still signed in -> logs once and crashes once when timed-out write later fails
            val sameUserFatal = mutableListOf<Throwable>()
            val sameUserReported = mutableListOf<Throwable>()
            val sameUserPending = TaskCompletionSource<Void>()
            val sameUserJob =
                launch {
                    commitFirestoreWrite(
                        task = sameUserPending.task,
                        isOffline = false,
                        path = "users/alice_uid_123/tasks/task-1",
                        isSameSignedInUser = { true },
                        onFatalWriteError = { sameUserFatal += it },
                        diagnosticReporter = DiagnosticReporter { _, _, recorded, _ -> sameUserReported += recorded },
                    )
                }
            advanceTimeBy(ONLINE_WRITE_ACK_TIMEOUT_MS + 1L)
            runCurrent()
            assertTrue(sameUserJob.isCompleted)

            sameUserPending.setException(permissionDenied)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf<Throwable>(permissionDenied), sameUserFatal)
            assertEquals(listOf<Throwable>(permissionDenied), sameUserReported)

            // User switched before late failure -> neither logs nor crashes
            val switchedFatal = mutableListOf<Throwable>()
            val switchedReported = mutableListOf<Throwable>()
            var sameUser = true
            val switchedPending = TaskCompletionSource<Void>()
            val switchedJob =
                launch {
                    commitFirestoreWrite(
                        task = switchedPending.task,
                        isOffline = false,
                        path = "users/alice_uid_123/tasks/task-1",
                        isSameSignedInUser = { sameUser },
                        onFatalWriteError = { switchedFatal += it },
                        diagnosticReporter = DiagnosticReporter { _, _, recorded, _ -> switchedReported += recorded },
                    )
                }
            advanceTimeBy(ONLINE_WRITE_ACK_TIMEOUT_MS + 1L)
            runCurrent()
            assertTrue(switchedJob.isCompleted)

            sameUser = false
            switchedPending.setException(permissionDenied)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(switchedFatal.isEmpty())
            assertTrue(switchedReported.isEmpty())
        }
}
