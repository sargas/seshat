package net.neoturbine.seshat.domain.port

import kotlinx.coroutines.flow.Flow
import net.neoturbine.seshat.domain.model.UserAccount

/**
 * Outbound port for observing the currently authenticated Google account session.
 */
interface AuthSessionRepository {
    fun observeSignedInAccount(): Flow<UserAccount?>

    fun currentAccount(): UserAccount?
}
