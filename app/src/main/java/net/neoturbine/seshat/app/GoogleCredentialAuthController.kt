package net.neoturbine.seshat.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.Resources
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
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
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.BuildConfig
import net.neoturbine.seshat.R
import net.neoturbine.seshat.data.repository.SilentSignInSuppressionStore

/**
 * Handles Google Sign-In via Jetpack Credential Manager exclusively (one credential option
 * per [GetCredentialRequest] for Android API 36 bottom-sheet responsiveness) and bridges
 * Google ID tokens into Firebase Authentication.
 */
object GoogleCredentialAuthController {
    private const val TAG = "Auth"

    /**
     * Silent auto sign-in on startup for returning users who already authorized this app.
     */
    suspend fun attemptAutoSignIn(
        context: Context,
        suppressionStore: SilentSignInSuppressionStore,
    ): Boolean {
        if (Firebase.auth.currentUser != null) return true
        if (suppressionStore.isSilentSignInSuppressed()) return false
        val clientId = resolveWebClientId(context) ?: return false

        val credentialManager = CredentialManager.create(context)
        val googleIdOption =
            GetGoogleIdOption
                .Builder()
                .setFilterByAuthorizedAccounts(true)
                .setServerClientId(clientId)
                .setAutoSelectEnabled(true)
                .build()
        val request =
            GetCredentialRequest
                .Builder()
                .addCredentialOption(googleIdOption)
                .build()

        return try {
            val cred = credentialManager.getCredential(context, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                true
            } else {
                false
            }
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
    suspend fun signInInteractively(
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

        val credentialManager = CredentialManager.create(activity)
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request =
            GetCredentialRequest
                .Builder()
                .addCredentialOption(signInOption)
                .build()

        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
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
    suspend fun signOut(
        context: Context,
        suppressionStore: SilentSignInSuppressionStore,
    ) {
        withContext(NonCancellable) {
            try {
                val credentialManager = CredentialManager.create(context)
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
                suppressionStore.setSilentSignInSuppressed(false)
            } catch (e: ClearCredentialException) {
                logWarn("Failed to clear credential state", e)
                suppressionStore.setSilentSignInSuppressed(true)
            } finally {
                Firebase.auth.signOut()
            }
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
        if (BuildConfig.DEBUG) {
            Log.e(TAG, "$message: ${error.message}", error)
        } else {
            Log.e(TAG, "$message (${error::class.java.simpleName})")
        }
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

    private const val DEFAULT_WEB_CLIENT_ID_RES_NAME = "default_web_client_id"
}
