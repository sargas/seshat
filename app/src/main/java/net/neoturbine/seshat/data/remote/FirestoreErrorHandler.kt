package net.neoturbine.seshat.data.remote

import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import net.neoturbine.seshat.domain.port.DiagnosticReporter

private const val DIAGNOSTIC_CATEGORY_FIRESTORE = "firestore"

internal const val ONLINE_WRITE_ACK_TIMEOUT_MS = 3_000L

/**
 * Classifies whether a Firestore error code represents a fatal bug/rule-mismatch (surfacing loudly
 * to Android Vitals) versus a transient/recoverable network condition.
 *
 * - Quiet / recoverable: [FirebaseFirestoreException.Code.UNAVAILABLE],
 *   [FirebaseFirestoreException.Code.DEADLINE_EXCEEDED], and (when [ignoreNotFound] is true)
 *   [FirebaseFirestoreException.Code.NOT_FOUND].
 * - Fatal: all other Firestore error codes.
 */
internal fun isFatalFirestoreWriteCode(
    code: FirebaseFirestoreException.Code,
    ignoreNotFound: Boolean = false,
): Boolean =
    when (code) {
        FirebaseFirestoreException.Code.UNAVAILABLE,
        FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
        -> false

        FirebaseFirestoreException.Code.NOT_FOUND -> !ignoreNotFound

        else -> true
    }

/**
 * Classifies whether a Firestore write failure should crash loudly versus be handled quietly as a
 * transient/recoverable network condition or coroutine cancellation.
 */
internal fun isFatalFirestoreWriteFailure(
    error: Throwable,
    ignoreNotFound: Boolean = false,
): Boolean {
    val firestoreError = findFirestoreException(error)
    if (firestoreError != null) {
        return isFatalFirestoreWriteCode(firestoreError.code, ignoreNotFound = ignoreNotFound)
    }
    return error !is CancellationException
}

/**
 * Reports concise, PII-free diagnostics for non-transient Firestore failures to
 * [diagnosticReporter] as non-fatal events while skipping coroutine cancellations and transient
 * network errors (`UNAVAILABLE`, `DEADLINE_EXCEEDED`).
 */
fun logFirestoreFailure(
    path: String?,
    error: Throwable,
    diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
) {
    val firestoreError = findFirestoreException(error)
    if (firestoreError == null && error is CancellationException) return
    if (firestoreError != null && !isFatalFirestoreWriteCode(firestoreError.code)) return

    val rootError = firestoreError ?: error
    val code = firestoreError?.code?.name ?: rootError::class.simpleName ?: "UnknownError"
    val redactedPath =
        DiagnosticSanitizer.sanitizeNullableText(path)?.takeIf { it.isNotBlank() } ?: "<unknown>"
    val rawMessage = rootError.message ?: rootError.toString()
    val redactedMessage = DiagnosticSanitizer.sanitizeText(rawMessage)
    val formattedMessage = "Firestore failure [$code] at $redactedPath: $redactedMessage"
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

/**
 * Commits a Firestore write [task] under Seshat's offline/online failure policy.
 *
 * - Offline or timed-out writes return immediately and attach an asynchronous failure listener
 *   that logs once via [logFirestoreFailure] and triggers [onFatalWriteError] on fatal failures.
 * - Online synchronous failures trigger [onFatalWriteError] (when fatal for the active user) and
 *   rethrow without logging so the caller's error boundary records diagnostics exactly once.
 */
internal suspend fun commitFirestoreWrite(
    task: Task<*>,
    isOffline: Boolean,
    path: String,
    isSameSignedInUser: () -> Boolean,
    onFatalWriteError: (Throwable) -> Unit,
    ignoreNotFound: Boolean = false,
    diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
) {
    val acked =
        if (isOffline) {
            false
        } else {
            runCatching {
                withTimeoutOrNull(ONLINE_WRITE_ACK_TIMEOUT_MS) {
                    task.await()
                    true
                } ?: false
            }.getOrElse { error ->
                if (error is Exception &&
                    isSameSignedInUser() &&
                    isFatalFirestoreWriteFailure(error, ignoreNotFound = ignoreNotFound)
                ) {
                    onFatalWriteError(error)
                }
                throw error
            }
        }
    if (!acked) {
        task.addOnFailureListener { error ->
            if (isSameSignedInUser() && isFatalFirestoreWriteFailure(error, ignoreNotFound = ignoreNotFound)) {
                logFirestoreFailure(path, error, diagnosticReporter)
                onFatalWriteError(error)
            }
        }
    }
}

internal fun crashOnMainLooper(error: Throwable) {
    Handler(Looper.getMainLooper()).post {
        throw IllegalStateException("Unrecoverable Firestore write failure", error)
    }
}
