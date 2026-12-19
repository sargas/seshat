package net.neoturbine.seshat.data.remote

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.CustomKeysAndValues
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.crashlytics.crashlytics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import net.neoturbine.seshat.domain.port.DiagnosticReporter

private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
private const val REDACTED_EMAIL = "<redacted-email>"
private const val KEY_CATEGORY = "diagnostic_category"
private const val MAX_ATTRIBUTE_LENGTH = 256

internal fun interface CrashlyticsEventSink {
    fun record(
        logMessage: String,
        error: Throwable,
        attributes: Map<String, String>,
    )
}

/**
 * Redacted wrapper used when an exception's message or cause chain contains sensitive segments
 * (such as a raw Firestore user UID or email address), preserving the original stack trace for
 * Crashlytics grouping without leaking PII.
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
 * Firebase Crashlytics adapter for [DiagnosticReporter].
 *
 * Enforces PII redaction across messages, custom keys, and exception chains, skips ordinary
 * coroutine cancellations, and safely no-ops when [FirebaseApp] is not initialized (such as
 * in local unit tests or debug runs without `google-services.json`).
 */
class CrashlyticsDiagnosticReporter internal constructor(
    private val sink: CrashlyticsEventSink,
) : DiagnosticReporter {
    constructor(context: Context) : this(FirebaseCrashlyticsSink(context.applicationContext))

    override fun recordNonFatal(
        category: String,
        message: String,
        error: Throwable,
        attributes: Map<String, String>,
    ) {
        if (error is CancellationException && error !is TimeoutCancellationException) return

        val sanitizedCategory = sanitizeDiagnosticText(category).take(MAX_ATTRIBUTE_LENGTH)
        val sanitizedMessage = sanitizeDiagnosticText(message)
        val sanitizedAttributes =
            buildMap {
                put(KEY_CATEGORY, sanitizedCategory)
                attributes.forEach { (key, value) ->
                    if (key != KEY_CATEGORY && key.isNotBlank()) {
                        put(key, sanitizeDiagnosticText(value).take(MAX_ATTRIBUTE_LENGTH))
                    }
                }
            }
        val sanitizedError = sanitizeThrowable(error)
        sink.record(
            logMessage = "[$sanitizedCategory] $sanitizedMessage",
            error = sanitizedError,
            attributes = sanitizedAttributes,
        )
    }

    private class FirebaseCrashlyticsSink(
        private val appContext: Context,
    ) : CrashlyticsEventSink {
        override fun record(
            logMessage: String,
            error: Throwable,
            attributes: Map<String, String>,
        ) {
            val crashlytics = resolveCrashlytics() ?: return
            val keysBuilder = CustomKeysAndValues.Builder()
            attributes.forEach { (key, value) ->
                keysBuilder.putString(key, value)
            }
            crashlytics.log(logMessage)
            crashlytics.recordException(error, keysBuilder.build())
        }

        private fun resolveCrashlytics(): FirebaseCrashlytics? {
            if (FirebaseApp.getApps(appContext).isEmpty()) return null
            return runCatching { Firebase.crashlytics }.getOrNull()
        }
    }
}

internal fun sanitizeDiagnosticText(text: String): String {
    val pathRedacted = redactFirestorePath(text) ?: text
    return EMAIL_REGEX.replace(pathRedacted, REDACTED_EMAIL)
}

internal fun sanitizeThrowable(error: Throwable): Throwable {
    val chain = generateSequence(error) { it.cause }.toList()
    val requiresRedaction =
        chain.any { throwable ->
            val rawMessage = throwable.message ?: return@any false
            sanitizeDiagnosticText(rawMessage) != rawMessage
        }
    if (!requiresRedaction) return error

    val summary =
        chain.joinToString(separator = " -> ") { throwable ->
            val name = throwable::class.java.simpleName.ifBlank { "Throwable" }
            val redactedMessage = throwable.message?.let(::sanitizeDiagnosticText)
            if (redactedMessage.isNullOrBlank()) name else "$name: $redactedMessage"
        }
    return RedactedDiagnosticException(
        message = summary,
        originalStackTrace = error.stackTrace,
    )
}
