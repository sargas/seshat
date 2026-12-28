package net.neoturbine.seshat.presentation

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.res.Resources
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout
import net.neoturbine.seshat.presentation.archive.ArchiveIntent
import net.neoturbine.seshat.presentation.archive.ArchiveMonthIntent
import net.neoturbine.seshat.presentation.archive.ArchiveMonthViewModel
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalUiState
import net.neoturbine.seshat.presentation.licenses.OpenSourceLicensesViewModel
import net.neoturbine.seshat.presentation.navigation.SeshatNavTransitions
import net.neoturbine.seshat.presentation.navigation.SeshatRoute
import net.neoturbine.seshat.presentation.navigation.popBackStackIfResumed
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionEffect
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModel
import net.neoturbine.seshat.presentation.screens.ArchiveListDetailScreen
import net.neoturbine.seshat.presentation.screens.ArchiveMonthScreen
import net.neoturbine.seshat.presentation.screens.DailyReflectionScreen
import net.neoturbine.seshat.presentation.screens.FeedScreen
import net.neoturbine.seshat.presentation.screens.MonthlyReflectionScreen
import net.neoturbine.seshat.presentation.screens.OpenSourceLicensesScreen
import net.neoturbine.seshat.presentation.screens.SettingsScreen
import net.neoturbine.seshat.presentation.settings.AccountManagementActions
import net.neoturbine.seshat.presentation.settings.SettingsEffect
import net.neoturbine.seshat.presentation.settings.SettingsIntent
import net.neoturbine.seshat.presentation.settings.SettingsViewModel
import java.io.IOException
import java.time.YearMonth
import java.util.Locale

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

    fun navigateFromLaunch(action: LaunchRoutingAction) {
        when (action) {
            LaunchRoutingAction.NONE -> {
                return
            }

            LaunchRoutingAction.OPEN_FEED,
            LaunchRoutingAction.OPEN_FEED_ALREADY_CAUGHT_UP,
            -> {
                navController.popBackStack<SeshatRoute.Feed>(inclusive = false)
            }

            LaunchRoutingAction.OPEN_DAILY_REFLECTION -> {
                if (navController.currentDestination?.hasRoute<SeshatRoute.DailyReflection>() != true) {
                    navController.popBackStack<SeshatRoute.Feed>(inclusive = false)
                    openDrillDown(SeshatRoute.DailyReflection)
                }
            }

            LaunchRoutingAction.OPEN_MONTHLY_REFLECTION -> {
                if (navController.currentDestination?.hasRoute<SeshatRoute.MonthlyReflection>() != true) {
                    navController.popBackStack<SeshatRoute.Feed>(inclusive = false)
                    openDrillDown(SeshatRoute.MonthlyReflection)
                }
            }
        }
    }
}

@Composable
internal fun rememberSeshatNavigator(navController: NavHostController): SeshatNavigator =
    remember(navController) {
        SeshatNavigator(navController)
    }

internal data class JournalNavigationContent(
    val journalUiState: JournalUiState,
    val captureTextFlow: StateFlow<String>,
    val onJournalIntent: (JournalIntent) -> Unit,
    val windowLayout: SeshatWindowLayout,
)

@Composable
internal fun SeshatNavigationGraph(
    navController: NavHostController,
    viewModelFactory: ViewModelProvider.Factory,
    content: JournalNavigationContent,
    navigator: SeshatNavigator,
    snackbarController: SeshatSnackbarController,
    accountManagement: AccountManagementActions = AccountManagementActions(),
) {
    NavHost(
        navController = navController,
        startDestination = SeshatRoute.Feed,
        enterTransition = { SeshatNavTransitions.enterTransition() },
        exitTransition = { SeshatNavTransitions.exitTransition() },
        popEnterTransition = { SeshatNavTransitions.popEnterTransition() },
        popExitTransition = { SeshatNavTransitions.popExitTransition() },
        predictivePopEnterTransition = { swipeEdge ->
            SeshatNavTransitions.predictivePopEnterTransition(swipeEdge)
        },
        predictivePopExitTransition = { swipeEdge ->
            SeshatNavTransitions.predictivePopExitTransition(swipeEdge)
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        composable<SeshatRoute.Feed> {
            NavDestinationSurface {
                FeedScreen(
                    uiState = content.journalUiState,
                    captureTextFlow = content.captureTextFlow,
                    onIntent = content.onJournalIntent,
                    onOpenRollover = { navigator.openDrillDown(SeshatRoute.MonthlyReflection) },
                    onOpenDailyReflection = { navigator.openDrillDown(SeshatRoute.DailyReflection) },
                    onOpenArchive = { navigator.openDrillDown(SeshatRoute.Archive) },
                    onOpenSettings = { navigator.openDrillDown(SeshatRoute.Settings) },
                    windowLayout = content.windowLayout,
                )
            }
        }
        composable<SeshatRoute.DailyReflection> {
            NavDestinationSurface {
                DailyReflectionScreen(
                    uiState = content.journalUiState,
                    onIntent = content.onJournalIntent,
                    onNavigateBack = navigator::navigateBack,
                    windowLayout = content.windowLayout,
                )
            }
        }
        composable<SeshatRoute.MonthlyReflection> { entry ->
            NavDestinationSurface {
                MonthlyReflectionDestination(
                    entry = entry,
                    viewModelFactory = viewModelFactory,
                    navigator = navigator,
                    snackbarController = snackbarController,
                    windowLayout = content.windowLayout,
                )
            }
        }
        composable<SeshatRoute.Archive> { entry ->
            NavDestinationSurface {
                ArchiveDestination(entry, viewModelFactory, navigator)
            }
        }
        composable<SeshatRoute.Settings> { entry ->
            NavDestinationSurface {
                SettingsDestination(
                    entry = entry,
                    viewModelFactory = viewModelFactory,
                    accountManagement = accountManagement,
                    navigator = navigator,
                    snackbarController = snackbarController,
                )
            }
        }
        composable<SeshatRoute.OpenSourceLicenses> { entry ->
            NavDestinationSurface {
                OpenSourceLicensesDestination(
                    entry = entry,
                    viewModelFactory = viewModelFactory,
                    navigator = navigator,
                )
            }
        }
    }
}

@Composable
private fun NavDestinationSurface(content: @Composable () -> Unit) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
    ) {
        content()
    }
}

@Composable
private fun MonthlyReflectionDestination(
    entry: NavBackStackEntry,
    viewModelFactory: ViewModelProvider.Factory,
    navigator: SeshatNavigator,
    snackbarController: SeshatSnackbarController,
    windowLayout: SeshatWindowLayout,
    rolloverViewModel: MonthlyReflectionViewModel =
        viewModel(viewModelStoreOwner = entry, factory = viewModelFactory),
) {
    val rolloverState by rolloverViewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentResources by rememberUpdatedState(LocalResources.current)
    val currentLocale by rememberUpdatedState(LocalLocale.current.platformLocale)
    LaunchedEffect(rolloverViewModel, lifecycleOwner, navigator, snackbarController) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Main.immediate) {
                rolloverViewModel.effects.collect { effect ->
                    val message = effect.toSnackbarMessage(currentResources, currentLocale)
                    // Pop before showing the snackbar so DismissSnackbarOnNavigationEffect clears only prior snackbars.
                    navigator.popMonthlyReflection()
                    snackbarController.showMessage(message)
                }
            }
        }
    }
    MonthlyReflectionScreen(
        uiState = rolloverState,
        onIntent = rolloverViewModel::onIntent,
        onNavigateBack = navigator::navigateBack,
        windowLayout = windowLayout,
    )
}

@Composable
private fun ArchiveDestination(
    entry: NavBackStackEntry,
    viewModelFactory: ViewModelProvider.Factory,
    navigator: SeshatNavigator,
    archiveViewModel: ArchiveViewModel = viewModel(viewModelStoreOwner = entry, factory = viewModelFactory),
) {
    val archiveState by archiveViewModel.uiState.collectAsStateWithLifecycle()
    ArchiveListDetailScreen(
        uiState = archiveState,
        onNavigateBack = navigator::navigateBack,
        onRetry = { archiveViewModel.onIntent(ArchiveIntent.RetryLoad) },
        onLoadMore = { archiveViewModel.onIntent(ArchiveIntent.LoadMore) },
        detailPane = { yearMonth, showBack, onBack ->
            ArchiveMonthPane(
                entry = entry,
                yearMonth = yearMonth,
                viewModelFactory = viewModelFactory,
                showBack = showBack,
                onBack = onBack,
                onReviewOpenTasks = { navigator.openDrillDown(SeshatRoute.MonthlyReflection) },
            )
        },
    )
}

@Composable
private fun ArchiveMonthPane(
    entry: NavBackStackEntry,
    yearMonth: YearMonth,
    viewModelFactory: ViewModelProvider.Factory,
    showBack: Boolean,
    onBack: () -> Unit,
    onReviewOpenTasks: () -> Unit,
    archiveMonthViewModel: ArchiveMonthViewModel =
        viewModel(
            viewModelStoreOwner = entry,
            key = "archive_month_$yearMonth",
            factory = viewModelFactory,
            extras =
                MutableCreationExtras(entry.defaultViewModelCreationExtras).apply {
                    set(ArchiveMonthViewModel.YEAR_MONTH_KEY, yearMonth)
                },
        ),
) {
    val monthState by archiveMonthViewModel.uiState.collectAsStateWithLifecycle()
    ArchiveMonthScreen(
        uiState = monthState,
        onReviewOpenTasks = onReviewOpenTasks,
        onRetry = { archiveMonthViewModel.onIntent(ArchiveMonthIntent.RetryLoad) },
        onNavigateBack = if (showBack) onBack else null,
    )
}

@Composable
private fun SettingsDestination(
    entry: NavBackStackEntry,
    viewModelFactory: ViewModelProvider.Factory,
    accountManagement: AccountManagementActions,
    navigator: SeshatNavigator,
    snackbarController: SeshatSnackbarController,
    settingsViewModel: SettingsViewModel = viewModel(viewModelStoreOwner = entry, factory = viewModelFactory),
) {
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val appContext = LocalContext.current.applicationContext
    val currentResources by rememberUpdatedState(LocalResources.current)
    val createExportDocumentLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument(EXPORT_JSON_MIME_TYPE),
        ) { uri ->
            if (uri == null) {
                settingsViewModel.onIntent(SettingsIntent.CancelPendingExport)
            } else {
                settingsViewModel.onIntent(
                    SettingsIntent.SavePendingExport { content ->
                        writeExportJsonToUri(appContext, uri, content)
                    },
                )
            }
        }

    LaunchedEffect(settingsViewModel, lifecycleOwner, snackbarController) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Main.immediate) {
                settingsViewModel.effects.collect { effect ->
                    when (effect) {
                        is SettingsEffect.PromptExportSave -> {
                            try {
                                createExportDocumentLauncher.launch(effect.suggestedFileName)
                            } catch (_: ActivityNotFoundException) {
                                settingsViewModel.onIntent(SettingsIntent.ReportExportWriteFailed)
                            }
                        }

                        SettingsEffect.ExportSucceeded -> {
                            snackbarController.showMessage(
                                currentResources.getString(R.string.snackbar_journal_exported),
                            )
                        }
                    }
                }
            }
        }
    }

    SettingsScreen(
        uiState = settingsState,
        onIntent = settingsViewModel::onIntent,
        onNavigateBack = navigator::navigateBack,
        accountManagement = accountManagement,
        onOpenLicenses = { navigator.openDrillDown(SeshatRoute.OpenSourceLicenses) },
    )
}

private fun writeExportJsonToUri(
    context: Context,
    uri: Uri,
    content: String,
) {
    val outputStream =
        context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Unable to open output stream for journal export")
    outputStream.use { stream ->
        stream.write(content.toByteArray(Charsets.UTF_8))
        stream.flush()
    }
}

private const val EXPORT_JSON_MIME_TYPE = "application/json"

@Composable
private fun OpenSourceLicensesDestination(
    entry: NavBackStackEntry,
    viewModelFactory: ViewModelProvider.Factory,
    navigator: SeshatNavigator,
    licensesViewModel: OpenSourceLicensesViewModel =
        viewModel(viewModelStoreOwner = entry, factory = viewModelFactory),
) {
    val licensesState by licensesViewModel.uiState.collectAsStateWithLifecycle()
    OpenSourceLicensesScreen(
        uiState = licensesState,
        onIntent = licensesViewModel::onIntent,
        onNavigateBack = navigator::navigateBack,
    )
}

private fun MonthlyReflectionEffect.toSnackbarMessage(
    resources: Resources,
    locale: Locale,
): String =
    when (this) {
        is MonthlyReflectionEffect.RolloverCompleted -> {
            when (mode) {
                RolloverMode.MONTHLY_ADVANCE -> {
                    resources.getString(R.string.snackbar_rollover_completed, formatMonthHeader(targetMonth, locale))
                }

                RolloverMode.LATE_SYNCED_RECOVERY -> {
                    resources.getString(R.string.snackbar_late_synced_reviewed)
                }
            }
        }

        is MonthlyReflectionEffect.AlreadyCompletedExternally -> {
            resources.getString(
                when (mode) {
                    RolloverMode.MONTHLY_ADVANCE -> R.string.snackbar_rollover_already_completed
                    RolloverMode.LATE_SYNCED_RECOVERY -> R.string.snackbar_late_synced_already_reviewed
                },
            )
        }
    }
