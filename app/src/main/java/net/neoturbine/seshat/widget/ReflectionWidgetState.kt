package net.neoturbine.seshat.widget

import net.neoturbine.seshat.domain.model.ReflectionStatus

/**
 * Presentation states rendered by the home-screen reflection status widget.
 *
 * Never exposes task titles, counts, or account identifiers.
 */
enum class ReflectionWidgetState {
    MONTHLY_PENDING,
    DAILY_PENDING,
    CLEAR,
    SIGNED_OUT,
    UNAVAILABLE,
}

fun ReflectionStatus.toWidgetState(): ReflectionWidgetState =
    when (this) {
        ReflectionStatus.MONTHLY_PENDING -> ReflectionWidgetState.MONTHLY_PENDING
        ReflectionStatus.DAILY_PENDING -> ReflectionWidgetState.DAILY_PENDING
        ReflectionStatus.CLEAR -> ReflectionWidgetState.CLEAR
    }
