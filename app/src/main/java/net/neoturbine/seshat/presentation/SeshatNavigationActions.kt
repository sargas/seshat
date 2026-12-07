package net.neoturbine.seshat.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.archive.ArchiveIntent
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.journal.JournalEffect
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalUiState
import net.neoturbine.seshat.presentation.journal.SnackbarKind
import net.neoturbine.seshat.presentation.navigation.SeshatNavTransitions
import net.neoturbine.seshat.presentation.navigation.SeshatRoute
import net.neoturbine.seshat.presentation.navigation.parseArchiveYearMonthOrNull
import net.neoturbine.seshat.presentation.navigation.popBackStackIfResumed
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionEffect
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModel
import net.neoturbine.seshat.presentation.screens.ArchiveListScreen
import net.neoturbine.seshat.presentation.screens.ArchiveMonthScreen
import net.neoturbine.seshat.presentation.screens.DailyReflectionScreen
import net.neoturbine.seshat.presentation.screens.FeedScreen
import net.neoturbine.seshat.presentation.screens.MonthlyReflectionScreen
import net.neoturbine.seshat.presentation.screens.SettingsScreen
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import net.neoturbine.seshat.presentation.settings.SettingsViewModel
import java.time.YearMonth

internal data class SeshatNavigationActions(
    val navigateToFeedTab: () -> Unit,
    val navigateToDailyReflectionTab: () -> Unit,
    val navigateToRollover: () -> Unit,
    val navigateToArchive: () -> Unit,
    val navigateToArchiveMonth: (YearMonth) -> Unit,
    val navigateToSettings: () -> Unit,
    val navigateBack: () -> Unit,
)

internal data class JournalNavigationContent(
    val journalUiState: JournalUiState,
    val captureTextFlow: StateFlow<String>,
    val onJournalIntent: (JournalIntent) -> Unit,
    val feedListState: LazyListState,
    val reflectionListState: LazyListState,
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
                                    snackbarHostState.showSnackbar(
                                        message =
                                            currentResources.getString(
                                                R.string.snackbar_rollover_completed,
                                                formatMonthHeader(effect.targetMonth, currentLocale),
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
    val navigateToRollover =
        remember(navController) {
            { navController.navigate(SeshatRoute.MonthlyReflection) { launchSingleTop = true } }
        }
    val navigateToArchive =
        remember(navController) {
            { navController.navigate(SeshatRoute.Archive) { launchSingleTop = true } }
        }
    val navigateToArchiveMonth =
        remember(navController) {
            { month: YearMonth ->
                navController.navigate(SeshatRoute.ArchiveMonth.from(month)) {
                    launchSingleTop = true
                }
            }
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
        navigateToFeedTab,
        navigateToDailyReflectionTab,
        navigateToRollover,
        navigateToArchive,
        navigateToArchiveMonth,
        navigateToSettings,
        navigateBack,
    )
}

@Composable
internal fun SeshatBottomNavigationBar(
    currentDestination: NavDestination?,
    feedListState: LazyListState,
    reflectionListState: LazyListState,
    navigationActions: SeshatNavigationActions,
) {
    val colorScheme = MaterialTheme.colorScheme
    val coroutineScope = rememberCoroutineScope()
    val feedSelected = currentDestination?.hierarchy?.any { it.hasRoute<SeshatRoute.Feed>() } == true
    val reflectionSelected = currentDestination?.hierarchy?.any { it.hasRoute<SeshatRoute.DailyReflection>() } == true
    NavigationBar(containerColor = colorScheme.surfaceContainerLow, tonalElevation = 0.dp) {
        NavigationTabItem(
            selected = feedSelected,
            icon = ImageVector.vectorResource(R.drawable.ic_format_list_bulleted),
            label = R.string.nav_feed,
            testTag = "nav_tab_feed",
            onNavigate = navigationActions.navigateToFeedTab,
            onReselect = {
                if (feedListState.canScrollBackward) coroutineScope.launch { feedListState.animateScrollToItem(0) }
            },
        )
        NavigationTabItem(
            selected = reflectionSelected,
            icon =
                ImageVector.vectorResource(
                    if (reflectionSelected) R.drawable.ic_menu_book_filled else R.drawable.ic_menu_book_outlined,
                ),
            label = R.string.nav_reflection,
            testTag = "nav_tab_reflection",
            onNavigate = navigationActions.navigateToDailyReflectionTab,
            onReselect = {
                if (reflectionListState.canScrollBackward) {
                    coroutineScope.launch { reflectionListState.animateScrollToItem(0) }
                }
            },
        )
    }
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
            FeedDestination(content, navigationActions)
        }
        composable<SeshatRoute.DailyReflection> {
            DailyReflectionDestination(content, navigationActions)
        }
        composable<SeshatRoute.MonthlyReflection> { entry ->
            MonthlyReflectionDestination(
                entry,
                viewModelFactory,
                content.onJournalIntent,
                navController,
                navigationActions,
            )
        }
        composable<SeshatRoute.Archive> { entry ->
            ArchiveListDestination(entry, viewModelFactory, navigationActions)
        }
        composable<SeshatRoute.ArchiveMonth> { entry ->
            ArchiveMonthDestination(entry, viewModelFactory, navController, navigationActions)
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
private fun FeedDestination(
    content: JournalNavigationContent,
    navigationActions: SeshatNavigationActions,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        FeedScreen(
            uiState = content.journalUiState,
            captureTextFlow = content.captureTextFlow,
            onIntent = content.onJournalIntent,
            onOpenRollover = navigationActions.navigateToRollover,
            onOpenDailyReflection = navigationActions.navigateToDailyReflectionTab,
            onOpenArchive = navigationActions.navigateToArchive,
            onOpenSettings = navigationActions.navigateToSettings,
            listState = content.feedListState,
        )
    }
}

@Composable
private fun DailyReflectionDestination(
    content: JournalNavigationContent,
    navigationActions: SeshatNavigationActions,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        DailyReflectionScreen(
            uiState = content.journalUiState,
            onIntent = content.onJournalIntent,
            onOpenArchive = navigationActions.navigateToArchive,
            onOpenSettings = navigationActions.navigateToSettings,
            listState = content.reflectionListState,
        )
    }
}

@Composable
private fun MonthlyReflectionDestination(
    entry: NavBackStackEntry,
    viewModelFactory: ViewModelProvider.Factory,
    onJournalIntent: (JournalIntent) -> Unit,
    navController: NavHostController,
    navigationActions: SeshatNavigationActions,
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
                            onJournalIntent(JournalIntent.NotifyRolloverCompleted(effect.targetMonth))
                        }
                    }
                }
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        MonthlyReflectionScreen(rolloverState, rolloverViewModel::onIntent, navigationActions.navigateBack)
    }
}

@Composable
private fun ArchiveListDestination(
    entry: NavBackStackEntry,
    viewModelFactory: ViewModelProvider.Factory,
    navigationActions: SeshatNavigationActions,
    archiveViewModel: ArchiveViewModel = viewModel(viewModelStoreOwner = entry, factory = viewModelFactory),
) {
    val archiveState by archiveViewModel.uiState.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        ArchiveListScreen(
            uiState = archiveState,
            onSelectMonth = navigationActions.navigateToArchiveMonth,
            onNavigateBack = navigationActions.navigateBack,
            onRetry = { archiveViewModel.onIntent(ArchiveIntent.RetryLoad) },
        )
    }
}

@Composable
private fun ArchiveMonthDestination(
    entry: NavBackStackEntry,
    viewModelFactory: ViewModelProvider.Factory,
    navController: NavHostController,
    navigationActions: SeshatNavigationActions,
    archiveEntry: NavBackStackEntry =
        remember(entry) {
            runCatching { navController.getBackStackEntry<SeshatRoute.Archive>() }.getOrDefault(entry)
        },
    archiveViewModel: ArchiveViewModel = viewModel(viewModelStoreOwner = archiveEntry, factory = viewModelFactory),
) {
    val route = entry.toRoute<SeshatRoute.ArchiveMonth>()
    val parsedMonth = remember(route.yearMonth) { parseArchiveYearMonthOrNull(route.yearMonth) }
    if (parsedMonth == null) {
        SideEffect(entry.id) {
            if (!navController.popBackStack()) {
                navController.navigate(SeshatRoute.Feed) {
                    popUpTo(0) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
        return
    }
    val archiveState by archiveViewModel.uiState.collectAsStateWithLifecycle()
    SideEffect(parsedMonth) { archiveViewModel.onIntent(ArchiveIntent.SelectMonth(parsedMonth)) }
    DisposableEffect(archiveViewModel, parsedMonth) {
        onDispose {
            val stillOnArchiveMonth =
                navController.currentBackStackEntry?.destination?.hasRoute<SeshatRoute.ArchiveMonth>() == true
            if (!stillOnArchiveMonth) archiveViewModel.onIntent(ArchiveIntent.ClearSelectedMonth)
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        ArchiveMonthScreen(
            yearMonth = parsedMonth,
            detail = archiveState.selectedMonthDetail?.takeIf { it.yearMonth == parsedMonth },
            isLoading = archiveState.isLoadingDetail,
            hasLoadError = archiveState.hasDetailLoadError,
            onRetry = { archiveViewModel.onIntent(ArchiveIntent.RetryLoad) },
            onNavigateBack = navigationActions.navigateBack,
        )
    }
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
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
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
}
