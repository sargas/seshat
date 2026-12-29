package net.neoturbine.seshat.data.remote

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
class LogcatDiagnosticReporterTest {
    private data class RecordedLog(
        val tag: String,
        val message: String,
        val error: Throwable,
    )

    private class FakeLogcatBackend : LogcatBackend {
        val logs = mutableListOf<RecordedLog>()

        override fun error(
            tag: String,
            message: String,
            error: Throwable,
        ) {
            logs += RecordedLog(tag, message, error)
        }
    }

    @Before
    fun clearShadowLogs() {
        ShadowLog.clear()
    }

    @Test
    fun `recordNonFatal skips ordinary coroutine cancellation but logs timeout cancellation`() {
        val backend = FakeLogcatBackend()
        val reporter = LogcatDiagnosticReporter(backend = backend)

        reporter.recordNonFatal(
            category = "widget_refresh",
            message = "Cancelled",
            error = CancellationException("scope cancelled"),
            attributes = emptyMap(),
        )
        assertTrue("Expected ordinary CancellationException to be ignored", backend.logs.isEmpty())

        val timeoutError = createTimeoutCancellationException()
        reporter.recordNonFatal(
            category = "widget_refresh",
            message = "Timed out",
            error = timeoutError,
            attributes = mapOf("is_timeout" to "true"),
        )

        assertEquals(1, backend.logs.size)
        val recorded = backend.logs.single()
        assertEquals("SeshatDiagnostics", recorded.tag)
        assertEquals("[widget_refresh] Timed out (is_timeout=true)", recorded.message)
        assertSame(timeoutError, recorded.error)
    }

    @Test
    fun `recordNonFatal redacts user uids and emails across category message attributes and throwable chain`() {
        val backend = FakeLogcatBackend()
        val reporter = LogcatDiagnosticReporter(backend = backend)

        val rootCause =
            IllegalStateException("Denied for example@example.com on users/alice_uid_123/tasks/task-1")
        val outer = RuntimeException("Sync failed for users/alice_uid_123/journal_meta/state", rootCause)

        reporter.recordNonFatal(
            category = "users/alice_uid_123/firestore",
            message = "Failure for example@example.com at users/alice_uid_123/tasks/task-1",
            error = outer,
            attributes =
                linkedMapOf(
                    " " to "ignored",
                    "path" to "users/alice_uid_123/tasks/task-1",
                    "contact" to "example@example.com",
                    "unauth" to "users/unauthenticated/journal_meta/state",
                ),
        )

        assertEquals(1, backend.logs.size)
        val recorded = backend.logs.single()
        assertFalse(recorded.message.contains("alice_uid_123"))
        assertFalse(recorded.message.contains("example@example.com"))
        assertFalse(recorded.message.contains("ignored"))
        assertTrue(recorded.message.startsWith("[users/<redacted>/firestore] "))
        assertTrue(recorded.message.contains("users/<redacted>/tasks/task-1"))
        assertTrue(recorded.message.contains("<redacted-email>"))
        assertTrue(recorded.message.contains("unauth=users/unauthenticated/journal_meta/state"))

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
    fun `recordNonFatal preserves original throwable and omits parens when attributes are empty`() {
        val backend = FakeLogcatBackend()
        val reporter = LogcatDiagnosticReporter(backend = backend)

        val cleanError = IllegalStateException("Corrupt local cache")
        reporter.recordNonFatal(
            category = "firestore",
            message = "Cache error",
            error = cleanError,
            attributes = emptyMap(),
        )

        assertEquals(1, backend.logs.size)
        val recorded = backend.logs.single()
        assertEquals("SeshatDiagnostics", recorded.tag)
        assertEquals("[firestore] Cache error", recorded.message)
        assertSame(cleanError, recorded.error)
    }

    @Test
    fun `default constructor writes to android Log without throwing`() {
        val reporter = LogcatDiagnosticReporter()
        val error = IllegalStateException("Simulated debug error")

        reporter.recordNonFatal(
            category = "export",
            message = "Export write failed",
            error = error,
            attributes = mapOf("error_type" to "IllegalStateException"),
        )

        val logs = ShadowLog.getLogsForTag("SeshatDiagnostics")
        assertEquals(1, logs.size)
        val entry = logs.single()
        assertEquals(Log.ERROR, entry.type)
        assertEquals("[export] Export write failed (error_type=IllegalStateException)", entry.msg)
        assertSame(error, entry.throwable)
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
