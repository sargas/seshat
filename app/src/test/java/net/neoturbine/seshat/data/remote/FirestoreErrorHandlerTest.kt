package net.neoturbine.seshat.data.remote

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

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
    fun `buildFirestoreErrorJson omits email and uid PII and includes redacted path and error code`() {
        val exception =
            FirebaseFirestoreException(
                "Missing or insufficient permissions.",
                FirebaseFirestoreException.Code.PERMISSION_DENIED,
            )

        val rawJson =
            buildFirestoreErrorJson(
                rootError = exception,
                operationType = OperationType.UPDATE,
                path = "users/alice_uid_123/tasks/task-42",
                isSignedIn = true,
                emailVerified = true,
                providerIds = listOf("firebase", "google.com"),
            )

        assertFalse("JSON must not contain raw uid", rawJson.contains("alice_uid_123"))
        assertFalse("JSON must not contain userId key", rawJson.contains("\"userId\""))
        assertFalse("JSON must not contain email key", rawJson.contains("\"email\""))

        val parsed = JSONObject(rawJson)
        assertEquals("Missing or insufficient permissions.", parsed.getString("error"))
        assertEquals("PERMISSION_DENIED", parsed.getString("errorCode"))
        assertEquals("update", parsed.getString("operationType"))
        assertEquals("users/<redacted>/tasks/task-42", parsed.getString("path"))

        val authInfo = parsed.getJSONObject("authInfo")
        assertTrue(authInfo.getBoolean("isSignedIn"))
        assertTrue(authInfo.getBoolean("emailVerified"))
        val providerIds = authInfo.getJSONArray("providerIds")
        assertEquals(2, providerIds.length())
        assertEquals("firebase", providerIds.getString(0))
        assertEquals("google.com", providerIds.getString(1))
    }

    @Test
    fun `buildFirestoreErrorJson handles non-firestore exception null message signed-out auth and null path`() {
        val exception = IllegalStateException()

        val rawJson =
            buildFirestoreErrorJson(
                rootError = exception,
                operationType = OperationType.GET,
                path = null,
                isSignedIn = false,
                emailVerified = null,
                providerIds = emptyList(),
            )

        val parsed = JSONObject(rawJson)
        assertEquals(exception.toString(), parsed.getString("error"))
        assertFalse(parsed.has("errorCode"))
        assertEquals("get", parsed.getString("operationType"))
        assertFalse(parsed.has("path"))

        val authInfo = parsed.getJSONObject("authInfo")
        assertFalse(authInfo.getBoolean("isSignedIn"))
        assertFalse(authInfo.has("emailVerified"))
        assertEquals(0, authInfo.getJSONArray("providerIds").length())
    }

    @Test
    fun `findFirestoreException unwraps nested cause chain`() {
        val firestoreException =
            FirebaseFirestoreException(
                "Unavailable",
                FirebaseFirestoreException.Code.UNAVAILABLE,
            )
        val wrapped = IllegalStateException("wrapper", firestoreException)

        assertEquals(firestoreException, findFirestoreException(wrapped))
        assertNull(findFirestoreException(IllegalArgumentException("no firestore cause")))
    }

    @Test
    fun `handleFirestoreError unwraps Firestore cause through CancellationException and logs PII-free JSON`() {
        ShadowLog.clear()
        val firestoreException =
            FirebaseFirestoreException(
                "Permission denied by rules",
                FirebaseFirestoreException.Code.PERMISSION_DENIED,
            )
        val cancelled = CancellationException("listener cancelled", firestoreException)

        val rawJson =
            handleFirestoreError(
                exception = cancelled,
                operationType = OperationType.LIST,
                path = "users/alice_uid_123/tasks",
            )

        assertFalse(rawJson.contains("alice_uid_123"))
        val parsed = JSONObject(rawJson)
        assertEquals("Permission denied by rules", parsed.getString("error"))
        assertEquals("PERMISSION_DENIED", parsed.getString("errorCode"))
        assertEquals("list", parsed.getString("operationType"))
        assertEquals("users/<redacted>/tasks", parsed.getString("path"))

        val authInfo = parsed.getJSONObject("authInfo")
        assertFalse(authInfo.getBoolean("isSignedIn"))
        assertFalse(authInfo.has("emailVerified"))
        assertEquals(0, authInfo.getJSONArray("providerIds").length())

        val errorLogs = ShadowLog.getLogsForTag("FirestoreError")
        assertEquals(1, errorLogs.size)
        assertEquals(Log.ERROR, errorLogs.single().type)
        assertEquals("Firestore Error: $rawJson", errorLogs.single().msg)
    }

    @Test
    fun `handleFirestoreError unwraps non-cancellation root cause and falls back to CancellationException`() {
        ShadowLog.clear()
        val wrappedStateError = CancellationException("outer", IllegalStateException("disk unavailable"))

        val unwrappedJson =
            handleFirestoreError(
                exception = wrappedStateError,
                operationType = OperationType.WRITE,
                path = "users/bob_uid_456/journal_meta/state",
            )
        val parsedUnwrapped = JSONObject(unwrappedJson)
        assertEquals("disk unavailable", parsedUnwrapped.getString("error"))
        assertFalse(parsedUnwrapped.has("errorCode"))
        assertEquals("write", parsedUnwrapped.getString("operationType"))
        assertEquals("users/<redacted>/journal_meta/state", parsedUnwrapped.getString("path"))

        val pureCancellation = CancellationException("scope cancelled")
        val cancellationJson =
            handleFirestoreError(
                exception = pureCancellation,
                operationType = OperationType.DELETE,
                path = "users/unauthenticated/tasks/task-1",
            )
        val parsedCancellation = JSONObject(cancellationJson)
        assertEquals("scope cancelled", parsedCancellation.getString("error"))
        assertEquals("delete", parsedCancellation.getString("operationType"))
        assertEquals("users/unauthenticated/tasks/task-1", parsedCancellation.getString("path"))
    }
}
