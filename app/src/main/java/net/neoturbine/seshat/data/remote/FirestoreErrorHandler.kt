package net.neoturbine.seshat.data.remote

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import net.neoturbine.seshat.domain.port.DiagnosticReporter

private const val TAG = "FirestoreError"
private const val DIAGNOSTIC_CATEGORY_FIRESTORE = "firestore"
private val USER_PATH_SEGMENT_REGEX = Regex("""\busers/([^/\s]+)""")
private const val UNAUTHENTICATED_SEGMENT = "unauthenticated"
private const val REDACTED_USER_PATH = "users/<redacted>"

/**
 * Logs concise, PII-free diagnostics for non-transient Firestore failures—and forwards them to
 * [diagnosticReporter] as non-fatal events—while skipping coroutine cancellations and transient
 * network errors (`UNAVAILABLE`, `DEADLINE_EXCEEDED`).
 */
fun logFirestoreFailure(
    path: String?,
    error: Throwable,
    diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
) {
    logFirestoreFailureInternal(
        path = path,
        error = error,
        diagnosticReporter = diagnosticReporter,
    )
}

internal fun logFirestoreFailureInternal(
    path: String?,
    error: Throwable,
    logger: (String, String) -> Unit = { tag, msg -> Log.e(tag, msg) },
    diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
) {
    val firestoreError = findFirestoreException(error)
    if (firestoreError == null && error is CancellationException) return
    if (firestoreError != null && !isFatalFirestoreWriteCode(firestoreError.code.name)) return

    val rootError = firestoreError ?: error
    val code = firestoreError?.code?.name ?: rootError::class.simpleName ?: "UnknownError"
    val redactedPath = redactFirestorePath(path)?.takeIf { it.isNotBlank() } ?: "<unknown>"
    val rawMessage = rootError.message ?: rootError.toString()
    val redactedMessage = redactFirestorePath(rawMessage) ?: rawMessage
    val formattedMessage = "Firestore failure [$code] at $redactedPath: $redactedMessage"
    logger(TAG, formattedMessage)
    diagnosticReporter.recordNonFatal(
        category = DIAGNOSTIC_CATEGORY_FIRESTORE,
        message = formattedMessage,
        error = rootError,
        attributes =
            mapOf(
                "firestore_code" to code,
                "firestore_path" to redactedPath,
            ),
    )
}

internal fun redactFirestorePath(path: String?): String? {
    if (path.isNullOrBlank()) return path
    return USER_PATH_SEGMENT_REGEX.replace(path) { match ->
        val uidSegment = match.groupValues[1]
        if (uidSegment == UNAUTHENTICATED_SEGMENT) match.value else REDACTED_USER_PATH
    }
}

fun findFirestoreException(error: Throwable): FirebaseFirestoreException? =
    generateSequence(error) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()
