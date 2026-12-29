package net.neoturbine.seshat.data.remote

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import net.neoturbine.seshat.domain.port.DiagnosticReporter

private const val LOG_TAG = "SeshatDiagnostics"

internal fun interface LogcatBackend {
    fun error(
        tag: String,
        message: String,
        error: Throwable,
    )
}

/**
 * Debug-only Logcat adapter for [DiagnosticReporter].
 *
 * Enforces PII redaction across categories, messages, attributes, and throwable chains via
 * [DiagnosticSanitizer], skips ordinary coroutine cancellations (preserving timeouts), and writes
 * non-fatal diagnostics to Logcat. Production wiring installs this adapter only when
 * `BuildConfig.DEBUG` is true so release builds emit no Logcat output.
 */
class LogcatDiagnosticReporter internal constructor(
    private val backend: LogcatBackend,
) : DiagnosticReporter {
    constructor() : this(
        backend =
            LogcatBackend { tag, message, error ->
                Log.e(tag, message, error)
            },
    )

    override fun recordNonFatal(
        category: String,
        message: String,
        error: Throwable,
        attributes: Map<String, String>,
    ) {
        if (error is CancellationException && error !is TimeoutCancellationException) return

        val sanitizedCategory = DiagnosticSanitizer.sanitizeText(category)
        val sanitizedMessage = DiagnosticSanitizer.sanitizeText(message)
        val sanitizedAttributes =
            attributes.entries
                .filter { (key, _) -> key.isNotBlank() }
                .map { (key, value) ->
                    "${DiagnosticSanitizer.sanitizeText(key)}=${DiagnosticSanitizer.sanitizeText(value)}"
                }
        val formattedMessage =
            if (sanitizedAttributes.isEmpty()) {
                "[$sanitizedCategory] $sanitizedMessage"
            } else {
                "[$sanitizedCategory] $sanitizedMessage (${sanitizedAttributes.joinToString(", ")})"
            }
        val sanitizedError = DiagnosticSanitizer.sanitizeThrowable(error)
        backend.error(
            tag = LOG_TAG,
            message = formattedMessage,
            error = sanitizedError,
        )
    }
}
