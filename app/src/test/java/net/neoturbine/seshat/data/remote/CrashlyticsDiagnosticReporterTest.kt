package net.neoturbine.seshat.data.remote

import android.content.Context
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
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class CrashlyticsDiagnosticReporterTest {
    private data class RecordedEvent(
        val logMessage: String,
        val error: Throwable,
        val attributes: Map<String, String>,
    )

    private class FakeCrashlyticsBackend : CrashlyticsBackend {
        val operations = mutableListOf<String>()
        val events = mutableListOf<RecordedEvent>()
        var onDeleteUnsentReports: (() -> Unit)? = null

        override fun setCollectionEnabled(enabled: Boolean) {
            operations += "setCollectionEnabled($enabled)"
        }

        override fun deleteUnsentReports() {
            operations += "deleteUnsentReports()"
            onDeleteUnsentReports?.invoke()
        }

        override fun record(
            logMessage: String,
            error: Throwable,
            attributes: Map<String, String>,
        ) {
            events += RecordedEvent(logMessage, error, attributes)
        }
    }

    @Test
    fun `recordNonFatal no-ops until collection is enabled`() {
        val backend = FakeCrashlyticsBackend()
        val reporter = CrashlyticsDiagnosticReporter(backend = backend, allowCollection = true)

        reporter.recordNonFatal(
            category = "firestore",
            message = "Dropped while opted out",
            error = IllegalStateException("Should not be recorded"),
            attributes = emptyMap(),
        )
        assertTrue(backend.events.isEmpty())

        reporter.onUserConsentChanged(true)
        reporter.recordNonFatal(
            category = "firestore",
            message = "Recorded after opt-in",
            error = IllegalStateException("Recorded"),
            attributes = emptyMap(),
        )
        assertEquals(1, backend.events.size)

        reporter.onUserConsentChanged(false)
        reporter.recordNonFatal(
            category = "firestore",
            message = "Dropped after opt-out",
            error = IllegalStateException("Dropped"),
            attributes = emptyMap(),
        )
        assertEquals(1, backend.events.size)
    }

    @Test
    fun `opt-in clears pre-consent reports while startup restore keeps opted-in reports`() {
        val backend = FakeCrashlyticsBackend()
        val reporter = CrashlyticsDiagnosticReporter(backend = backend, allowCollection = true)

        // Startup restore when opted out disables collection and deletes any unsent reports
        reporter.applyPersistedConsent(false)
        assertEquals(
            listOf("setCollectionEnabled(false)", "deleteUnsentReports()"),
            backend.operations,
        )

        // Explicit user opt-in purges pre-consent local reports BEFORE enabling collection
        backend.operations.clear()
        reporter.onUserConsentChanged(true)
        assertEquals(
            listOf("deleteUnsentReports()", "setCollectionEnabled(true)"),
            backend.operations,
        )

        // Repeated opt-in while already enabled does not wipe opted-in reports
        backend.operations.clear()
        reporter.onUserConsentChanged(true)
        assertEquals(listOf("setCollectionEnabled(true)"), backend.operations)

        // Explicit user opt-out disables collection and deletes unsent reports
        backend.operations.clear()
        reporter.onUserConsentChanged(false)
        assertEquals(
            listOf("setCollectionEnabled(false)", "deleteUnsentReports()"),
            backend.operations,
        )

        // Startup restore for an already-opted-in user enables collection without deleting prior reports
        backend.operations.clear()
        reporter.applyPersistedConsent(true)
        assertEquals(listOf("setCollectionEnabled(true)"), backend.operations)
    }

    @Test
    fun `recordNonFatal during opt-in purge is dropped until collection is enabled`() {
        val backend = FakeCrashlyticsBackend()
        val reporter = CrashlyticsDiagnosticReporter(backend = backend, allowCollection = true)
        backend.onDeleteUnsentReports = {
            reporter.recordNonFatal(
                category = "firestore",
                message = "In-flight during purge",
                error = IllegalStateException("Should be dropped before purge completes"),
                attributes = emptyMap(),
            )
        }

        reporter.onUserConsentChanged(true)
        assertEquals(
            listOf("deleteUnsentReports()", "setCollectionEnabled(true)"),
            backend.operations,
        )
        assertTrue(backend.events.isEmpty())

        backend.onDeleteUnsentReports = null
        reporter.recordNonFatal(
            category = "firestore",
            message = "After opt-in completes",
            error = IllegalStateException("Recorded after enable"),
            attributes = emptyMap(),
        )
        assertEquals(1, backend.events.size)
    }

    @Test
    fun `disallowed build keeps collection disabled and drops reports even when user opts in`() {
        val backend = FakeCrashlyticsBackend()
        val reporter = CrashlyticsDiagnosticReporter(backend = backend, allowCollection = false)

        reporter.applyPersistedConsent(true)
        reporter.onUserConsentChanged(true)
        reporter.recordNonFatal(
            category = "auth",
            message = "Should remain suppressed in debug builds",
            error = IllegalStateException("Debug error"),
            attributes = emptyMap(),
        )

        assertEquals(
            listOf(
                "setCollectionEnabled(false)",
                "deleteUnsentReports()",
                "setCollectionEnabled(false)",
                "deleteUnsentReports()",
            ),
            backend.operations,
        )
        assertTrue(backend.events.isEmpty())
    }

    @Test
    fun `recordNonFatal skips ordinary coroutine cancellation but records timeout cancellation`() {
        val backend = FakeCrashlyticsBackend()
        val reporter =
            CrashlyticsDiagnosticReporter(
                backend = backend,
                allowCollection = true,
                initiallyEnabled = true,
            )

        reporter.recordNonFatal(
            category = "widget_refresh",
            message = "Cancelled",
            error = CancellationException("scope cancelled"),
            attributes = emptyMap(),
        )
        assertTrue("Expected ordinary CancellationException to be ignored", backend.events.isEmpty())

        val timeoutError = createTimeoutCancellationException()
        reporter.recordNonFatal(
            category = "widget_refresh",
            message = "Timed out",
            error = timeoutError,
            attributes = mapOf("is_timeout" to "true"),
        )
        assertEquals(1, backend.events.size)
        assertSame(timeoutError, backend.events.single().error)
        assertEquals("widget_refresh", backend.events.single().attributes["diagnostic_category"])
        assertEquals("true", backend.events.single().attributes["is_timeout"])
    }

    @Test
    fun `recordNonFatal redacts user uids and emails across message attributes and throwable chain`() {
        val backend = FakeCrashlyticsBackend()
        val reporter =
            CrashlyticsDiagnosticReporter(
                backend = backend,
                allowCollection = true,
                initiallyEnabled = true,
            )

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

        assertEquals(1, backend.events.size)
        val recorded = backend.events.single()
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
        val backend = FakeCrashlyticsBackend()
        val reporter =
            CrashlyticsDiagnosticReporter(
                backend = backend,
                allowCollection = true,
                initiallyEnabled = true,
            )

        val cleanError = IllegalStateException("Corrupt local cache")
        reporter.recordNonFatal(
            category = "firestore",
            message = "Cache error",
            error = cleanError,
            attributes = emptyMap(),
        )

        assertEquals(1, backend.events.size)
        assertSame(cleanError, backend.events.single().error)
        assertEquals("[firestore] Cache error", backend.events.single().logMessage)
    }

    @Test
    fun `context backed reporter safely no ops when firebase app is uninitialized`() {
        val context = mock(Context::class.java).also { `when`(it.applicationContext).thenReturn(it) }
        val reporter = CrashlyticsDiagnosticReporter(context, allowCollection = true)

        reporter.applyPersistedConsent(false)
        reporter.onUserConsentChanged(true)
        reporter.recordNonFatal(
            category = "widget_refresh",
            message = "Safe fallback when FirebaseApp is absent",
            error = IllegalStateException("Simulated error"),
            attributes = mapOf("is_timeout" to "false"),
        )
        reporter.onUserConsentChanged(false)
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
