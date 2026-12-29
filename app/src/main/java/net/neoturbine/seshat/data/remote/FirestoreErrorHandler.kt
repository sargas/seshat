package net.neoturbine.seshat.data.remote

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import net.neoturbine.seshat.domain.port.DiagnosticReporter

private const val TAG = "FirestoreError"
private const val DIAGNOSTIC_CATEGORY_FIRESTORE = "firestore"

/**
 * Logs concise, PII-free diagnostics for non-transient Firestore failures—and forwards them to
 * [diagnosticReporter] as non-fatal events—while skipping coroutine cancellations and transient
 * network errors (`UNAVAILABLE`, `DEADLINE_EXCEEDED`).
 */
fun logFirestoreFailure(
    path: String?,
    error: Throwable,
    diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
    logger: (String, String) -> Unit = { tag, msg -> Log.e(tag, msg) },
) {
    val firestoreError = findFirestoreException(error)
    if (firestoreError == null && error is CancellationException) return
    if (firestoreError != null && !isFatalFirestoreWriteCode(firestoreError.code.name)) return

    val rootError = firestoreError ?: error
    val code = firestoreError?.code?.name ?: rootError::class.simpleName ?: "UnknownError"
    val redactedPath =
        DiagnosticSanitizer.sanitizeNullableText(path)?.takeIf { it.isNotBlank() } ?: "<unknown>"
    val rawMessage = rootError.message ?: rootError.toString()
    val redactedMessage = DiagnosticSanitizer.sanitizeText(rawMessage)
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

fun findFirestoreException(error: Throwable): FirebaseFirestoreException? =
    generateSequence(error) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()
