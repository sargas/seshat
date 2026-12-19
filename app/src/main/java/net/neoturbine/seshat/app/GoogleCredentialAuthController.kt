package net.neoturbine.seshat.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.Resources
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialOption
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.BuildConfig
import net.neoturbine.seshat.R
import net.neoturbine.seshat.data.repository.SilentSignInSuppressionStore
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.domain.port.TaskRepository

/**
 * Handles Google Sign-In via Jetpack Credential Manager exclusively (one credential option
 * per [GetCredentialRequest] for Android API 36 bottom-sheet responsiveness) and bridges
 * Google ID tokens into Firebase Authentication.
 */
open class GoogleCredentialAuthController(
    private val diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
) {
    /**
     * Silent auto sign-in on startup for returning users who already authorized this app.
     */
    open suspend fun attemptAutoSignIn(
        context: Context,
        suppressionStore: SilentSignInSuppressionStore,
    ): Boolean {
        if (Firebase.auth.currentUser != null) return true
        if (suppressionStore.isSilentSignInSuppressed()) return false
        val clientId = resolveWebClientId(context) ?: return false

        val googleIdOption =
            GetGoogleIdOption
                .Builder()
                .setFilterByAuthorizedAccounts(true)
                .setServerClientId(clientId)
                .setAutoSelectEnabled(true)
                .build()

        return try {
            val authCredential = fetchGoogleAuthCredential(context, googleIdOption) ?: return false
            Firebase.auth.signInWithCredential(authCredential).await()
            true
        } catch (_: NoCredentialException) {
            false
        } catch (_: GetCredentialException) {
            false
        } catch (_: GoogleIdTokenParsingException) {
            false
        } catch (_: FirebaseException) {
            false
        }
    }

    /**
     * Interactive "Continue with Google" flow triggered by an explicit user tap.
     */
    open suspend fun signInInteractively(
        activity: Activity,
        suppressionStore: SilentSignInSuppressionStore,
        onSuccess: () -> Unit,
        onCancelled: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val clientId = resolveWebClientId(activity)
        if (clientId == null) {
            onError(activity.getString(R.string.auth_error_missing_config))
            return
        }

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()

        try {
            val authCredential = fetchGoogleAuthCredential(activity, signInOption)
            if (authCredential != null) {
                Firebase.auth.signInWithCredential(authCredential).await()
                suppressionStore.setSilentSignInSuppressed(false)
                onSuccess()
            } else {
                onError(activity.getString(R.string.auth_error_generic))
            }
        } catch (e: GetCredentialCancellationException) {
            logWarn("Google Sign-In flow cancelled or dismissed", e)
            onCancelled()
        } catch (e: NoCredentialException) {
            logWarn("No Google credentials available on device", e)
            onError(activity.getString(R.string.auth_error_generic))
        } catch (e: GetCredentialException) {
            logError("Credential Manager sign-in failed", e)
            onError(activity.getString(R.string.auth_error_generic))
        } catch (e: GoogleIdTokenParsingException) {
            logError("Google ID token parsing failed", e)
            onError(activity.getString(R.string.auth_error_generic))
        } catch (e: FirebaseException) {
            logError("Firebase sign-in with Google credential failed", e)
            onError(activity.getString(R.string.auth_error_generic))
        }
    }

    /**
     * Clears Credential Manager state and signs out of Firebase Auth inside [NonCancellable]
     * so UI teardown cannot cancel sign-out cleanup or leave orphaned listeners.
     */
    open suspend fun signOut(
        context: Context,
        suppressionStore: SilentSignInSuppressionStore,
    ) {
        val appContext = context.applicationContext
        withContext(NonCancellable) {
            clearCredentialStateSafe(appContext, suppressionStore)
            Firebase.auth.signOut()
        }
    }

    /**
     * Re-authenticates the signed-in user with Google via Credential Manager, deletes all user
     * Firestore documents (metadata + all tasks including archived `MIGRATED` entries), deletes
     * the Firebase Auth user, and clears Credential Manager state.
     *
     * Re-authentication runs *before* any Firestore mutations so cancelling or selecting a
     * mismatched Google account never leaves a partially wiped journal.
     */
    open suspend fun deleteAccount(
        activity: Activity,
        taskRepository: TaskRepository,
        isOffline: () -> Boolean,
        suppressionStore: SilentSignInSuppressionStore,
        onAccountDeleted: () -> Unit = {},
    ): AccountDeletionOutcome {
        if (isOffline()) return AccountDeletionOutcome.OFFLINE
        val currentUser = Firebase.auth.currentUser ?: return AccountDeletionOutcome.FAILED
        val appContext = activity.applicationContext

        val reauthOutcome = reauthenticateInteractively(activity, currentUser)
        if (reauthOutcome != AccountDeletionOutcome.SUCCESS) {
            return reauthOutcome
        }

        if (isOffline()) return AccountDeletionOutcome.OFFLINE
        return executeServerAccountWipe(
            context = appContext,
            currentUser = currentUser,
            taskRepository = taskRepository,
            isOffline = isOffline,
            suppressionStore = suppressionStore,
            onAccountDeleted = onAccountDeleted,
        )
    }

    private suspend fun fetchGoogleAuthCredential(
        context: Context,
        option: CredentialOption,
    ): AuthCredential? {
        val request =
            GetCredentialRequest
                .Builder()
                .addCredentialOption(option)
                .build()
        val credential = CredentialManager.create(context).getCredential(context, request).credential
        if (credential !is CustomCredential || credential.type != TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return null
        }
        val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
        return GoogleAuthProvider.getCredential(token, null)
    }

    private suspend fun reauthenticateInteractively(
        activity: Activity,
        currentUser: FirebaseUser,
    ): AccountDeletionOutcome {
        val clientId = resolveWebClientId(activity) ?: return AccountDeletionOutcome.FAILED
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()

        return try {
            val authCredential =
                fetchGoogleAuthCredential(activity, signInOption) ?: return AccountDeletionOutcome.FAILED
            currentUser.reauthenticate(authCredential).await()
            AccountDeletionOutcome.SUCCESS
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            logWarn("Google re-authentication cancelled or dismissed", e)
            AccountDeletionOutcome.CANCELLED
        } catch (e: FirebaseAuthException) {
            mapReauthFirebaseError(e)
        } catch (e: NoCredentialException) {
            logWarn("No Google credentials available for re-authentication", e)
            AccountDeletionOutcome.FAILED
        } catch (e: GetCredentialException) {
            logError("Credential Manager re-authentication failed", e)
            AccountDeletionOutcome.FAILED
        } catch (e: GoogleIdTokenParsingException) {
            logError("Google ID token parsing failed during re-authentication", e)
            AccountDeletionOutcome.FAILED
        } catch (e: FirebaseException) {
            logError("Firebase re-authentication failed", e)
            AccountDeletionOutcome.FAILED
        }
    }

    private fun mapReauthFirebaseError(error: FirebaseAuthException): AccountDeletionOutcome {
        if (error.errorCode == ERROR_USER_MISMATCH) {
            logWarn("Re-authentication rejected mismatched Google account", error)
            return AccountDeletionOutcome.WRONG_ACCOUNT
        }
        logError("Firebase Auth re-authentication failed", error)
        return AccountDeletionOutcome.FAILED
    }

    private suspend fun executeServerAccountWipe(
        context: Context,
        currentUser: FirebaseUser,
        taskRepository: TaskRepository,
        isOffline: () -> Boolean,
        suppressionStore: SilentSignInSuppressionStore,
        onAccountDeleted: () -> Unit,
    ): AccountDeletionOutcome =
        withContext(NonCancellable) {
            val appContext = context.applicationContext
            try {
                taskRepository.deleteAllUserData()
                currentUser.delete().await()
                onAccountDeleted()
                clearCredentialStateSafe(appContext, suppressionStore)
                AccountDeletionOutcome.SUCCESS
            } catch (e: TimeoutCancellationException) {
                logError("Account deletion timed out", e)
                if (isOffline()) AccountDeletionOutcome.OFFLINE else AccountDeletionOutcome.FAILED
            } catch (e: CancellationException) {
                throw e
            } catch (e: FirebaseException) {
                logError("Account deletion failed", e)
                if (isOffline()) AccountDeletionOutcome.OFFLINE else AccountDeletionOutcome.FAILED
            } catch (e: IllegalStateException) {
                logError("Account deletion rejected by state precondition", e)
                if (isOffline()) AccountDeletionOutcome.OFFLINE else AccountDeletionOutcome.FAILED
            }
        }

    private suspend fun clearCredentialStateSafe(
        context: Context,
        suppressionStore: SilentSignInSuppressionStore,
    ) {
        try {
            val credentialManager = CredentialManager.create(context)
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
            suppressionStore.setSilentSignInSuppressed(false)
        } catch (e: ClearCredentialException) {
            logWarn("Failed to clear credential state", e)
            suppressionStore.setSilentSignInSuppressed(true)
        }
    }

    private fun logWarn(
        message: String,
        error: Throwable,
    ) {
        if (BuildConfig.DEBUG) {
            Log.w(TAG, "$message: ${error.message}", error)
        } else {
            Log.w(TAG, "$message (${error::class.java.simpleName})")
        }
    }

    private fun logError(
        message: String,
        error: Throwable,
    ) {
        val summary = "$message (${error::class.java.simpleName})"
        if (BuildConfig.DEBUG) {
            Log.e(TAG, "$message: ${error.message}", error)
        } else {
            Log.e(TAG, summary)
        }
        diagnosticReporter.recordNonFatal(
            category = DIAGNOSTIC_CATEGORY_AUTH,
            message = summary,
            error = error,
            attributes =
                buildMap {
                    put("error_type", error::class.java.simpleName)
                    if (error is FirebaseAuthException) {
                        put("firebase_auth_code", error.errorCode)
                    }
                },
        )
    }

    // Resolved dynamically so debug builds still compile under MissingGoogleServicesStrategy.WARN
    // when app/google-services.json is absent; res/raw/keep.xml preserves the generated string in release builds.
    @SuppressLint("DiscouragedApi")
    private fun resolveWebClientId(context: Context): String? {
        val resourceId =
            context.resources.getIdentifier(
                DEFAULT_WEB_CLIENT_ID_RES_NAME,
                "string",
                context.packageName,
            )
        if (resourceId == 0) return null
        return try {
            context.getString(resourceId).takeIf { it.isNotBlank() }
        } catch (_: Resources.NotFoundException) {
            null
        }
    }

    private companion object {
        const val TAG = "Auth"
        const val DIAGNOSTIC_CATEGORY_AUTH = "auth"
        const val DEFAULT_WEB_CLIENT_ID_RES_NAME = "default_web_client_id"
        const val ERROR_USER_MISMATCH = "ERROR_USER_MISMATCH"
    }
}

enum class AccountDeletionOutcome {
    SUCCESS,
    CANCELLED,
    OFFLINE,
    WRONG_ACCOUNT,
    FAILED,
}
