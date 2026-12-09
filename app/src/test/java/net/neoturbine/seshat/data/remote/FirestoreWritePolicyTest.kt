package net.neoturbine.seshat.data.remote

import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
}
