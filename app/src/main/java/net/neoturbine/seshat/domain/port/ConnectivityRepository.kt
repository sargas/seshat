package net.neoturbine.seshat.domain.port

import kotlinx.coroutines.flow.Flow

/**
 * Outbound port for observing whether the device currently lacks validated internet connectivity.
 */
interface ConnectivityRepository {
    fun observeIsOffline(): Flow<Boolean>

    fun isCurrentlyOffline(): Boolean
}
