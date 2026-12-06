package net.neoturbine.seshat.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
        val exception = IllegalStateException("Missing or insufficient permissions.")

        val rawJson =
            buildFirestoreErrorJson(
                rootError = exception,
                operationType = OperationType.UPDATE,
                path = "users/alice_uid_123/tasks/task-42",
                isSignedIn = true,
                emailVerified = true,
                providerIds = listOf("firebase", "google.com"),
                errorCodeOverride = "PERMISSION_DENIED",
            )

        assertFalse("JSON must not contain raw uid", rawJson.contains("alice_uid_123"))
        assertFalse("JSON must not contain userId key", rawJson.contains("\"userId\""))
        assertFalse("JSON must not contain email key", rawJson.contains("\"email\""))

        val parsed = Json.parseToJsonElement(rawJson).jsonObject
        assertEquals("Missing or insufficient permissions.", parsed.getValue("error").jsonPrimitive.content)
        assertEquals("PERMISSION_DENIED", parsed.getValue("errorCode").jsonPrimitive.content)
        assertEquals("update", parsed.getValue("operationType").jsonPrimitive.content)
        assertEquals("users/<redacted>/tasks/task-42", parsed.getValue("path").jsonPrimitive.content)

        val authInfo = parsed.getValue("authInfo").jsonObject
        assertTrue(authInfo.getValue("isSignedIn").jsonPrimitive.boolean)
        assertTrue(authInfo.getValue("emailVerified").jsonPrimitive.boolean)
        val providerIds = authInfo.getValue("providerIds").jsonArray
        assertEquals(2, providerIds.size)
        assertEquals("firebase", providerIds[0].jsonPrimitive.content)
        assertEquals("google.com", providerIds[1].jsonPrimitive.content)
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

        val parsed = Json.parseToJsonElement(rawJson).jsonObject
        assertEquals(exception.toString(), parsed.getValue("error").jsonPrimitive.content)
        assertFalse(parsed.containsKey("errorCode"))
        assertEquals("get", parsed.getValue("operationType").jsonPrimitive.content)
        assertFalse(parsed.containsKey("path"))

        val authInfo = parsed.getValue("authInfo").jsonObject
        assertFalse(authInfo.getValue("isSignedIn").jsonPrimitive.boolean)
        assertFalse(authInfo.containsKey("emailVerified"))
        assertEquals(0, authInfo.getValue("providerIds").jsonArray.size)
    }

    @Test
    fun `findFirestoreException returns null when no firestore cause is in chain`() {
        assertNull(findFirestoreException(IllegalArgumentException("no firestore cause")))
    }

    @Test
    fun `handleFirestoreErrorInternal unwraps non-cancellation root cause and logs PII-free JSON`() {
        val logged = mutableListOf<Pair<String, String>>()
        val wrappedStateError = CancellationException("outer", IllegalStateException("disk unavailable"))

        val unwrappedJson =
            handleFirestoreErrorInternal(
                exception = wrappedStateError,
                operationType = OperationType.WRITE,
                path = "users/bob_uid_456/journal_meta/state",
                errorCodeOverride = "PERMISSION_DENIED",
                logger = { tag, msg -> logged += tag to msg },
            )

        assertFalse(unwrappedJson.contains("bob_uid_456"))
        val parsedUnwrapped = Json.parseToJsonElement(unwrappedJson).jsonObject
        assertEquals("disk unavailable", parsedUnwrapped.getValue("error").jsonPrimitive.content)
        assertEquals("PERMISSION_DENIED", parsedUnwrapped.getValue("errorCode").jsonPrimitive.content)
        assertEquals("write", parsedUnwrapped.getValue("operationType").jsonPrimitive.content)
        assertEquals("users/<redacted>/journal_meta/state", parsedUnwrapped.getValue("path").jsonPrimitive.content)

        assertEquals(listOf("FirestoreError" to "Firestore Error: $unwrappedJson"), logged)

        val pureCancellation = CancellationException("scope cancelled")
        val cancellationJson =
            handleFirestoreErrorInternal(
                exception = pureCancellation,
                operationType = OperationType.DELETE,
                path = "users/unauthenticated/tasks/task-1",
                logger = { tag, msg -> logged += tag to msg },
            )
        val parsedCancellation = Json.parseToJsonElement(cancellationJson).jsonObject
        assertEquals("scope cancelled", parsedCancellation.getValue("error").jsonPrimitive.content)
        assertFalse(parsedCancellation.containsKey("errorCode"))
        assertEquals("delete", parsedCancellation.getValue("operationType").jsonPrimitive.content)
        assertEquals("users/unauthenticated/tasks/task-1", parsedCancellation.getValue("path").jsonPrimitive.content)
    }

    @Test
    fun `buildFirestoreErrorJson redacts user UID embedded in exception message`() {
        val exception =
            IllegalStateException(
                "PERMISSION_DENIED: Missing permissions for users/alice_uid_123/tasks/task-99",
            )

        val rawJson =
            buildFirestoreErrorJson(
                rootError = exception,
                operationType = OperationType.WRITE,
                path = "users/alice_uid_123/tasks/task-99",
                isSignedIn = true,
                emailVerified = true,
                providerIds = listOf("firebase"),
            )

        assertFalse("JSON must not leak uid in error message", rawJson.contains("alice_uid_123"))
        val parsed = Json.parseToJsonElement(rawJson).jsonObject
        assertEquals(
            "PERMISSION_DENIED: Missing permissions for users/<redacted>/tasks/task-99",
            parsed.getValue("error").jsonPrimitive.content,
        )
    }
}
