package net.neoturbine.seshat.presentation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout
import net.neoturbine.seshat.presentation.archive.ArchiveIntent
import net.neoturbine.seshat.presentation.archive.ArchiveMonthIntent
import net.neoturbine.seshat.presentation.archive.ArchiveMonthViewModel
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.journal.JournalEffect
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalUiState
import net.neoturbine.seshat.presentation.journal.SnackbarKind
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
import net.neoturbine.seshat.presentation.screens.SettingsScreen
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import net.neoturbine.seshat.presentation.settings.SettingsViewModel

internal data class SeshatNavigationActions(
    val navigateToFeedTab: () -> Unit,
    val navigateToFeedFromLaunch: () -> Unit,
    val navigateToDailyReflectionTab: () -> Unit,
    val navigateToDailyReflectionFromLaunch: () -> Unit,
    val navigateToRollover: () -> Unit,
    val navigateToRolloverFromLaunch: () -> Unit,
    val navigateToArchive: () -> Unit,
    val navigateToSettings: () -> Unit,
    val navigateBack: () -> Unit,
)

internal data class JournalNavigationContent(
    val journalUiState: JournalUiState,
    val captureTextFlow: StateFlow<String>,
    val onJournalIntent: (JournalIntent) -> Unit,
    val feedListState: LazyListState,
    val reflectionListState: LazyListState,
    val windowLayout: SeshatWindowLayout,
)

@Composable
internal fun JournalLifecycleEffect(
    onRefreshClock: () -> Unit,
    onFlushCaptureDraft: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, onRefreshClock, onFlushCaptureDraft) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> onRefreshClock()
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> onFlushCaptureDraft()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
internal fun DismissSnackbarOnNavigationEffect(
    navController: NavHostController,
    snackbarHostState: SnackbarHostState,
) {
    DisposableEffect(navController, snackbarHostState) {
        val listener =
            NavController.OnDestinationChangedListener { _, _, _ ->
                snackbarHostState.currentSnackbarData?.dismiss()
            }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
}

@Composable
internal fun JournalEffectsHost(
    journalEffects: Flow<JournalEffect>,
    snackbarHostState: SnackbarHostState,
    navigateToFeedTab: () -> Unit,
    onJournalIntent: (JournalIntent) -> Unit,
) {
    val currentResources by rememberUpdatedState(LocalResources.current)
    val currentLocale by rememberUpdatedState(LocalLocale.current.platformLocale)
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(journalEffects, lifecycleOwner, navigateToFeedTab, onJournalIntent) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Main.immediate) {
                var activeSnackbarJob: Job? = null
                journalEffects.collect { effect ->
                    if (effect is JournalEffect.DailyReflectionCompleted) {
                        navigateToFeedTab()
                    }
                    activeSnackbarJob?.cancel()
                    activeSnackbarJob =
                        launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            when (effect) {
                                is JournalEffect.ShowUndoSnackbar -> {
                                    val messageRes = effect.kind.toMessageResource()
                                    snackbarHostState.showUndoSnackbar(
                                        currentResources.getString(messageRes),
                                        currentResources.getString(R.string.action_undo),
                                        onJournalIntent,
                                        effect,
                                    )
                                }

                                is JournalEffect.DailyReflectionCompleted -> {
                                    snackbarHostState.showUndoSnackbar(
                                        currentResources.getString(R.string.snackbar_daily_reflection_done),
                                        currentResources.getString(R.string.action_undo),
                                        onJournalIntent,
                                        effect,
                                    )
                                }

                                is JournalEffect.ShowRolloverCompletedSnackbar -> {
                                    val message =
                                        when (effect.mode) {
                                            RolloverMode.MONTHLY_ADVANCE -> {
                                                currentResources.getString(
                                                    R.string.snackbar_rollover_completed,
                                                    formatMonthHeader(effect.targetMonth, currentLocale),
                                                )
                                            }

                                            RolloverMode.LATE_SYNCED_RECOVERY -> {
                                                currentResources.getString(R.string.snackbar_late_synced_reviewed)
                                            }
                                        }
                                    snackbarHostState.showSnackbar(
                                        message = message,
                                        duration = SnackbarDuration.Short,
                                    )
                                }

                                JournalEffect.ShowAlreadyCaughtUpSnackbar -> {
                                    snackbarHostState.showSnackbar(
                                        message =
                                            currentResources.getString(
                                                R.string.snackbar_reflection_already_caught_up,
                                            ),
                                        duration = SnackbarDuration.Short,
                                    )
                                }

                                JournalEffect.ShowRolloverAlreadyCompletedSnackbar -> {
                                    snackbarHostState.showSnackbar(
                                        message =
                                            currentResources.getString(
                                                R.string.snackbar_rollover_already_completed,
                                            ),
                                        duration = SnackbarDuration.Short,
                                    )
                                }

                                JournalEffect.ShowStorageError -> {
                                    snackbarHostState.showSnackbar(
                                        message = currentResources.getString(R.string.snackbar_storage_error),
                                        duration = SnackbarDuration.Short,
                                    )
                                }
                            }
                        }
                }
            }
        }
    }
}

private fun SnackbarKind.toMessageResource(): Int =
    when (this) {
        SnackbarKind.TASK_DONE -> R.string.snackbar_task_done
        SnackbarKind.TASK_REOPENED -> R.string.snackbar_task_reopened
        SnackbarKind.TASK_CROSSED_OUT -> R.string.snackbar_task_crossed_out
        SnackbarKind.TASK_RESTORED -> R.string.snackbar_task_restored
        SnackbarKind.TASK_DELETED -> R.string.snackbar_task_deleted
    }

private suspend fun SnackbarHostState.showUndoSnackbar(
    message: String,
    actionLabel: String,
    onJournalIntent: (JournalIntent) -> Unit,
    effect: JournalEffect,
) {
    val undoAction =
        when (effect) {
            is JournalEffect.ShowUndoSnackbar -> effect.undoAction
            is JournalEffect.DailyReflectionCompleted -> effect.undoAction
            else -> return
        }
    val result =
        showSnackbar(
            message = message,
            actionLabel = actionLabel,
            duration = SnackbarDuration.Short,
        )
    if (result == SnackbarResult.ActionPerformed) {
        onJournalIntent(JournalIntent.PerformUndo(undoAction))
    }
}

@Composable
internal fun rememberSeshatNavigationActions(navController: NavHostController): SeshatNavigationActions {
    val navigateToFeedTab =
        remember(navController) {
            {
                navController.navigate(SeshatRoute.Feed) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    val navigateToFeedFromLaunch =
        remember(navController) {
            {
                navController.popBackStack<SeshatRoute.Feed>(inclusive = false)
                Unit
            }
        }
    val navigateToDailyReflectionTab =
        remember(navController) {
            {
                navController.navigate(SeshatRoute.DailyReflection) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    val navigateToDailyReflectionFromLaunch =
        remember(navController) {
            {
                if (navController.currentDestination?.hasRoute<SeshatRoute.DailyReflection>() != true) {
                    navController.popBackStack<SeshatRoute.Feed>(inclusive = false)
                    navigateToDailyReflectionTab()
                }
            }
        }
    val navigateToRollover =
        remember(navController) {
            { navController.navigate(SeshatRoute.MonthlyReflection) { launchSingleTop = true } }
        }
    val navigateToRolloverFromLaunch =
        remember(navController) {
            {
                if (navController.currentDestination?.hasRoute<SeshatRoute.MonthlyReflection>() != true) {
                    navController.popBackStack<SeshatRoute.Feed>(inclusive = false)
                    navController.navigate(SeshatRoute.MonthlyReflection) { launchSingleTop = true }
                }
            }
        }
    val navigateToArchive =
        remember(navController) {
            { navController.navigate(SeshatRoute.Archive) { launchSingleTop = true } }
        }
    val navigateToSettings =
        remember(navController) {
            { navController.navigate(SeshatRoute.Settings) { launchSingleTop = true } }
        }
    val navigateBack =
        remember(navController) {
            {
                navController.popBackStackIfResumed()
                Unit
            }
        }
    return SeshatNavigationActions(
        navigateToFeedTab = navigateToFeedTab,
        navigateToFeedFromLaunch = navigateToFeedFromLaunch,
        navigateToDailyReflectionTab = navigateToDailyReflectionTab,
        navigateToDailyReflectionFromLaunch = navigateToDailyReflectionFromLaunch,
        navigateToRollover = navigateToRollover,
        navigateToRolloverFromLaunch = navigateToRolloverFromLaunch,
        navigateToArchive = navigateToArchive,
        navigateToSettings = navigateToSettings,
        navigateBack = navigateBack,
    )
}

@Composable
internal fun SeshatNavigationGraph(
    navController: NavHostController,
    viewModelFactory: ViewModelProvider.Factory,
    content: JournalNavigationContent,
    navigationActions: SeshatNavigationActions,
    onSignOut: () -> Unit,
    accountDeletionState: AccountDeletionUiState = AccountDeletionUiState(),
    onDeleteAccount: () -> Unit = {},
    onDismissDeleteAccountError: () -> Unit = {},
) {
    NavHost(
        navController = navController,
        startDestination = SeshatRoute.Feed,
        enterTransition = { SeshatNavTransitions.enterTransition(this) },
        exitTransition = { SeshatNavTransitions.exitTransition(this) },
        popEnterTransition = { SeshatNavTransitions.popEnterTransition(this) },
        popExitTransition = { SeshatNavTransitions.popExitTransition(this) },
        modifier = Modifier.fillMaxSize(),
    ) {
        composable<SeshatRoute.Feed> {
            FeedScreen(
                uiState = content.journalUiState,
                captureTextFlow = content.captureTextFlow,
                onIntent = content.onJournalIntent,
                onOpenRollover = navigationActions.navigateToRollover,
                onOpenDailyReflection = navigationActions.navigateToDailyReflectionTab,
                onOpenArchive = navigationActions.navigateToArchive,
                onOpenSettings = navigationActions.navigateToSettings,
                listState = content.feedListState,
                windowLayout = content.windowLayout,
            )
        }
        composable<SeshatRoute.DailyReflection> {
            DailyReflectionScreen(
                uiState = content.journalUiState,
                onIntent = content.onJournalIntent,
                onOpenArchive = navigationActions.navigateToArchive,
                onOpenSettings = navigationActions.navigateToSettings,
                listState = content.reflectionListState,
                windowLayout = content.windowLayout,
            )
        }
        composable<SeshatRoute.MonthlyReflection> { entry ->
            MonthlyReflectionDestination(
                entry,
                viewModelFactory,
                content.onJournalIntent,
                navController,
                navigationActions,
                content.windowLayout,
            )
        }
        composable<SeshatRoute.Archive> { entry ->
            ArchiveDestination(entry, viewModelFactory, navigationActions)
        }
        composable<SeshatRoute.Settings> { entry ->
            SettingsDestination(
                entry = entry,
                viewModelFactory = viewModelFactory,
                onSignOut = onSignOut,
                accountDeletionState = accountDeletionState,
                onDeleteAccount = onDeleteAccount,
                onDismissDeleteAccountError = onDismissDeleteAccountError,
                navigationActions = navigationActions,
            )
        }
    }
}

@Composable
private fun MonthlyReflectionDestination(
    entry: NavBackStackEntry,
    viewModelFactory: ViewModelProvider.Factory,
    onJournalIntent: (JournalIntent) -> Unit,
    navController: NavHostController,
    navigationActions: SeshatNavigationActions,
    windowLayout: SeshatWindowLayout,
    rolloverViewModel: MonthlyReflectionViewModel =
        viewModel(viewModelStoreOwner = entry, factory = viewModelFactory),
) {
    val rolloverState by rolloverViewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(rolloverViewModel, lifecycleOwner, onJournalIntent) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Main.immediate) {
                rolloverViewModel.effects.collect { effect ->
                    when (effect) {
                        is MonthlyReflectionEffect.RolloverCompleted -> {
                            navController.popBackStack<SeshatRoute.MonthlyReflection>(inclusive = true)
                            onJournalIntent(
                                JournalIntent.NotifyRolloverCompleted(
                                    targetMonth = effect.targetMonth,
                                    mode = effect.mode,
                                ),
                            )
                        }

                        MonthlyReflectionEffect.AlreadyCompletedExternally -> {
                            navController.popBackStack<SeshatRoute.MonthlyReflection>(inclusive = true)
                            onJournalIntent(JournalIntent.NotifyRolloverAlreadyCompleted)
                        }
                    }
                }
            }
        }
    }
    MonthlyReflectionScreen(
        uiState = rolloverState,
        onIntent = rolloverViewModel::onIntent,
        onNavigateBack = navigationActions.navigateBack,
        windowLayout = windowLayout,
    )
}

@Composable
private fun ArchiveDestination(
    entry: NavBackStackEntry,
    viewModelFactory: ViewModelProvider.Factory,
    navigationActions: SeshatNavigationActions,
    archiveViewModel: ArchiveViewModel = viewModel(viewModelStoreOwner = entry, factory = viewModelFactory),
) {
    val archiveState by archiveViewModel.uiState.collectAsStateWithLifecycle()
    ArchiveListDetailScreen(
        uiState = archiveState,
        onNavigateBack = navigationActions.navigateBack,
        onRetry = { archiveViewModel.onIntent(ArchiveIntent.RetryLoad) },
        detailPane = { yearMonth, showBack, onBack ->
            ArchiveMonthPane(
                entry = entry,
                yearMonth = yearMonth,
                viewModelFactory = viewModelFactory,
                showBack = showBack,
                onBack = onBack,
                onReviewOpenTasks = navigationActions.navigateToRollover,
            )
        },
    )
}

@Composable
private fun ArchiveMonthPane(
    entry: NavBackStackEntry,
    yearMonth: java.time.YearMonth,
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
        yearMonth = monthState.yearMonth,
        detail = monthState.detail,
        isLoading = monthState.isLoading,
        hasLoadError = monthState.hasLoadError,
        hasOpenTasks = monthState.hasOpenTasks,
        onReviewOpenTasks = onReviewOpenTasks,
        onRetry = { archiveMonthViewModel.onIntent(ArchiveMonthIntent.RetryLoad) },
        onNavigateBack = if (showBack) onBack else null,
    )
}

@Composable
private fun SettingsDestination(
    entry: NavBackStackEntry,
    viewModelFactory: ViewModelProvider.Factory,
    onSignOut: () -> Unit,
    accountDeletionState: AccountDeletionUiState,
    onDeleteAccount: () -> Unit,
    onDismissDeleteAccountError: () -> Unit,
    navigationActions: SeshatNavigationActions,
    settingsViewModel: SettingsViewModel = viewModel(viewModelStoreOwner = entry, factory = viewModelFactory),
) {
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    SettingsScreen(
        uiState = settingsState,
        onIntent = settingsViewModel::onIntent,
        onNavigateBack = navigationActions.navigateBack,
        onSignOut = onSignOut,
        accountDeletionState = accountDeletionState,
        onDeleteAccount = onDeleteAccount,
        onDismissDeleteAccountError = onDismissDeleteAccountError,
    )
}
