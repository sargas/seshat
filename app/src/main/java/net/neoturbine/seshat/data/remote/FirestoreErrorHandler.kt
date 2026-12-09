package net.neoturbine.seshat.data.remote

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException

private const val TAG = "FirestoreError"
private val USER_PATH_SEGMENT_REGEX = Regex("""\busers/([^/\s]+)""")
private const val UNAUTHENTICATED_SEGMENT = "unauthenticated"
private const val REDACTED_USER_PATH = "users/<redacted>"

/**
 * Logs concise, PII-free diagnostics for non-transient Firestore failures while skipping
 * coroutine cancellations and transient network errors (`UNAVAILABLE`, `DEADLINE_EXCEEDED`).
 */
fun logFirestoreFailure(
    path: String?,
    error: Throwable,
) {
    logFirestoreFailureInternal(path = path, error = error)
}

internal fun logFirestoreFailureInternal(
    path: String?,
    error: Throwable,
    logger: (String, String) -> Unit = { tag, msg -> Log.e(tag, msg) },
) {
    val firestoreError = findFirestoreException(error)
    if (firestoreError == null && error is CancellationException) return
    if (firestoreError != null && !isFatalFirestoreWriteCode(firestoreError.code.name)) return

    val rootError = firestoreError ?: error
    val code = firestoreError?.code?.name ?: rootError::class.simpleName ?: "UnknownError"
    val redactedPath = redactFirestorePath(path)?.takeIf { it.isNotBlank() } ?: "<unknown>"
    val rawMessage = rootError.message ?: rootError.toString()
    val redactedMessage = redactFirestorePath(rawMessage) ?: rawMessage
    logger(TAG, "Firestore failure [$code] at $redactedPath: $redactedMessage")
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
