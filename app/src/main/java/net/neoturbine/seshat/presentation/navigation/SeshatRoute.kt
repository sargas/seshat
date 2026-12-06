package net.neoturbine.seshat.presentation.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import kotlinx.serialization.Serializable
import java.time.YearMonth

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
    data class ArchiveMonth(
        val yearMonth: String,
    ) : SeshatRoute {
        companion object {
            fun from(yearMonth: YearMonth): ArchiveMonth = ArchiveMonth(yearMonth.toString())
        }
    }

    @Serializable
    data object Settings : SeshatRoute
}

internal fun parseArchiveYearMonthOrNull(raw: String): YearMonth? = runCatching { YearMonth.parse(raw) }.getOrNull()

internal fun NavDestination?.isTopLevelTab(): Boolean {
    if (this == null) return false
    return hierarchy.any {
        it.hasRoute<SeshatRoute.Feed>() || it.hasRoute<SeshatRoute.DailyReflection>()
    }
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
 * - Gentle crossfade between top-level Feed and Daily Reflection tabs.
 * - Subtle directional slide + fade for drill-down screens (Monthly Reflection, Archive, Settings).
 */
internal object SeshatNavTransitions {
    const val TAB_ENTER_DURATION_MS = 180
    const val TAB_EXIT_DURATION_MS = 150
    const val DRILL_DOWN_ENTER_DURATION_MS = 220
    const val DRILL_DOWN_EXIT_DURATION_MS = 190
    const val DRILL_DOWN_POP_DURATION_MS = 200

    private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean =
        initialState.destination.isTopLevelTab() && targetState.destination.isTopLevelTab()

    fun enterTransition(scope: AnimatedContentTransitionScope<NavBackStackEntry>): EnterTransition =
        if (scope.isTabSwitch()) {
            fadeIn(
                animationSpec =
                    tween(
                        durationMillis = TAB_ENTER_DURATION_MS,
                        easing = FastOutSlowInEasing,
                    ),
            )
        } else {
            slideInHorizontally(
                animationSpec =
                    tween(
                        durationMillis = DRILL_DOWN_ENTER_DURATION_MS,
                        easing = FastOutSlowInEasing,
                    ),
                initialOffsetX = { fullWidth -> fullWidth / 7 },
            ) +
                fadeIn(
                    animationSpec =
                        tween(
                            durationMillis = DRILL_DOWN_ENTER_DURATION_MS,
                            easing = FastOutSlowInEasing,
                        ),
                )
        }

    fun exitTransition(scope: AnimatedContentTransitionScope<NavBackStackEntry>): ExitTransition =
        if (scope.isTabSwitch()) {
            fadeOut(
                animationSpec =
                    tween(
                        durationMillis = TAB_EXIT_DURATION_MS,
                        easing = FastOutSlowInEasing,
                    ),
            )
        } else {
            slideOutHorizontally(
                animationSpec =
                    tween(
                        durationMillis = DRILL_DOWN_EXIT_DURATION_MS,
                        easing = FastOutSlowInEasing,
                    ),
                targetOffsetX = { fullWidth -> -fullWidth / 10 },
            ) +
                fadeOut(
                    animationSpec =
                        tween(
                            durationMillis = DRILL_DOWN_EXIT_DURATION_MS,
                            easing = FastOutSlowInEasing,
                        ),
                )
        }

    fun popEnterTransition(scope: AnimatedContentTransitionScope<NavBackStackEntry>): EnterTransition =
        if (scope.isTabSwitch()) {
            fadeIn(
                animationSpec =
                    tween(
                        durationMillis = TAB_ENTER_DURATION_MS,
                        easing = FastOutSlowInEasing,
                    ),
            )
        } else {
            slideInHorizontally(
                animationSpec =
                    tween(
                        durationMillis = DRILL_DOWN_POP_DURATION_MS,
                        easing = FastOutSlowInEasing,
                    ),
                initialOffsetX = { fullWidth -> -fullWidth / 10 },
            ) +
                fadeIn(
                    animationSpec =
                        tween(
                            durationMillis = DRILL_DOWN_POP_DURATION_MS,
                            easing = FastOutSlowInEasing,
                        ),
                )
        }

    fun popExitTransition(scope: AnimatedContentTransitionScope<NavBackStackEntry>): ExitTransition =
        if (scope.isTabSwitch()) {
            fadeOut(
                animationSpec =
                    tween(
                        durationMillis = TAB_EXIT_DURATION_MS,
                        easing = FastOutSlowInEasing,
                    ),
            )
        } else {
            slideOutHorizontally(
                animationSpec =
                    tween(
                        durationMillis = DRILL_DOWN_POP_DURATION_MS,
                        easing = FastOutSlowInEasing,
                    ),
                targetOffsetX = { fullWidth -> fullWidth / 7 },
            ) +
                fadeOut(
                    animationSpec =
                        tween(
                            durationMillis = DRILL_DOWN_POP_DURATION_MS,
                            easing = FastOutSlowInEasing,
                        ),
                )
        }
}
