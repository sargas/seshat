package net.neoturbine.seshat.app

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Manages the active [FirebaseFirestore] instance lifecycle and guarantees that local SQLite
 * persistence cleanup completes before a new instance can be acquired for a subsequent session.
 */
internal interface FirestoreInstanceManager {
    fun getOrCreate(): FirebaseFirestore

    suspend fun clearPersistence()
}

internal class DefaultFirestoreInstanceManager(
    private val firestoreProvider: () -> FirebaseFirestore,
    private val terminateAndClear: suspend (FirebaseFirestore) -> Unit = { instance ->
        instance.terminate().await()
        instance.clearPersistence().await()
    },
) : FirestoreInstanceManager {
    private val lock = Any()
    private var firestoreInstance: FirebaseFirestore? = null
    private var cleanupInFlight: CompletableDeferred<Unit>? = null

    private sealed interface CleanupClaim {
        data object NothingToClear : CleanupClaim

        data class AwaitInFlight(
            val deferred: CompletableDeferred<Unit>,
        ) : CleanupClaim

        data class Acquired(
            val instance: FirebaseFirestore,
            val completion: CompletableDeferred<Unit>,
        ) : CleanupClaim
    }

    override fun getOrCreate(): FirebaseFirestore =
        synchronized(lock) {
            check(cleanupInFlight == null) {
                "Firestore persistence cleanup is in progress; refusing to acquire a terminating instance."
            }
            firestoreInstance ?: firestoreProvider().also { firestoreInstance = it }
        }

    private fun claimCleanup(): CleanupClaim =
        synchronized(lock) {
            val activeCleanup = cleanupInFlight
            if (activeCleanup != null) {
                CleanupClaim.AwaitInFlight(activeCleanup)
            } else {
                val existing = firestoreInstance
                if (existing == null) {
                    CleanupClaim.NothingToClear
                } else {
                    firestoreInstance = null
                    val deferred = CompletableDeferred<Unit>()
                    cleanupInFlight = deferred
                    CleanupClaim.Acquired(existing, deferred)
                }
            }
        }

    override suspend fun clearPersistence() {
        while (true) {
            when (val claim = claimCleanup()) {
                CleanupClaim.NothingToClear -> {
                    return
                }

                is CleanupClaim.AwaitInFlight -> {
                    claim.deferred.await()
                }

                is CleanupClaim.Acquired -> {
                    withContext(NonCancellable) {
                        try {
                            terminateAndClear(claim.instance)
                        } finally {
                            synchronized(lock) {
                                cleanupInFlight = null
                            }
                            claim.completion.complete(Unit)
                        }
                    }
                    return
                }
            }
        }
    }
}
