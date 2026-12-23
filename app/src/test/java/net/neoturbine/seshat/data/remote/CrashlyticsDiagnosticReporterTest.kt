package net.neoturbine.seshat.data.remote

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrashlyticsDiagnosticReporterTest {
    private data class RecordedEvent(
        val logMessage: String,
        val error: Throwable,
        val attributes: Map<String, String>,
    )

    @Test
    fun `recordNonFatal skips ordinary coroutine cancellation but records timeout cancellation`() {
        val events = mutableListOf<RecordedEvent>()
        val reporter =
            CrashlyticsDiagnosticReporter { logMessage, error, attributes ->
                events += RecordedEvent(logMessage, error, attributes)
            }

        reporter.recordNonFatal(
            category = "widget_refresh",
            message = "Cancelled",
            error = CancellationException("scope cancelled"),
            attributes = emptyMap(),
        )
        assertTrue("Expected ordinary CancellationException to be ignored", events.isEmpty())

        val timeoutError = createTimeoutCancellationException()
        reporter.recordNonFatal(
            category = "widget_refresh",
            message = "Timed out",
            error = timeoutError,
            attributes = mapOf("is_timeout" to "true"),
        )
        assertEquals(1, events.size)
        assertSame(timeoutError, events.single().error)
        assertEquals("widget_refresh", events.single().attributes["diagnostic_category"])
        assertEquals("true", events.single().attributes["is_timeout"])
    }

    @Test
    fun `recordNonFatal redacts user uids and emails across message attributes and throwable chain`() {
        val events = mutableListOf<RecordedEvent>()
        val reporter =
            CrashlyticsDiagnosticReporter { logMessage, error, attributes ->
                events += RecordedEvent(logMessage, error, attributes)
            }

        val rootCause =
            IllegalStateException("Denied for example@example.com on users/alice_uid_123/tasks/task-1")
        val outer = RuntimeException("Sync failed for users/alice_uid_123/journal_meta/state", rootCause)

        reporter.recordNonFatal(
            category = "firestore",
            message = "Failure for example@example.com at users/alice_uid_123/tasks/task-1",
            error = outer,
            attributes =
                mapOf(
                    "diagnostic_category" to "spoofed",
                    " " to "ignored",
                    "path" to "users/alice_uid_123/tasks/task-1",
                    "contact" to "example@example.com",
                    "unauth" to "users/unauthenticated/journal_meta/state",
                ),
        )

        assertEquals(1, events.size)
        val recorded = events.single()
        assertFalse(recorded.logMessage.contains("alice_uid_123"))
        assertFalse(recorded.logMessage.contains("example@example.com"))
        assertTrue(recorded.logMessage.contains("users/<redacted>/tasks/task-1"))
        assertTrue(recorded.logMessage.contains("<redacted-email>"))

        assertEquals("firestore", recorded.attributes["diagnostic_category"])
        assertFalse(" " in recorded.attributes)
        assertEquals("users/<redacted>/tasks/task-1", recorded.attributes["path"])
        assertEquals("<redacted-email>", recorded.attributes["contact"])
        assertEquals("users/unauthenticated/journal_meta/state", recorded.attributes["unauth"])

        assertTrue(recorded.error is RedactedDiagnosticException)
        val errorMessage = recorded.error.message.orEmpty()
        assertFalse(errorMessage.contains("alice_uid_123"))
        assertFalse(errorMessage.contains("example@example.com"))
        assertTrue(errorMessage.contains("users/<redacted>/journal_meta/state"))
        assertTrue(errorMessage.contains("users/<redacted>/tasks/task-1"))
        assertTrue(errorMessage.contains("<redacted-email>"))
        assertArrayEquals(outer.stackTrace, recorded.error.stackTrace)
    }

    @Test
    fun `recordNonFatal preserves original throwable when no PII is present`() {
        val events = mutableListOf<RecordedEvent>()
        val reporter =
            CrashlyticsDiagnosticReporter { logMessage, error, attributes ->
                events += RecordedEvent(logMessage, error, attributes)
            }

        val cleanError = IllegalStateException("Corrupt local cache")
        reporter.recordNonFatal(
            category = "firestore",
            message = "Cache error",
            error = cleanError,
            attributes = emptyMap(),
        )

        assertEquals(1, events.size)
        assertSame(cleanError, events.single().error)
        assertEquals("[firestore] Cache error", events.single().logMessage)
    }

    @Test
    fun `context backed reporter safely no ops when firebase app is uninitialized`() {
        val reporter = CrashlyticsDiagnosticReporter(ApplicationProvider.getApplicationContext<Context>())

        reporter.recordNonFatal(
            category = "widget_refresh",
            message = "Safe fallback when FirebaseApp is absent",
            error = IllegalStateException("Simulated error"),
            attributes = mapOf("is_timeout" to "false"),
        )
    }

    private fun createTimeoutCancellationException(): TimeoutCancellationException {
        var caught: TimeoutCancellationException? = null
        runBlocking {
            try {
                withTimeout(0L) {
                    // Immediately times out with a real TimeoutCancellationException
                }
            } catch (e: TimeoutCancellationException) {
                caught = e
            }
        }
        return requireNotNull(caught)
    }
}
