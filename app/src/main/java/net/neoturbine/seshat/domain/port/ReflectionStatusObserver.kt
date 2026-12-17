package net.neoturbine.seshat.domain.port

import net.neoturbine.seshat.domain.model.ReflectionStatus

/**
 * Outbound port notified whenever the current user's evaluated [ReflectionStatus] changes,
 * allowing external adapters (such as home-screen widgets or future launcher/Wear surfaces)
 * to react without coupling domain or presentation to platform APIs.
 */
fun interface ReflectionStatusObserver {
    fun onReflectionStatusChanged(status: ReflectionStatus)

    companion object {
        val NoOp: ReflectionStatusObserver = ReflectionStatusObserver {}
    }
}
