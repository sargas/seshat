package net.neoturbine.seshat.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import net.neoturbine.seshat.domain.port.ConnectivityRepository

/**
 * Android [ConnectivityManager] adapter exposing whether the phone currently lacks validated
 * internet connectivity so the UI can show a quiet offline-only pill without noisy sync flashes.
 */
class AndroidConnectivityRepository(
    context: Context,
) : ConnectivityRepository {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    override fun isCurrentlyOffline(): Boolean {
        val manager = connectivityManager ?: return false
        return try {
            val activeNetwork = manager.activeNetwork ?: return true
            val capabilities = manager.getNetworkCapabilities(activeNetwork) ?: return true
            val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val isValidated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            !(hasInternet && isValidated)
        } catch (_: Exception) {
            false
        }
    }

    override fun observeIsOffline(): Flow<Boolean> =
        callbackFlow {
            val manager = connectivityManager
            if (manager == null) {
                trySend(false)
                close()
                return@callbackFlow
            }

            val emitCurrent = { trySend(isCurrentlyOffline()) }
            emitCurrent()

            val callback =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        emitCurrent()
                    }

                    override fun onLost(network: Network) {
                        emitCurrent()
                    }

                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities,
                    ) {
                        emitCurrent()
                    }

                    override fun onUnavailable() {
                        trySend(true)
                    }
                }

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
                    runCatching { manager.unregisterNetworkCallback(callback) }
                }
            }
        }.distinctUntilChanged()
}
