package net.neoturbine.seshat.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.presentation.navigation.SeshatRoute
import net.neoturbine.seshat.presentation.navigation.popBackStackIfResumed

@Stable
internal class SeshatNavigator(
    private val navController: NavHostController,
) {
    fun openDrillDown(route: SeshatRoute) {
        navController.navigate(route) { launchSingleTop = true }
    }

    fun navigateBack() {
        navController.popBackStackIfResumed()
    }

    fun popDailyReflection() {
        navController.popBackStack<SeshatRoute.DailyReflection>(inclusive = true)
    }

    fun popMonthlyReflection() {
        navController.popBackStack<SeshatRoute.MonthlyReflection>(inclusive = true)
    }

    fun popToFeed() {
        navController.popBackStack<SeshatRoute.Feed>(inclusive = false)
    }

    fun openReflection(status: ReflectionStatus) {
        when (status) {
            ReflectionStatus.MONTHLY_PENDING -> {
                if (navController.currentDestination?.hasRoute<SeshatRoute.MonthlyReflection>() != true) {
                    popToFeed()
                    openDrillDown(SeshatRoute.MonthlyReflection)
                }
            }

            ReflectionStatus.DAILY_PENDING -> {
                if (navController.currentDestination?.hasRoute<SeshatRoute.DailyReflection>() != true) {
                    popToFeed()
                    openDrillDown(SeshatRoute.DailyReflection)
                }
            }

            ReflectionStatus.CLEAR -> {
                popToFeed()
            }
        }
    }
}

@Composable
internal fun rememberSeshatNavigator(navController: NavHostController): SeshatNavigator =
    remember(navController) {
        SeshatNavigator(navController)
    }

@Composable
internal fun DismissSnackbarOnNavigationEffect(
    navController: NavHostController,
    snackbarController: SeshatSnackbarController,
) {
    DisposableEffect(navController, snackbarController) {
        val listener =
            NavController.OnDestinationChangedListener { _, _, _ ->
                snackbarController.dismiss()
            }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
}
