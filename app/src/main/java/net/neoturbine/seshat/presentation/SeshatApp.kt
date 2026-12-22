package net.neoturbine.seshat.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItemColors
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScope
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.AppLaunchRequest
import net.neoturbine.seshat.domain.model.AppLaunchTarget
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.presentation.adaptive.rememberSeshatWindowLayout
import net.neoturbine.seshat.presentation.components.TaskEditorBottomSheet
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalUiState
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.presentation.navigation.SeshatRoute
import net.neoturbine.seshat.presentation.navigation.isTopLevelTab
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState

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
    accountDeletionState: AccountDeletionUiState = AccountDeletionUiState(),
    onDeleteAccount: () -> Unit = {},
    onDismissDeleteAccountError: () -> Unit = {},
    navController: NavHostController = rememberNavController(),
    launchRequest: AppLaunchRequest? = null,
    onLaunchRequestHandled: (Long) -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val feedListState = rememberLazyListState()
    val reflectionListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val journalUiState by viewModel.uiState.collectAsStateWithLifecycle()
    val captureTextFlow = viewModel.captureText
    val onJournalIntent = remember(viewModel) { viewModel::onIntent }
    val refreshClock = remember(viewModel) { { viewModel.onIntent(JournalIntent.RefreshClock) } }
    val flushCaptureDraft = remember(viewModel) { { viewModel.onIntent(JournalIntent.FlushCaptureDraft) } }
    JournalLifecycleEffect(
        onRefreshClock = refreshClock,
        onFlushCaptureDraft = flushCaptureDraft,
    )

    val navigationActions = rememberSeshatNavigationActions(navController)
    DismissSnackbarOnNavigationEffect(navController, snackbarHostState)
    JournalEffectsHost(viewModel.effects, snackbarHostState, navigationActions.navigateToFeedTab, onJournalIntent)
    HandleLaunchRequestEffect(
        launchRequest = launchRequest,
        journalUiState = journalUiState,
        navigationActions = navigationActions,
        onJournalIntent = onJournalIntent,
        onLaunchRequestHandled = onLaunchRequestHandled,
    )

    val windowLayout = rememberSeshatWindowLayout()
    val navigationContent =
        JournalNavigationContent(
            journalUiState = journalUiState,
            captureTextFlow = captureTextFlow,
            onJournalIntent = onJournalIntent,
            feedListState = feedListState,
            reflectionListState = reflectionListState,
            windowLayout = windowLayout,
        )

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val showTopLevelNav = currentDestination == null || currentDestination.isTopLevelTab()
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val layoutType =
        if (!showTopLevelNav) {
            NavigationSuiteType.None
        } else if (windowLayout.isWidthMediumOrWider && !adaptiveInfo.windowPosture.isTabletop) {
            NavigationSuiteType.NavigationRail
        } else {
            NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(adaptiveInfo)
        }

    SeshatAdaptiveScaffold(
        modifier = modifier,
        layoutType = layoutType,
        currentDestination = currentDestination,
        snackbarHostState = snackbarHostState,
        navigationActions = navigationActions,
        navigationContent = navigationContent,
        coroutineScope = coroutineScope,
    ) {
        SeshatNavigationGraph(
            navController = navController,
            viewModelFactory = viewModelFactory,
            content = navigationContent,
            navigationActions = navigationActions,
            onSignOut = onSignOut,
            accountDeletionState = accountDeletionState,
            onDeleteAccount = onDeleteAccount,
            onDismissDeleteAccountError = onDismissDeleteAccountError,
        )
    }

    JournalTaskEditorHost(
        editingTaskFlow = viewModel.editingTask,
        onIntent = onJournalIntent,
    )
}

@Composable
private fun SeshatAdaptiveScaffold(
    layoutType: NavigationSuiteType,
    currentDestination: NavDestination?,
    snackbarHostState: SnackbarHostState,
    navigationActions: SeshatNavigationActions,
    navigationContent: JournalNavigationContent,
    coroutineScope: CoroutineScope,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val itemColors = rememberNavigationSuiteItemColors()

    NavigationSuiteScaffold(
        modifier = modifier.fillMaxSize(),
        layoutType = layoutType,
        containerColor = colorScheme.background,
        contentColor = colorScheme.onBackground,
        navigationSuiteColors =
            NavigationSuiteDefaults.colors(
                navigationBarContainerColor = colorScheme.surfaceContainerLow,
                navigationRailContainerColor = colorScheme.surfaceContainerLow,
            ),
        navigationSuiteItems = {
            topLevelNavigationItems(
                currentDestination = currentDestination,
                feedListState = navigationContent.feedListState,
                reflectionListState = navigationContent.reflectionListState,
                navigationActions = navigationActions,
                coroutineScope = coroutineScope,
                itemColors = itemColors,
            )
        },
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState)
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
                content()
            }
        }
    }
}

@Composable
private fun rememberNavigationSuiteItemColors(): NavigationSuiteItemColors {
    val colorScheme = MaterialTheme.colorScheme
    return NavigationSuiteDefaults.itemColors(
        navigationBarItemColors =
            NavigationBarItemDefaults.colors(
                selectedIconColor = colorScheme.onPrimaryContainer,
                selectedTextColor = colorScheme.onSurface,
                indicatorColor = colorScheme.primaryContainer,
                unselectedIconColor = colorScheme.onSurfaceVariant,
                unselectedTextColor = colorScheme.onSurfaceVariant,
            ),
        navigationRailItemColors =
            NavigationRailItemDefaults.colors(
                selectedIconColor = colorScheme.onPrimaryContainer,
                selectedTextColor = colorScheme.onSurface,
                indicatorColor = colorScheme.primaryContainer,
                unselectedIconColor = colorScheme.onSurfaceVariant,
                unselectedTextColor = colorScheme.onSurfaceVariant,
            ),
    )
}

private fun NavigationSuiteScope.topLevelNavigationItems(
    currentDestination: NavDestination?,
    feedListState: LazyListState,
    reflectionListState: LazyListState,
    navigationActions: SeshatNavigationActions,
    coroutineScope: CoroutineScope,
    itemColors: NavigationSuiteItemColors,
) {
    val feedSelected = currentDestination?.hierarchy?.any { it.hasRoute<SeshatRoute.Feed>() } == true
    val reflectionSelected = currentDestination?.hierarchy?.any { it.hasRoute<SeshatRoute.DailyReflection>() } == true

    navigationSuiteTabItem(
        selected = feedSelected,
        iconRes = R.drawable.ic_format_list_bulleted,
        labelRes = R.string.nav_feed,
        testTag = "nav_tab_feed",
        itemColors = itemColors,
        onNavigate = navigationActions.navigateToFeedTab,
        onReselect = {
            if (feedListState.canScrollBackward) {
                coroutineScope.launch { feedListState.animateScrollToItem(0) }
            }
        },
    )
    navigationSuiteTabItem(
        selected = reflectionSelected,
        iconRes = if (reflectionSelected) R.drawable.ic_menu_book_filled else R.drawable.ic_menu_book_outlined,
        labelRes = R.string.nav_reflection,
        testTag = "nav_tab_reflection",
        itemColors = itemColors,
        onNavigate = navigationActions.navigateToDailyReflectionTab,
        onReselect = {
            if (reflectionListState.canScrollBackward) {
                coroutineScope.launch { reflectionListState.animateScrollToItem(0) }
            }
        },
    )
}

private fun NavigationSuiteScope.navigationSuiteTabItem(
    selected: Boolean,
    iconRes: Int,
    labelRes: Int,
    testTag: String,
    itemColors: NavigationSuiteItemColors,
    onNavigate: () -> Unit,
    onReselect: () -> Unit,
) {
    item(
        selected = selected,
        onClick = { if (selected) onReselect() else onNavigate() },
        icon = { Icon(imageVector = ImageVector.vectorResource(iconRes), contentDescription = null) },
        label = {
            Text(
                text = stringResource(labelRes),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        },
        colors = itemColors,
        modifier = Modifier.testTag(testTag),
    )
}

@Composable
private fun HandleLaunchRequestEffect(
    launchRequest: AppLaunchRequest?,
    journalUiState: JournalUiState,
    navigationActions: SeshatNavigationActions,
    onJournalIntent: (JournalIntent) -> Unit,
    onLaunchRequestHandled: (Long) -> Unit,
) {
    var lastHandledRequestId by rememberSaveable { mutableLongStateOf(0L) }
    var triggeredRequestId by remember { mutableLongStateOf(0L) }
    var requiredRefreshGeneration by remember { mutableLongStateOf(0L) }

    val currentUiState by rememberUpdatedState(journalUiState)
    val currentNavActions by rememberUpdatedState(navigationActions)
    val currentOnIntent by rememberUpdatedState(onJournalIntent)
    val currentOnHandled by rememberUpdatedState(onLaunchRequestHandled)

    LaunchedEffect(
        launchRequest,
        journalUiState.isLoading,
        journalUiState.hasLoadError,
        journalUiState.clockRefreshGeneration,
        journalUiState.reflectionStatus,
    ) {
        val request = launchRequest ?: return@LaunchedEffect
        if (request.id == lastHandledRequestId) return@LaunchedEffect
        if (request.target != AppLaunchTarget.REFLECTION) {
            lastHandledRequestId = request.id
            currentOnHandled(request.id)
            return@LaunchedEffect
        }

        val state = currentUiState
        if (!state.isLoading && state.hasLoadError) {
            lastHandledRequestId = request.id
            currentOnHandled(request.id)
            return@LaunchedEffect
        }

        if (triggeredRequestId != request.id) {
            triggeredRequestId = request.id
            requiredRefreshGeneration = state.clockRefreshGeneration + 1L
            currentOnIntent(JournalIntent.RefreshClock)
            return@LaunchedEffect
        }

        if (state.isLoading || state.clockRefreshGeneration < requiredRefreshGeneration) {
            return@LaunchedEffect
        }

        lastHandledRequestId = request.id
        currentOnHandled(request.id)

        when (state.reflectionStatus) {
            ReflectionStatus.MONTHLY_PENDING -> {
                currentNavActions.navigateToRolloverFromLaunch()
            }

            ReflectionStatus.DAILY_PENDING -> {
                currentNavActions.navigateToDailyReflectionFromLaunch()
            }

            ReflectionStatus.CLEAR -> {
                currentNavActions.navigateToFeedFromLaunch()
                currentOnIntent(JournalIntent.NotifyAlreadyCaughtUp)
            }
        }
    }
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
