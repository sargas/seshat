package net.neoturbine.seshat.data.remote

import com.google.firebase.firestore.FirebaseFirestoreException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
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
    fun `redactFirestorePath preserves unauthenticated sentinel null and blank paths`() {
        assertEquals(
            "users/unauthenticated/journal_meta/state",
            redactFirestorePath("users/unauthenticated/journal_meta/state"),
        )
        assertNull(redactFirestorePath(null))
        assertEquals("", redactFirestorePath(""))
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
                providerIds = listOf("google.com"),
            )

        assertFalse("JSON must not contain raw uid", rawJson.contains("alice_uid_123"))
        assertFalse("JSON must not contain userId key", rawJson.contains("\"userId\""))
        assertFalse("JSON must not contain email key", rawJson.contains("\"email\""))

        val parsed = JSONObject(rawJson)
        assertEquals("PERMISSION_DENIED", parsed.getString("errorCode"))
        assertEquals("update", parsed.getString("operationType"))
        assertEquals("users/<redacted>/tasks/task-42", parsed.getString("path"))

        val authInfo = parsed.getJSONObject("authInfo")
        assertTrue(authInfo.getBoolean("isSignedIn"))
        assertTrue(authInfo.getBoolean("emailVerified"))
        assertEquals("google.com", authInfo.getJSONArray("providerIds").getString(0))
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
}
