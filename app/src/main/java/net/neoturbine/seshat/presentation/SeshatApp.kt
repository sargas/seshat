package net.neoturbine.seshat.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.flow.StateFlow
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.presentation.components.TaskEditorBottomSheet
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalViewModel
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
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val feedListState = rememberLazyListState()
    val reflectionListState = rememberLazyListState()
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
    val navigationContent =
        JournalNavigationContent(
            journalUiState = journalUiState,
            captureTextFlow = captureTextFlow,
            onJournalIntent = onJournalIntent,
            feedListState = feedListState,
            reflectionListState = reflectionListState,
        )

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
                SeshatBottomNavigationBar(currentDestination, feedListState, reflectionListState, navigationActions)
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
    }

    JournalTaskEditorHost(
        editingTaskFlow = viewModel.editingTask,
        onIntent = onJournalIntent,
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

@Composable
internal fun RowScope.NavigationTabItem(
    selected: Boolean,
    icon: ImageVector,
    label: Int,
    testTag: String,
    onNavigate: () -> Unit,
    onReselect: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    NavigationBarItem(
        selected = selected,
        onClick = { if (selected) onReselect() else onNavigate() },
        icon = { Icon(imageVector = icon, contentDescription = null) },
        label = {
            Text(
                text = stringResource(label),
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
        modifier = Modifier.testTag(testTag),
    )
}
