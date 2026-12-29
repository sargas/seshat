package net.neoturbine.seshat.data.remote

import java.util.Collections
import java.util.IdentityHashMap

private val USER_PATH_SEGMENT_REGEX = Regex("""\busers/([^/\s]+)""")
private const val UNAUTHENTICATED_SEGMENT = "unauthenticated"
private const val REDACTED_USER_PATH = "users/<redacted>"
private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
private const val REDACTED_EMAIL = "<redacted-email>"

/**
 * Redacted wrapper used when an exception's message, cause chain, or suppressed exceptions contain
 * sensitive segments (such as a raw Firestore user UID or email address), preserving the original
 * stack trace for Crashlytics grouping without leaking PII.
 */
internal class RedactedDiagnosticException(
    message: String,
    originalStackTrace: Array<StackTraceElement>,
) : Exception(message) {
    init {
        stackTrace = originalStackTrace
    }
}

/**
 * Centralizes PII redaction across Logcat and Crashlytics diagnostics.
 */
internal object DiagnosticSanitizer {
    /**
     * Redacts `users/<uid>` segments (preserving `users/unauthenticated`) and email addresses.
     */
    fun sanitizeText(text: String): String {
        val pathRedacted =
            USER_PATH_SEGMENT_REGEX.replace(text) { match ->
                val uidSegment = match.groupValues[1]
                if (uidSegment == UNAUTHENTICATED_SEGMENT) match.value else REDACTED_USER_PATH
            }
        return EMAIL_REGEX.replace(pathRedacted, REDACTED_EMAIL)
    }

    /**
     * Returns [text] unchanged when null or blank; otherwise returns [sanitizeText] output.
     */
    fun sanitizeNullableText(text: String?): String? {
        if (text.isNullOrBlank()) return text
        return sanitizeText(text)
    }

    /**
     * Walks the `cause` and `suppressed` exception graph (guarding against cycles) and wraps the
     * throwable in [RedactedDiagnosticException] when any message contains redactable PII.
     */
    fun sanitizeThrowable(error: Throwable): Throwable {
        val chain = collectThrowableGraph(error)
        val requiresRedaction =
            chain.any { throwable ->
                val rawMessage = throwable.message ?: return@any false
                sanitizeText(rawMessage) != rawMessage
            }
        if (!requiresRedaction) return error

        val summary =
            chain.joinToString(separator = " -> ") { throwable ->
                val name = throwable::class.java.simpleName.ifBlank { "Throwable" }
                val redactedMessage = throwable.message?.let(::sanitizeText)
                if (redactedMessage.isNullOrBlank()) name else "$name: $redactedMessage"
            }
        return RedactedDiagnosticException(
            message = summary,
            originalStackTrace = error.stackTrace,
        )
    }

    private fun collectThrowableGraph(error: Throwable): List<Throwable> {
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        val collected = mutableListOf<Throwable>()
        val pending = ArrayDeque<Throwable>()
        pending.addFirst(error)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            if (!visited.add(current)) continue
            collected += current
            val suppressed = current.suppressed
            for (index in suppressed.lastIndex downTo 0) {
                pending.addFirst(suppressed[index])
            }
            current.cause?.let(pending::addFirst)
        }
        return collected
    }
}
