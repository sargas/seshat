package net.neoturbine.seshat.data.remote

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val USER_PATH_SEGMENT_REGEX = Regex("""\busers/([^/\s]+)""")
private const val UNAUTHENTICATED_SEGMENT = "unauthenticated"
private const val REDACTED_USER_PATH = "users/<redacted>"

/**
 * Logs structured, PII-free JSON diagnostics for every Firestore failure so security rules and
 * permission mismatches are immediately diagnosable without crashing the app or leaking user
 * identifiers (`uid`, `email`) to Logcat.
 */
fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?,
): String =
    handleFirestoreErrorInternal(
        exception = exception,
        operationType = operationType,
        path = path,
    )

internal fun handleFirestoreErrorInternal(
    exception: Throwable,
    operationType: OperationType,
    path: String?,
    errorCodeOverride: String? = null,
    logger: (String, String) -> Unit = { tag, msg -> Log.e(tag, msg) },
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError =
        causes.firstOrNull { it is FirebaseFirestoreException }
            ?: causes.firstOrNull { it !is CancellationException }
            ?: exception

    val currentUser =
        try {
            FirebaseAuth.getInstance().currentUser
        } catch (_: Exception) {
            null
        }

    val providerIds =
        currentUser
            ?.providerData
            ?.map { provider -> provider.providerId }
            .orEmpty()

    val jsonString =
        buildFirestoreErrorJson(
            rootError = rootError,
            operationType = operationType,
            path = path,
            isSignedIn = currentUser != null,
            emailVerified = currentUser?.isEmailVerified,
            providerIds = providerIds,
            errorCodeOverride = errorCodeOverride,
        )
    logger("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

internal fun buildFirestoreErrorJson(
    rootError: Throwable,
    operationType: OperationType,
    path: String?,
    isSignedIn: Boolean,
    emailVerified: Boolean?,
    providerIds: List<String>,
    errorCodeOverride: String? = null,
): String {
    val authInfoJson =
        buildJsonObject {
            put("isSignedIn", isSignedIn)
            if (emailVerified != null) {
                put("emailVerified", emailVerified)
            }
            put(
                "providerIds",
                buildJsonArray {
                    providerIds.forEach { add(it) }
                },
            )
        }

    val errorInfoJson =
        buildJsonObject {
            val rawError = rootError.message ?: rootError.toString()
            put("error", redactFirestorePath(rawError) ?: rawError)
            val errorCode = errorCodeOverride ?: (rootError as? FirebaseFirestoreException)?.code?.name
            if (errorCode != null) {
                put("errorCode", errorCode)
            }
            put("operationType", operationType.value)
            val redactedPath = redactFirestorePath(path)
            if (redactedPath != null) {
                put("path", redactedPath)
            }
            put("authInfo", authInfoJson)
        }

    return errorInfoJson.toString()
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
