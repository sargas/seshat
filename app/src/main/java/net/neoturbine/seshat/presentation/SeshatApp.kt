package net.neoturbine.seshat.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.presentation.archive.ArchiveIntent
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.components.TaskEditorBottomSheet
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.journal.JournalEffect
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.presentation.journal.SnackbarKind
import net.neoturbine.seshat.presentation.navigation.SeshatNavTransitions
import net.neoturbine.seshat.presentation.navigation.SeshatRoute
import net.neoturbine.seshat.presentation.navigation.isTopLevelTab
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
import net.neoturbine.seshat.presentation.settings.SettingsViewModel

@Composable
fun SeshatApp(
    viewModelFactory: ViewModelProvider.Factory,
    modifier: Modifier = Modifier,
    journalViewModelKey: String? = null,
    viewModel: JournalViewModel =
        viewModel(
            key = journalViewModelKey,
            factory = viewModelFactory,
        ),
    onSignOut: () -> Unit = {},
    navController: NavHostController = rememberNavController(),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val feedListState = rememberLazyListState()
    val reflectionListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val resources = LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Re-evaluate date and pending month rollover whenever returning to foreground
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    viewModel.onIntent(JournalIntent.RefreshClock)
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val navigateToFeedTab =
        remember(navController) {
            {
                navController.navigate(SeshatRoute.Feed) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    val navigateToDailyReflectionTab =
        remember(navController) {
            {
                navController.navigate(SeshatRoute.DailyReflection) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    val navigateToRollover =
        remember(navController) {
            {
                navController.navigate(SeshatRoute.MonthlyReflection) {
                    launchSingleTop = true
                }
            }
        }
    val navigateToArchive =
        remember(navController) {
            {
                navController.navigate(SeshatRoute.Archive) {
                    launchSingleTop = true
                }
            }
        }
    val navigateToSettings =
        remember(navController) {
            {
                navController.navigate(SeshatRoute.Settings) {
                    launchSingleTop = true
                }
            }
        }
    val navigateBack =
        remember(navController) {
            {
                navController.popBackStackIfResumed()
                Unit
            }
        }

    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Main.immediate) {
                var activeSnackbarJob: Job? = null
                viewModel.effects.collect { effect ->
                    activeSnackbarJob?.cancel()
                    activeSnackbarJob =
                        launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            when (effect) {
                                is JournalEffect.ShowUndoSnackbar -> {
                                    val messageRes =
                                        when (effect.kind) {
                                            SnackbarKind.TASK_DONE -> R.string.snackbar_task_done
                                            SnackbarKind.TASK_REOPENED -> R.string.snackbar_task_reopened
                                            SnackbarKind.TASK_CROSSED_OUT -> R.string.snackbar_task_crossed_out
                                            SnackbarKind.TASK_RESTORED -> R.string.snackbar_task_restored
                                            SnackbarKind.TASK_DELETED -> R.string.snackbar_task_deleted
                                        }
                                    val result =
                                        snackbarHostState.showSnackbar(
                                            message = resources.getString(messageRes),
                                            actionLabel = resources.getString(R.string.action_undo),
                                            duration = SnackbarDuration.Short,
                                        )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        viewModel.onIntent(JournalIntent.PerformUndo(effect.undoAction))
                                    }
                                }

                                is JournalEffect.DailyReflectionCompleted -> {
                                    navigateToFeedTab()
                                    val result =
                                        snackbarHostState.showSnackbar(
                                            message = resources.getString(R.string.snackbar_daily_reflection_done),
                                            actionLabel = resources.getString(R.string.action_undo),
                                            duration = SnackbarDuration.Short,
                                        )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        viewModel.onIntent(JournalIntent.PerformUndo(effect.undoAction))
                                    }
                                }

                                is JournalEffect.ShowRolloverCompletedSnackbar -> {
                                    snackbarHostState.showSnackbar(
                                        message =
                                            resources.getString(
                                                R.string.snackbar_rollover_completed,
                                                formatMonthHeader(effect.targetMonth),
                                            ),
                                        duration = SnackbarDuration.Short,
                                    )
                                }

                                JournalEffect.ShowStorageError -> {
                                    snackbarHostState.showSnackbar(
                                        message = resources.getString(R.string.snackbar_storage_error),
                                        duration = SnackbarDuration.Short,
                                    )
                                }
                            }
                        }
                }
            }
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val showBottomBar = currentDestination == null || currentDestination.isTopLevelTab()
    val colorScheme = MaterialTheme.colorScheme

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState)
        },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = colorScheme.surfaceContainerLow,
                    tonalElevation = 0.dp,
                ) {
                    val feedSelected =
                        currentDestination?.hierarchy?.any {
                            it.hasRoute<SeshatRoute.Feed>()
                        } == true
                    NavigationBarItem(
                        selected = feedSelected,
                        onClick = {
                            if (feedSelected) {
                                if (feedListState.canScrollBackward) {
                                    coroutineScope.launch {
                                        feedListState.animateScrollToItem(0)
                                    }
                                }
                            } else {
                                navigateToFeedTab()
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = ImageVector.vectorResource(R.drawable.ic_format_list_bulleted),
                                contentDescription = null,
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.nav_feed),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        },
                        colors =
                            NavigationBarItemDefaults.colors(
                                selectedIconColor = colorScheme.onPrimaryContainer,
                                selectedTextColor = colorScheme.onSurface,
                                indicatorColor = colorScheme.primaryContainer,
                                unselectedIconColor = colorScheme.onSurfaceVariant,
                                unselectedTextColor = colorScheme.onSurfaceVariant,
                            ),
                        modifier = Modifier.testTag("nav_tab_feed"),
                    )

                    val reflectionSelected =
                        currentDestination?.hierarchy?.any {
                            it.hasRoute<SeshatRoute.DailyReflection>()
                        } == true
                    NavigationBarItem(
                        selected = reflectionSelected,
                        onClick = {
                            if (reflectionSelected) {
                                if (reflectionListState.canScrollBackward) {
                                    coroutineScope.launch {
                                        reflectionListState.animateScrollToItem(0)
                                    }
                                }
                            } else {
                                navigateToDailyReflectionTab()
                            }
                        },
                        icon = {
                            Icon(
                                imageVector =
                                    ImageVector.vectorResource(
                                        if (reflectionSelected) {
                                            R.drawable.ic_menu_book_filled
                                        } else {
                                            R.drawable.ic_menu_book_outlined
                                        },
                                    ),
                                contentDescription = null,
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.nav_reflection),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        },
                        colors =
                            NavigationBarItemDefaults.colors(
                                selectedIconColor = colorScheme.onPrimaryContainer,
                                selectedTextColor = colorScheme.onSurface,
                                indicatorColor = colorScheme.primaryContainer,
                                unselectedIconColor = colorScheme.onSurfaceVariant,
                                unselectedTextColor = colorScheme.onSurfaceVariant,
                            ),
                        modifier = Modifier.testTag("nav_tab_reflection"),
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
            contentAlignment = Alignment.TopCenter,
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
                    val feedUiState by viewModel.uiState.collectAsStateWithLifecycle()
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        FeedScreen(
                            uiState = feedUiState,
                            captureTextFlow = viewModel.captureText,
                            onIntent = viewModel::onIntent,
                            onOpenRollover = navigateToRollover,
                            onOpenDailyReflection = navigateToDailyReflectionTab,
                            onOpenArchive = navigateToArchive,
                            onOpenSettings = navigateToSettings,
                            listState = feedListState,
                        )
                    }
                }

                composable<SeshatRoute.DailyReflection> {
                    val reflectionUiState by viewModel.uiState.collectAsStateWithLifecycle()
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        DailyReflectionScreen(
                            uiState = reflectionUiState,
                            onIntent = viewModel::onIntent,
                            onOpenArchive = navigateToArchive,
                            onOpenSettings = navigateToSettings,
                            listState = reflectionListState,
                        )
                    }
                }

                composable<SeshatRoute.MonthlyReflection> { backStackEntry ->
                    val rolloverViewModel: MonthlyReflectionViewModel =
                        viewModel(
                            viewModelStoreOwner = backStackEntry,
                            factory = viewModelFactory,
                        )
                    val rolloverState by rolloverViewModel.uiState.collectAsStateWithLifecycle()

                    val rolloverLifecycleOwner = LocalLifecycleOwner.current
                    LaunchedEffect(rolloverViewModel, rolloverLifecycleOwner) {
                        rolloverLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                            withContext(Dispatchers.Main.immediate) {
                                rolloverViewModel.effects.collect { effect ->
                                    when (effect) {
                                        is MonthlyReflectionEffect.RolloverCompleted -> {
                                            viewModel.onIntent(
                                                JournalIntent.NotifyRolloverCompleted(effect.targetMonth),
                                            )
                                            navController.popBackStack<SeshatRoute.MonthlyReflection>(inclusive = true)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        MonthlyReflectionScreen(
                            uiState = rolloverState,
                            onIntent = rolloverViewModel::onIntent,
                            onNavigateBack = navigateBack,
                        )
                    }
                }

                composable<SeshatRoute.Archive> { backStackEntry ->
                    val archiveViewModel: ArchiveViewModel =
                        viewModel(
                            viewModelStoreOwner = backStackEntry,
                            factory = viewModelFactory,
                        )
                    val archiveState by archiveViewModel.uiState.collectAsStateWithLifecycle()

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        ArchiveListScreen(
                            uiState = archiveState,
                            onSelectMonth = { selectedMonth ->
                                navController.navigate(SeshatRoute.ArchiveMonth.from(selectedMonth)) {
                                    launchSingleTop = true
                                }
                            },
                            onNavigateBack = navigateBack,
                            onRetry = { archiveViewModel.onIntent(ArchiveIntent.RetryLoad) },
                        )
                    }
                }

                composable<SeshatRoute.ArchiveMonth> { backStackEntry ->
                    val route = backStackEntry.toRoute<SeshatRoute.ArchiveMonth>()
                    val parsedMonth =
                        remember(route.yearMonth) {
                            parseArchiveYearMonthOrNull(route.yearMonth)
                        }

                    // Safe invalid-route guard: pop malformed month parameters instead of showing a blank screen.
                    if (parsedMonth == null) {
                        SideEffect(backStackEntry.id) {
                            if (!navController.popBackStack()) {
                                navController.navigate(SeshatRoute.Feed) {
                                    popUpTo(0) { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        }
                        return@composable
                    }

                    val archiveEntry =
                        remember(backStackEntry) {
                            runCatching { navController.getBackStackEntry<SeshatRoute.Archive>() }
                                .getOrDefault(backStackEntry)
                        }
                    val archiveViewModel: ArchiveViewModel =
                        viewModel(
                            viewModelStoreOwner = archiveEntry,
                            factory = viewModelFactory,
                        )
                    val archiveState by archiveViewModel.uiState.collectAsStateWithLifecycle()

                    SideEffect(parsedMonth) {
                        archiveViewModel.onIntent(ArchiveIntent.SelectMonth(parsedMonth))
                    }

                    DisposableEffect(archiveViewModel, parsedMonth) {
                        onDispose {
                            val stillOnArchiveMonth =
                                navController.currentBackStackEntry
                                    ?.destination
                                    ?.hasRoute<SeshatRoute.ArchiveMonth>() == true
                            if (!stillOnArchiveMonth) {
                                archiveViewModel.onIntent(ArchiveIntent.ClearSelectedMonth)
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        ArchiveMonthScreen(
                            yearMonth = parsedMonth,
                            detail = archiveState.selectedMonthDetail,
                            isLoading = archiveState.isLoadingDetail,
                            hasLoadError = archiveState.hasDetailLoadError,
                            onRetry = { archiveViewModel.onIntent(ArchiveIntent.RetryLoad) },
                            onNavigateBack = navigateBack,
                        )
                    }
                }

                composable<SeshatRoute.Settings> { backStackEntry ->
                    val settingsViewModel: SettingsViewModel =
                        viewModel(
                            viewModelStoreOwner = backStackEntry,
                            factory = viewModelFactory,
                        )
                    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        SettingsScreen(
                            uiState = settingsState,
                            onIntent = settingsViewModel::onIntent,
                            onNavigateBack = navigateBack,
                            onSignOut = onSignOut,
                        )
                    }
                }
            }
        }
    }

    JournalTaskEditorHost(
        editingTaskFlow = viewModel.editingTask,
        onIntent = viewModel::onIntent,
    )
}

@Composable
private fun JournalTaskEditorHost(
    editingTaskFlow: StateFlow<Task?>,
    onIntent: (JournalIntent) -> Unit,
) {
    val editingTask by editingTaskFlow.collectAsStateWithLifecycle()
    editingTask?.let { task ->
        TaskEditorBottomSheet(
            task = task,
            onDismiss = { onIntent(JournalIntent.DismissTaskEditor) },
            onSave = { newTitle, targetDate ->
                onIntent(
                    JournalIntent.SaveTaskEdits(
                        taskId = task.id,
                        newTitle = newTitle,
                        targetDate = targetDate,
                    ),
                )
            },
            onToggleCrossOut = {
                onIntent(JournalIntent.ToggleTaskCrossedOut(task.id))
            },
            onDelete = {
                onIntent(JournalIntent.DeleteTask(task.id))
            },
        )
    }
}
