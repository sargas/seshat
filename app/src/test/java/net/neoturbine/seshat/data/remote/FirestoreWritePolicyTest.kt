package net.neoturbine.seshat.data.remote

import android.os.Looper
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FirestoreWritePolicyTest {
    @Test
    fun `resolveMetaExistence returns EXISTS immediately when already known to exist`() {
        assertEquals(
            MetaExistence.EXISTS,
            resolveMetaExistence(
                knownToExist = true,
                isOffline = true,
                lookupResult = DocumentLookupResult.CacheMissUnavailable,
            ),
        )
    }

    @Test
    fun `resolveMetaExistence returns CONFIRMED_ABSENT only when online and confirmed missing`() {
        assertEquals(
            MetaExistence.CONFIRMED_ABSENT,
            resolveMetaExistence(
                knownToExist = false,
                isOffline = false,
                lookupResult = DocumentLookupResult.ConfirmedMissing,
            ),
        )
    }

    @Test
    fun `resolveMetaExistence returns UNKNOWN when offline or cache miss so set is never guessed`() {
        assertEquals(
            MetaExistence.UNKNOWN,
            resolveMetaExistence(
                knownToExist = false,
                isOffline = true,
                lookupResult = DocumentLookupResult.CacheMissUnavailable,
            ),
        )
        assertEquals(
            MetaExistence.UNKNOWN,
            resolveMetaExistence(
                knownToExist = false,
                isOffline = true,
                lookupResult = DocumentLookupResult.ConfirmedMissing,
            ),
        )
        assertEquals(
            MetaExistence.UNKNOWN,
            resolveMetaExistence(
                knownToExist = false,
                isOffline = false,
                lookupResult = DocumentLookupResult.CacheMissUnavailable,
            ),
        )
    }

    @Test
    fun `resolveMetaExistence returns EXISTS when cached snapshot exists even while offline`() {
        assertEquals(
            MetaExistence.EXISTS,
            resolveMetaExistence(
                knownToExist = false,
                isOffline = true,
                lookupResult = DocumentLookupResult.Found(Unit),
            ),
        )
    }

    @Test
    fun `isFatalFirestoreWriteFailure treats transient network errors and cancellation as non-fatal`() {
        assertFalse(isFatalFirestoreWriteCode("UNAVAILABLE"))
        assertFalse(isFatalFirestoreWriteCode("DEADLINE_EXCEEDED"))
        assertFalse(isFatalFirestoreWriteFailure(CancellationException("scope cancelled")))
    }

    @Test
    fun `isFatalFirestoreWriteFailure ignores NOT_FOUND only when ignoreNotFound is enabled`() {
        val notFoundError =
            FirebaseFirestoreException("missing", FirebaseFirestoreException.Code.NOT_FOUND)
        val permissionDeniedError =
            FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)

        assertTrue(isFatalFirestoreWriteCode("NOT_FOUND"))
        assertTrue(isFatalFirestoreWriteFailure(notFoundError))
        assertFalse(isFatalFirestoreWriteCode("NOT_FOUND", ignoreNotFound = true))
        assertFalse(isFatalFirestoreWriteFailure(notFoundError, ignoreNotFound = true))
        assertTrue(isFatalFirestoreWriteFailure(permissionDeniedError, ignoreNotFound = true))
    }

    @Test
    fun `isFatalFirestoreWriteFailure treats rule rejections and local storage bugs as fatal`() {
        val fatalCodes =
            listOf(
                "PERMISSION_DENIED",
                "INVALID_ARGUMENT",
                "FAILED_PRECONDITION",
                "INTERNAL",
                "DATA_LOSS",
                "NOT_FOUND",
            )
        fatalCodes.forEach { code ->
            assertTrue("Expected $code to be fatal", isFatalFirestoreWriteCode(code))
        }
        assertTrue(isFatalFirestoreWriteFailure(IOException("SQLite disk I/O error")))
        assertTrue(isFatalFirestoreWriteFailure(IllegalStateException("Corrupt local cache")))
    }

    @Test
    fun `commitFirestoreWrite invokes onFatalWriteError and rethrows without duplicate logging on online fatal failure`() =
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
            assertEquals(1, fatalErrors.size)
            assertTrue(
                "Expected online synchronous failure to leave logging to caller, got: $reported",
                reported.isEmpty(),
            )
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

            assertEquals(1, fatalErrors.size)
            assertEquals(1, reported.size)
            assertSame(error, reported.single())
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
}
