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
import java.util.concurrent.atomic.AtomicBoolean

private const val KEY_CATEGORY = "diagnostic_category"
private const val MAX_ATTRIBUTE_LENGTH = 256

internal interface CrashlyticsBackend {
    fun setCollectionEnabled(enabled: Boolean)

    fun deleteUnsentReports()

    fun record(
        logMessage: String,
        error: Throwable,
        attributes: Map<String, String>,
    )
}

internal interface CrashDiagnosticsCollectionHook {
    /**
     * Restores the persisted consent state on startup without discarding unsent
     * reports from a prior opted-in session.
     */
    fun applyPersistedConsent(enabled: Boolean)

    /**
     * Applies an explicit user opt-in/opt-out change, clearing any pre-consent
     * or unsent local reports before enabling or after disabling collection.
     */
    fun onUserConsentChanged(enabled: Boolean)

    companion object {
        val NoOp: CrashDiagnosticsCollectionHook =
            object : CrashDiagnosticsCollectionHook {
                override fun applyPersistedConsent(enabled: Boolean) = Unit

                override fun onUserConsentChanged(enabled: Boolean) = Unit
            }
    }
}

/**
 * Firebase Crashlytics adapter for [DiagnosticReporter] and [CrashDiagnosticsCollectionHook].
 *
 * Enforces opt-in gating (disabled by default until explicitly enabled in an eligible build),
 * clears pre-consent or unsent local reports on consent transitions, enforces PII redaction across
 * messages, custom keys, and exception chains, skips ordinary coroutine cancellations, and safely
 * no-ops when [FirebaseApp] is not initialized (such as in local unit tests or debug runs without
 * `google-services.json`).
 */
class CrashlyticsDiagnosticReporter internal constructor(
    private val backend: CrashlyticsBackend,
    private val allowCollection: Boolean = true,
    initiallyEnabled: Boolean = false,
) : DiagnosticReporter,
    CrashDiagnosticsCollectionHook {
    private val collectionEnabled = AtomicBoolean(allowCollection && initiallyEnabled)
    private val stateLock = Any()

    constructor(
        context: Context,
        allowCollection: Boolean = true,
    ) : this(
        backend = FirebaseCrashlyticsBackend(context.applicationContext),
        allowCollection = allowCollection,
        initiallyEnabled = false,
    )

    override fun applyPersistedConsent(enabled: Boolean) {
        updateCollectionState(enabled = enabled, purgeOnEnableTransition = false)
    }

    override fun onUserConsentChanged(enabled: Boolean) {
        updateCollectionState(enabled = enabled, purgeOnEnableTransition = true)
    }

    private fun updateCollectionState(
        enabled: Boolean,
        purgeOnEnableTransition: Boolean,
    ) {
        synchronized(stateLock) {
            if (allowCollection && enabled) {
                val wasDisabled = !collectionEnabled.get()
                if (purgeOnEnableTransition && wasDisabled) {
                    backend.deleteUnsentReports()
                }
                backend.setCollectionEnabled(true)
                collectionEnabled.set(true)
            } else {
                collectionEnabled.set(false)
                backend.setCollectionEnabled(false)
                backend.deleteUnsentReports()
            }
        }
    }

    override fun recordNonFatal(
        category: String,
        message: String,
        error: Throwable,
        attributes: Map<String, String>,
    ) {
        if (!collectionEnabled.get()) return
        if (error is CancellationException && error !is TimeoutCancellationException) return

        val sanitizedCategory = DiagnosticSanitizer.sanitizeText(category).take(MAX_ATTRIBUTE_LENGTH)
        val sanitizedMessage = DiagnosticSanitizer.sanitizeText(message)
        val sanitizedAttributes =
            buildMap {
                put(KEY_CATEGORY, sanitizedCategory)
                attributes.forEach { (key, value) ->
                    if (key != KEY_CATEGORY && key.isNotBlank()) {
                        put(key, DiagnosticSanitizer.sanitizeText(value).take(MAX_ATTRIBUTE_LENGTH))
                    }
                }
            }
        val sanitizedError = DiagnosticSanitizer.sanitizeThrowable(error)
        backend.record(
            logMessage = "[$sanitizedCategory] $sanitizedMessage",
            error = sanitizedError,
            attributes = sanitizedAttributes,
        )
    }

    private class FirebaseCrashlyticsBackend(
        private val appContext: Context,
    ) : CrashlyticsBackend {
        override fun setCollectionEnabled(enabled: Boolean) {
            val crashlytics = resolveCrashlytics() ?: return
            crashlytics.isCrashlyticsCollectionEnabled = enabled
        }

        override fun deleteUnsentReports() {
            val crashlytics = resolveCrashlytics() ?: return
            crashlytics.deleteUnsentReports()
        }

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
