package net.neoturbine.seshat.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.flow.StateFlow
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.AppLaunchRequest
import net.neoturbine.seshat.domain.model.AppLaunchTarget
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.presentation.adaptive.rememberSeshatWindowLayout
import net.neoturbine.seshat.presentation.components.TaskEditorBottomSheet
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalUiState
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.presentation.settings.AccountManagementActions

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
    accountManagement: AccountManagementActions = AccountManagementActions(),
    navController: NavHostController = rememberNavController(),
    launchRequest: AppLaunchRequest? = null,
    onConsumeLaunchRequest: (Long) -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val snackbarController = rememberSeshatSnackbarController(snackbarHostState, coroutineScope)
    val navigator = rememberSeshatNavigator(navController)
    val journalUiState by viewModel.uiState.collectAsStateWithLifecycle()
    val captureTextFlow = viewModel.captureText
    val onJournalIntent = remember(viewModel) { viewModel::onIntent }

    ResumePauseLifecycleEffect(
        onResume = { onJournalIntent(JournalIntent.RefreshClock) },
        onPauseOrStop = { onJournalIntent(JournalIntent.FlushCaptureDraft) },
    )
    DismissSnackbarOnNavigationEffect(navController, snackbarController)
    JournalEffectsHost(
        journalEffects = viewModel.effects,
        snackbarController = snackbarController,
        onPopDailyReflection = navigator::popDailyReflection,
        onJournalIntent = onJournalIntent,
    )

    val windowLayout = rememberSeshatWindowLayout()
    val navigationContent =
        JournalNavigationContent(
            journalUiState = journalUiState,
            captureTextFlow = captureTextFlow,
            onJournalIntent = onJournalIntent,
            windowLayout = windowLayout,
        )

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val colorScheme = MaterialTheme.colorScheme

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colorScheme.background,
        contentColor = colorScheme.onBackground,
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
            SeshatNavigationGraph(
                navController = navController,
                viewModelFactory = viewModelFactory,
                content = navigationContent,
                navigator = navigator,
                snackbarController = snackbarController,
                accountManagement = accountManagement,
            )
        }
    }

    HandleLaunchRequestEffect(
        launchRequest = launchRequest,
        isNavGraphReady = navBackStackEntry?.destination != null,
        refreshClockAndAwaitState = viewModel::refreshClockAndAwaitState,
        navigator = navigator,
        snackbarController = snackbarController,
        onConsumeLaunchRequest = onConsumeLaunchRequest,
    )

    JournalTaskEditorHost(
        editingTaskFlow = viewModel.editingTask,
        onIntent = onJournalIntent,
    )
}

@Composable
private fun HandleLaunchRequestEffect(
    launchRequest: AppLaunchRequest?,
    isNavGraphReady: Boolean,
    refreshClockAndAwaitState: suspend () -> JournalUiState,
    navigator: SeshatNavigator,
    snackbarController: SeshatSnackbarController,
    onConsumeLaunchRequest: (Long) -> Unit,
) {
    var lastHandledRequestId by rememberSaveable { mutableLongStateOf(0L) }
    val currentResources by rememberUpdatedState(LocalResources.current)
    val currentRefreshAndAwait by rememberUpdatedState(refreshClockAndAwaitState)
    val currentConsume by rememberUpdatedState(onConsumeLaunchRequest)

    LaunchedEffect(launchRequest?.id, isNavGraphReady, navigator, snackbarController) {
        val request = launchRequest ?: return@LaunchedEffect
        if (!isNavGraphReady || request.id == lastHandledRequestId) return@LaunchedEffect

        val action =
            if (request.target != AppLaunchTarget.REFLECTION) {
                LaunchRoutingAction.NONE
            } else {
                val freshState = currentRefreshAndAwait()
                resolveLaunchRoutingAction(
                    target = request.target,
                    hasLoadError = freshState.hasLoadError,
                    reflectionStatus = freshState.reflectionStatus,
                )
            }

        lastHandledRequestId = request.id
        currentConsume(request.id)
        navigator.navigateFromLaunch(action)
        if (action == LaunchRoutingAction.OPEN_FEED_ALREADY_CAUGHT_UP) {
            snackbarController.showMessage(
                currentResources.getString(R.string.snackbar_reflection_already_caught_up),
            )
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
