package net.neoturbine.seshat.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.shareIn
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import java.util.concurrent.atomic.AtomicReference

/**
 * Android [ConnectivityManager] adapter exposing whether the device currently lacks validated
 * internet connectivity so the UI can show a quiet offline-only pill without noisy sync flashes.
 *
 * Shares a single default [ConnectivityManager.NetworkCallback] across all active collectors and
 * derives transitions from callback parameters rather than racy synchronous `activeNetwork` lookups.
 */
class AndroidConnectivityRepository(
    context: Context,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    stopTimeoutMillis: Long = 0L,
) : ConnectivityRepository {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val sharedOfflineFlow: Flow<Boolean> by lazy {
        val manager = connectivityManager ?: return@lazy flowOf(false)
        createOfflineCallbackFlow(manager)
            .distinctUntilChanged()
            .shareIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(stopTimeoutMillis = stopTimeoutMillis),
                replay = 1,
            )
    }

    override fun isCurrentlyOffline(): Boolean {
        val manager = connectivityManager ?: return false
        return readInitialConnectivity(manager).second
    }

    override fun observeIsOffline(): Flow<Boolean> = sharedOfflineFlow

    private fun createOfflineCallbackFlow(manager: ConnectivityManager): Flow<Boolean> =
        callbackFlow {
            val (initialNetwork, initialOffline) = readInitialConnectivity(manager)
            val trackedNetwork = AtomicReference(initialNetwork)
            trySend(initialOffline)

            val callback = createNetworkCallback(trackedNetwork)

            val registered =
                try {
                    manager.registerDefaultNetworkCallback(callback)
                    true
                } catch (_: Exception) {
                    trySend(false)
                    false
                }

            awaitClose {
                if (registered) {
                    try {
                        manager.unregisterNetworkCallback(callback)
                    } catch (_: Exception) {
                        // Callback may already be unregistered if ConnectivityManager tore down.
                    }
                }
            }
        }

    private fun ProducerScope<Boolean>.createNetworkCallback(
        trackedNetwork: AtomicReference<Network?>,
    ): ConnectivityManager.NetworkCallback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trackedNetwork.set(network)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                trackedNetwork.set(network)
                trySend(!networkCapabilities.hasValidatedInternet())
            }

            override fun onLost(network: Network) {
                val previous =
                    trackedNetwork.getAndUpdate { current ->
                        if (current == network) null else current
                    }
                if (previous == null || previous == network) {
                    trySend(true)
                }
            }

            override fun onUnavailable() {
                trackedNetwork.set(null)
                trySend(true)
            }
        }

    private fun readInitialConnectivity(manager: ConnectivityManager): Pair<Network?, Boolean> =
        try {
            val activeNetwork = manager.activeNetwork ?: return null to true
            val capabilities = manager.getNetworkCapabilities(activeNetwork) ?: return activeNetwork to true
            activeNetwork to !capabilities.hasValidatedInternet()
        } catch (_: Exception) {
            null to false
        }

    private fun NetworkCapabilities.hasValidatedInternet(): Boolean =
        hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
