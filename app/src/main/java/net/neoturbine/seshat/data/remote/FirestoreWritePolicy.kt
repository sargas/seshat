package net.neoturbine.seshat.data.remote

import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseException
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

internal const val ONLINE_WRITE_ACK_TIMEOUT_MS = 3_000L

/**
 * Tri-state existence result for `users/{uid}/journal_meta/state`.
 *
 * Separating [CONFIRMED_ABSENT] from [UNKNOWN] prevents offline cache misses or transient
 * exceptions from speculatively issuing `set(... createdAt)` against an existing server document
 * (which `firestore.rules` rejects with `PERMISSION_DENIED`).
 */
internal enum class MetaExistence {
    EXISTS,
    CONFIRMED_ABSENT,
    UNKNOWN,
}

internal sealed interface DocumentLookupResult<out T> {
    data class Found<T>(
        val value: T,
    ) : DocumentLookupResult<T>

    data object ConfirmedMissing : DocumentLookupResult<Nothing>

    data object CacheMissUnavailable : DocumentLookupResult<Nothing>
}

internal fun resolveMetaExistence(
    knownToExist: Boolean,
    isOffline: Boolean,
    lookupResult: DocumentLookupResult<Boolean>,
): MetaExistence {
    if (knownToExist) return MetaExistence.EXISTS
    return when (lookupResult) {
        is DocumentLookupResult.Found -> {
            if (lookupResult.value) {
                MetaExistence.EXISTS
            } else if (isOffline) {
                MetaExistence.UNKNOWN
            } else {
                MetaExistence.CONFIRMED_ABSENT
            }
        }

        DocumentLookupResult.ConfirmedMissing -> {
            if (isOffline) MetaExistence.UNKNOWN else MetaExistence.CONFIRMED_ABSENT
        }

        DocumentLookupResult.CacheMissUnavailable -> {
            MetaExistence.UNKNOWN
        }
    }
}

/**
 * Classifies whether a Firestore write failure should crash loudly (surfacing to Android Vitals)
 * vs. be handled quietly as a transient/recoverable network condition.
 *
 * - Quiet / recoverable: [CancellationException], [FirebaseFirestoreException.Code.UNAVAILABLE],
 *   [FirebaseFirestoreException.Code.DEADLINE_EXCEEDED].
 * - Loud crash (bug, rule mismatch, or local-storage failure): all other Firestore error codes
 *   and non-Firestore local exceptions.
 */
internal fun isFatalFirestoreWriteCode(codeName: String): Boolean =
    codeName != "UNAVAILABLE" && codeName != "DEADLINE_EXCEEDED"

internal fun isFatalFirestoreWriteFailure(error: Throwable): Boolean {
    val firestoreError = findFirestoreException(error)
    if (firestoreError != null) {
        return isFatalFirestoreWriteCode(firestoreError.code.name)
    }
    return error !is CancellationException
}

internal suspend fun lookupFirestoreDocument(
    docRef: DocumentReference,
    isOffline: Boolean,
): DocumentLookupResult<DocumentSnapshot> {
    val snapshot =
        if (isOffline) {
            try {
                docRef.get(Source.CACHE).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                    return DocumentLookupResult.CacheMissUnavailable
                }
                throw e
            }
        } else {
            docRef.get(Source.DEFAULT).await()
        }
    return if (snapshot.exists()) {
        DocumentLookupResult.Found(snapshot)
    } else {
        DocumentLookupResult.ConfirmedMissing
    }
}

internal suspend fun commitFirestoreWrite(
    task: Task<*>,
    isOffline: Boolean,
    operationType: OperationType,
    path: String,
    isSameSignedInUser: () -> Boolean,
    onFatalWriteError: (Throwable) -> Unit,
) {
    if (isOffline) {
        attachWriteFailureListener(task, operationType, path, isSameSignedInUser, onFatalWriteError)
        return
    }
    val acked =
        try {
            withTimeoutOrNull(ONLINE_WRITE_ACK_TIMEOUT_MS) {
                task.await()
                true
            } ?: false
        } catch (e: FirebaseException) {
            rethrowWriteFailure(e, operationType, path, isSameSignedInUser, onFatalWriteError)
        } catch (e: IllegalStateException) {
            rethrowWriteFailure(e, operationType, path, isSameSignedInUser, onFatalWriteError)
        }
    if (!acked) {
        attachWriteFailureListener(task, operationType, path, isSameSignedInUser, onFatalWriteError)
    }
}

private fun rethrowWriteFailure(
    error: Throwable,
    operationType: OperationType,
    path: String,
    isSameSignedInUser: () -> Boolean,
    onFatalWriteError: (Throwable) -> Unit,
): Nothing {
    if (isSameSignedInUser() && isFatalFirestoreWriteFailure(error)) {
        handleFirestoreError(error, operationType, path)
        onFatalWriteError(error)
    }
    throw error
}

private fun attachWriteFailureListener(
    task: Task<*>,
    operationType: OperationType,
    path: String,
    isSameSignedInUser: () -> Boolean,
    onFatalWriteError: (Throwable) -> Unit,
) {
    task.addOnFailureListener { error ->
        handleFirestoreError(error, operationType, path)
        if (isSameSignedInUser() && isFatalFirestoreWriteFailure(error)) {
            onFatalWriteError(error)
        }
    }
}

internal fun crashOnMainLooper(error: Throwable) {
    Handler(Looper.getMainLooper()).post {
        throw IllegalStateException("Unrecoverable Firestore write failure", error)
    }
}
