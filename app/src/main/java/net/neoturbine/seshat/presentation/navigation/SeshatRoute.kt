package net.neoturbine.seshat.presentation.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import kotlinx.serialization.Serializable

/**
 * Type-safe Kotlin Serialization navigation routes for Seshat's NavHost.
 */
sealed interface SeshatRoute {
    @Serializable
    data object Feed : SeshatRoute

    @Serializable
    data object DailyReflection : SeshatRoute

    @Serializable
    data object MonthlyReflection : SeshatRoute

    @Serializable
    data object Archive : SeshatRoute

    @Serializable
    data object Settings : SeshatRoute

    @Serializable
    data object OpenSourceLicenses : SeshatRoute
}

/**
 * Pops the top destination only when it is [Lifecycle.State.RESUMED] and has a previous entry,
 * preventing rapid double-taps during exit animations from popping past the intended destination.
 */
internal fun NavHostController.popBackStackIfResumed(): Boolean {
    val currentEntry = currentBackStackEntry ?: return false
    if (currentEntry.lifecycle.currentState != Lifecycle.State.RESUMED) return false
    if (previousBackStackEntry == null) return false
    return popBackStack()
}

/**
 * Calm editorial motion specs (< 250 ms):
 * subtle directional slide + fade for drill-down screens (Daily Reflection, Monthly Reflection,
 * Archive, Settings, Open-source licenses).
 */
internal object SeshatNavTransitions {
    const val DRILL_DOWN_ENTER_DURATION_MS = 220
    const val DRILL_DOWN_EXIT_DURATION_MS = 190
    const val DRILL_DOWN_POP_DURATION_MS = 200

    private fun <T> editorialTween(durationMillis: Int): TweenSpec<T> =
        tween(
            durationMillis = durationMillis,
            easing = FastOutSlowInEasing,
        )

    fun enterTransition(): EnterTransition =
        slideInHorizontally(
            animationSpec = editorialTween(DRILL_DOWN_ENTER_DURATION_MS),
            initialOffsetX = { fullWidth -> fullWidth / 7 },
        ) + fadeIn(animationSpec = editorialTween(DRILL_DOWN_ENTER_DURATION_MS))

    fun exitTransition(): ExitTransition =
        slideOutHorizontally(
            animationSpec = editorialTween(DRILL_DOWN_EXIT_DURATION_MS),
            targetOffsetX = { fullWidth -> -fullWidth / 10 },
        ) + fadeOut(animationSpec = editorialTween(DRILL_DOWN_EXIT_DURATION_MS))

    fun popEnterTransition(): EnterTransition =
        slideInHorizontally(
            animationSpec = editorialTween(DRILL_DOWN_POP_DURATION_MS),
            initialOffsetX = { fullWidth -> -fullWidth / 10 },
        ) + fadeIn(animationSpec = editorialTween(DRILL_DOWN_POP_DURATION_MS))

    fun popExitTransition(): ExitTransition =
        slideOutHorizontally(
            animationSpec = editorialTween(DRILL_DOWN_POP_DURATION_MS),
            targetOffsetX = { fullWidth -> fullWidth / 7 },
        ) + fadeOut(animationSpec = editorialTween(DRILL_DOWN_POP_DURATION_MS))
}
