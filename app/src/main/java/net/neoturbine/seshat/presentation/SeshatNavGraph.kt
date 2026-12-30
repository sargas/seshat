package net.neoturbine.seshat.presentation

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import kotlinx.coroutines.flow.StateFlow
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.domain.port.OpenSourceLicensesRepository
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout
import net.neoturbine.seshat.presentation.archive.ArchiveIntent
import net.neoturbine.seshat.presentation.archive.ArchiveMonthUiState
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalUiState
import net.neoturbine.seshat.presentation.navigation.SeshatNavTransitions
import net.neoturbine.seshat.presentation.navigation.SeshatRoute
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionEffect
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModel
import net.neoturbine.seshat.presentation.screens.ArchiveListDetailScreen
import net.neoturbine.seshat.presentation.screens.ArchiveMonthScreen
import net.neoturbine.seshat.presentation.screens.DailyReflectionScreen
import net.neoturbine.seshat.presentation.screens.FeedScreen
import net.neoturbine.seshat.presentation.screens.MonthlyReflectionScreen
import net.neoturbine.seshat.presentation.screens.OpenSourceLicensesScreen
import net.neoturbine.seshat.presentation.screens.SettingsScreen
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import net.neoturbine.seshat.presentation.settings.AccountManagementActions
import net.neoturbine.seshat.presentation.settings.JournalExportDocumentHost
import net.neoturbine.seshat.presentation.settings.SettingsIntent
import net.neoturbine.seshat.presentation.settings.SettingsViewModel
import java.util.Locale

@Composable
internal fun SeshatNavigationGraph(
    navController: NavHostController,
    viewModelFactory: ViewModelProvider.Factory,
    journalUiStateFlow: StateFlow<JournalUiState>,
    captureTextFlow: StateFlow<String>,
    onJournalIntent: (JournalIntent) -> Unit,
    windowLayout: SeshatWindowLayout,
    navigator: SeshatNavigator,
    snackbarController: SeshatSnackbarController,
    accountManagement: AccountManagementActions = AccountManagementActions(),
    accountDeletionState: StateFlow<AccountDeletionUiState>? = null,
    openSourceLicensesRepository: OpenSourceLicensesRepository = OpenSourceLicensesRepository.Empty,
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
                FeedDestination(
                    journalUiStateFlow = journalUiStateFlow,
                    captureTextFlow = captureTextFlow,
                    onIntent = onJournalIntent,
                    navigator = navigator,
                    windowLayout = windowLayout,
                )
            }
        }
        composable<SeshatRoute.DailyReflection> {
            NavDestinationSurface {
                DailyReflectionDestination(
                    journalUiStateFlow = journalUiStateFlow,
                    onIntent = onJournalIntent,
                    navigator = navigator,
                    windowLayout = windowLayout,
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
                    windowLayout = windowLayout,
                )
            }
        }
        composable<SeshatRoute.Archive> { entry ->
            NavDestinationSurface {
                ArchiveDestination(entry, viewModelFactory, navigator, windowLayout = windowLayout)
            }
        }
        composable<SeshatRoute.Settings> { entry ->
            NavDestinationSurface {
                SettingsDestination(
                    entry = entry,
                    viewModelFactory = viewModelFactory,
                    accountManagement = accountManagement,
                    accountDeletionState = accountDeletionState,
                    navigator = navigator,
                    snackbarController = snackbarController,
                    windowLayout = windowLayout,
                )
            }
        }
        composable<SeshatRoute.OpenSourceLicenses> {
            NavDestinationSurface {
                OpenSourceLicensesScreen(
                    licensesRepository = openSourceLicensesRepository,
                    onNavigateBack = navigator::navigateBack,
                    windowLayout = windowLayout,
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
private fun FeedDestination(
    journalUiStateFlow: StateFlow<JournalUiState>,
    captureTextFlow: StateFlow<String>,
    onIntent: (JournalIntent) -> Unit,
    navigator: SeshatNavigator,
    windowLayout: SeshatWindowLayout,
) {
    val journalUiState by journalUiStateFlow.collectAsStateWithLifecycle()
    FeedScreen(
        uiState = journalUiState,
        captureTextFlow = captureTextFlow,
        onIntent = onIntent,
        onOpenRollover = { navigator.openDrillDown(SeshatRoute.MonthlyReflection) },
        onOpenDailyReflection = { navigator.openDrillDown(SeshatRoute.DailyReflection) },
        onOpenArchive = { navigator.openDrillDown(SeshatRoute.Archive) },
        onOpenSettings = { navigator.openDrillDown(SeshatRoute.Settings) },
        windowLayout = windowLayout,
    )
}

@Composable
private fun DailyReflectionDestination(
    journalUiStateFlow: StateFlow<JournalUiState>,
    onIntent: (JournalIntent) -> Unit,
    navigator: SeshatNavigator,
    windowLayout: SeshatWindowLayout,
) {
    val journalUiState by journalUiStateFlow.collectAsStateWithLifecycle()
    DailyReflectionScreen(
        uiState = journalUiState,
        onIntent = onIntent,
        onNavigateBack = navigator::navigateBack,
        windowLayout = windowLayout,
    )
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
    val currentNavigator by rememberUpdatedState(navigator)
    val currentSnackbarController by rememberUpdatedState(snackbarController)
    val currentResources by rememberUpdatedState(LocalResources.current)
    val currentLocale by rememberUpdatedState(LocalLocale.current.platformLocale)
    CollectEffects(rolloverViewModel.effects) { effect ->
        val message = effect.toSnackbarMessage(currentResources, currentLocale)
        // Pop before showing the snackbar so DismissSnackbarOnNavigationEffect clears only prior snackbars.
        currentNavigator.popMonthlyReflection()
        currentSnackbarController.showMessage(message)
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
    windowLayout: SeshatWindowLayout,
    archiveViewModel: ArchiveViewModel = viewModel(viewModelStoreOwner = entry, factory = viewModelFactory),
) {
    val archiveState by archiveViewModel.uiState.collectAsStateWithLifecycle()
    ArchiveListDetailScreen(
        uiState = archiveState,
        onNavigateBack = navigator::navigateBack,
        onRetry = { archiveViewModel.onIntent(ArchiveIntent.RetryLoad) },
        onLoadMore = { archiveViewModel.onIntent(ArchiveIntent.LoadMore) },
        onSelectedMonthChange = { archiveViewModel.onIntent(ArchiveIntent.SelectMonth(it)) },
        windowLayout = windowLayout,
        detailPane = { yearMonth, showBack, onBack ->
            val detailState =
                archiveState.selectedMonthDetail?.takeIf { it.yearMonth == yearMonth }
                    ?: ArchiveMonthUiState(yearMonth = yearMonth, isLoading = true)
            ArchiveMonthScreen(
                uiState = detailState,
                onReviewOpenTasks = { navigator.openDrillDown(SeshatRoute.MonthlyReflection) },
                onRetry = { archiveViewModel.onIntent(ArchiveIntent.RetryMonthDetail) },
                onNavigateBack = if (showBack) onBack else null,
            )
        },
    )
}

@Composable
private fun SettingsDestination(
    entry: NavBackStackEntry,
    viewModelFactory: ViewModelProvider.Factory,
    accountManagement: AccountManagementActions,
    accountDeletionState: StateFlow<AccountDeletionUiState>?,
    navigator: SeshatNavigator,
    snackbarController: SeshatSnackbarController,
    windowLayout: SeshatWindowLayout,
    settingsViewModel: SettingsViewModel = viewModel(viewModelStoreOwner = entry, factory = viewModelFactory),
) {
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val resolvedAccountManagement =
        if (accountDeletionState != null) {
            val deletionState by accountDeletionState.collectAsStateWithLifecycle()
            accountManagement.copy(deletionState = deletionState)
        } else {
            accountManagement
        }
    val currentResources by rememberUpdatedState(LocalResources.current)
    val currentSnackbarController by rememberUpdatedState(snackbarController)

    JournalExportDocumentHost(
        effects = settingsViewModel.effects,
        onCompleteExportSave = { result ->
            settingsViewModel.onIntent(SettingsIntent.CompleteExportSave(result))
        },
        onExportSuccess = {
            currentSnackbarController.showMessage(
                currentResources.getString(R.string.snackbar_journal_exported),
            )
        },
    )

    SettingsScreen(
        uiState = settingsState,
        onIntent = settingsViewModel::onIntent,
        onNavigateBack = navigator::navigateBack,
        accountManagement = resolvedAccountManagement,
        onOpenLicenses = { navigator.openDrillDown(SeshatRoute.OpenSourceLicenses) },
        windowLayout = windowLayout,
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
