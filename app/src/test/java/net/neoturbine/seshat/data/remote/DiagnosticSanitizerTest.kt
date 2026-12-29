package net.neoturbine.seshat.data.remote

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticSanitizerTest {
    @Test
    fun `sanitizeText redacts user UIDs and emails while preserving unauthenticated sentinel`() {
        val raw =
            "Denied for example@example.com on users/alice_uid_123/tasks/t-1 " +
                "and users/unauthenticated/journal_meta/state (backup bob@example.org)"
        val sanitized = DiagnosticSanitizer.sanitizeText(raw)

        assertFalse(sanitized.contains("alice_uid_123"))
        assertFalse(sanitized.contains("example@example.com"))
        assertFalse(sanitized.contains("bob@example.org"))
        assertEquals(
            "Denied for <redacted-email> on users/<redacted>/tasks/t-1 " +
                "and users/unauthenticated/journal_meta/state (backup <redacted-email>)",
            sanitized,
        )
    }

    @Test
    fun `sanitizeNullableText preserves null empty blank and clean paths`() {
        assertNull(DiagnosticSanitizer.sanitizeNullableText(null))
        assertEquals("", DiagnosticSanitizer.sanitizeNullableText(""))
        assertEquals("   ", DiagnosticSanitizer.sanitizeNullableText("   "))
        assertEquals("system/health", DiagnosticSanitizer.sanitizeNullableText("system/health"))
        assertEquals(
            "users/<redacted>/tasks/task-123",
            DiagnosticSanitizer.sanitizeNullableText("users/alice_uid_123/tasks/task-123"),
        )
    }

    @Test
    fun `sanitizeThrowable preserves clean errors and wraps sensitive cause chains with original stack trace`() {
        val clean = IllegalStateException("Corrupt local cache")
        assertSame(clean, DiagnosticSanitizer.sanitizeThrowable(clean))

        val cause = IllegalStateException("Denied for example@example.com on users/alice_uid_123/tasks/t-1")
        val outer = RuntimeException("Sync failed", cause)
        val sanitized = DiagnosticSanitizer.sanitizeThrowable(outer)

        assertTrue(sanitized is RedactedDiagnosticException)
        assertEquals(
            "RuntimeException: Sync failed -> IllegalStateException: Denied for <redacted-email> on users/<redacted>/tasks/t-1",
            sanitized.message,
        )
        assertArrayEquals(outer.stackTrace, sanitized.stackTrace)
    }

    @Test
    fun `sanitizeThrowable stops on cyclic cause chains`() {
        val first = IllegalStateException("Failure for example@example.com")
        val second = RuntimeException("Wrapper", first)
        first.initCause(second)

        val sanitized = DiagnosticSanitizer.sanitizeThrowable(second)

        assertTrue(sanitized is RedactedDiagnosticException)
        assertEquals(
            "RuntimeException: Wrapper -> IllegalStateException: Failure for <redacted-email>",
            sanitized.message,
        )
    }

    @Test
    fun `sanitizeThrowable redacts suppressed exceptions and preserves clean cyclic chains`() {
        val primary = RuntimeException("Sync failed")
        primary.addSuppressed(
            IllegalStateException("Denied for example@example.com on users/alice_uid_123/tasks/t-1"),
        )

        val sanitized = DiagnosticSanitizer.sanitizeThrowable(primary)

        assertTrue(sanitized is RedactedDiagnosticException)
        assertEquals(
            "RuntimeException: Sync failed -> IllegalStateException: Denied for <redacted-email> on users/<redacted>/tasks/t-1",
            sanitized.message,
        )
        assertArrayEquals(primary.stackTrace, sanitized.stackTrace)

        val cleanFirst = IllegalStateException("Clean inner")
        val cleanSecond = RuntimeException("Clean outer", cleanFirst)
        cleanFirst.initCause(cleanSecond)

        assertSame(cleanSecond, DiagnosticSanitizer.sanitizeThrowable(cleanSecond))
    }
}
