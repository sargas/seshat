package net.neoturbine.seshat.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout
import net.neoturbine.seshat.presentation.components.DailyReflectionBanner
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.JournalHeaderOverflowMenu
import net.neoturbine.seshat.presentation.components.LateSyncedTasksBanner
import net.neoturbine.seshat.presentation.components.LoadErrorState
import net.neoturbine.seshat.presentation.components.OfflineIndicatorPill
import net.neoturbine.seshat.presentation.components.QuickCaptureBar
import net.neoturbine.seshat.presentation.components.RolloverBanner
import net.neoturbine.seshat.presentation.components.dailyLogSections
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.components.monthlySpreadSection
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalUiState

@Composable
fun FeedScreen(
    uiState: JournalUiState,
    captureTextFlow: StateFlow<String>,
    onIntent: (JournalIntent) -> Unit,
    onOpenRollover: () -> Unit,
    onOpenDailyReflection: () -> Unit,
    onOpenArchive: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    windowLayout: SeshatWindowLayout = SeshatWindowLayout.CompactPortrait,
) {
    val locale = LocalLocale.current.platformLocale
    val monthTitle =
        remember(uiState.activeYearMonth, locale) {
            formatMonthHeader(uiState.activeYearMonth, locale)
        }
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .testTag("feed_screen"),
        ) {
            if (windowLayout.isHeightCompact) {
                CompactHeightFeedContent(
                    uiState = uiState,
                    monthTitle = monthTitle,
                    captureTextFlow = captureTextFlow,
                    onIntent = onIntent,
                    onOpenRollover = onOpenRollover,
                    onOpenDailyReflection = onOpenDailyReflection,
                    listState = listState,
                    header = {
                        FeedHeader(
                            monthTitle = monthTitle,
                            onOpenArchive = onOpenArchive,
                            onOpenSettings = onOpenSettings,
                            modifier = Modifier.padding(start = 4.dp, end = 0.dp, top = 8.dp, bottom = 6.dp),
                        )
                    },
                )
            } else {
                FeedHeader(
                    monthTitle = monthTitle,
                    onOpenArchive = onOpenArchive,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                )
                OfflineIndicatorPill(
                    isOffline = uiState.isOffline,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
                )
                FeedBanners(
                    uiState = uiState,
                    onOpenRollover = onOpenRollover,
                    onOpenDailyReflection = onOpenDailyReflection,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                )

                // Persistent Quick-Capture Bar isolated in its own recomposition scope so typing
                // never recomposes the LazyColumn below.
                QuickCaptureSection(
                    captureTextFlow = captureTextFlow,
                    onIntent = onIntent,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )

                Spacer(modifier = Modifier.height(6.dp))

                FeedBody(uiState = uiState, monthTitle = monthTitle, onIntent = onIntent, listState = listState)
            }
        }
    }
}

@Composable
private fun CompactHeightFeedContent(
    uiState: JournalUiState,
    monthTitle: String,
    captureTextFlow: StateFlow<String>,
    onIntent: (JournalIntent) -> Unit,
    onOpenRollover: () -> Unit,
    onOpenDailyReflection: () -> Unit,
    listState: LazyListState,
    header: @Composable () -> Unit,
) {
    val onToggleComplete = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.ToggleTaskDone(taskId)) } }
    val onEditClick = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.OpenTaskEditor(taskId)) } }
    val onToggleCrossOut =
        remember(onIntent) { { taskId: String -> onIntent(JournalIntent.ToggleTaskCrossedOut(taskId)) } }
    val onDelete = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.DeleteTask(taskId)) } }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("feed_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
    ) {
        item(key = "feed_compact_header", contentType = "header") {
            header()
        }
        if (uiState.isOffline) {
            item(key = "feed_compact_offline", contentType = "offline_pill") {
                OfflineIndicatorPill(
                    isOffline = true,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                )
            }
        }
        if (uiState.pendingRolloverTarget != null ||
            uiState.hasLateSyncedPriorOpenTasks ||
            uiState.isDailyReflectionPending
        ) {
            item(key = "feed_compact_banners", contentType = "banners") {
                Column {
                    FeedBanners(
                        uiState = uiState,
                        onOpenRollover = onOpenRollover,
                        onOpenDailyReflection = onOpenDailyReflection,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                    )
                }
            }
        }
        stickyHeader(key = "feed_compact_quick_capture", contentType = "quick_capture") {
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxWidth(),
            ) {
                QuickCaptureSection(
                    captureTextFlow = captureTextFlow,
                    onIntent = onIntent,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }
        }
        feedCompactBodyItems(
            uiState = uiState,
            monthTitle = monthTitle,
            onIntent = onIntent,
            onToggleComplete = onToggleComplete,
            onEditClick = onEditClick,
            onToggleCrossOut = onToggleCrossOut,
            onDelete = onDelete,
        )
    }
}

private fun LazyListScope.feedCompactBodyItems(
    uiState: JournalUiState,
    monthTitle: String,
    onIntent: (JournalIntent) -> Unit,
    onToggleComplete: (String) -> Unit,
    onEditClick: (String) -> Unit,
    onToggleCrossOut: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    when {
        uiState.hasLoadError -> {
            item(key = "feed_compact_error", contentType = "error_state") {
                LoadErrorState(
                    title = stringResource(R.string.journal_error_load_title),
                    body = stringResource(R.string.journal_error_load_body),
                    onRetry = { onIntent(JournalIntent.RetryLoad) },
                    modifier = Modifier.testTag("feed_load_error_state"),
                    retryButtonTestTag = "feed_retry_button",
                    scrollable = false,
                )
            }
        }

        uiState.isLoading -> {
            item(key = "feed_compact_loading", contentType = "loading_state") {
                val loadingCd = stringResource(R.string.loading_journal_cd)
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier =
                            Modifier.semantics { contentDescription = loadingCd }.testTag(
                                "feed_loading_indicator",
                            ),
                    )
                }
            }
        }

        uiState.feed.isEmpty -> {
            item(key = "feed_compact_empty", contentType = "empty_state") {
                EmptyJournalState(
                    title = stringResource(R.string.empty_feed_title, monthTitle),
                    body = stringResource(R.string.empty_feed_body),
                    modifier = Modifier.testTag("feed_empty_state"),
                    scrollable = false,
                )
            }
        }

        else -> {
            dailyLogSections(
                sections = uiState.feed.dailyLogs,
                today = uiState.today,
                keyPrefix = "feed",
                onToggleComplete = onToggleComplete,
                onEditClick = onEditClick,
                onToggleCrossOut = onToggleCrossOut,
                onDelete = onDelete,
            )
            monthlySpreadSection(
                tasks = uiState.feed.monthlySpread,
                today = uiState.today,
                keyPrefix = "feed",
                onToggleComplete = onToggleComplete,
                onEditClick = onEditClick,
                onToggleCrossOut = onToggleCrossOut,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
private fun FeedHeader(
    monthTitle: String,
    onOpenArchive: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = monthTitle,
            style = MaterialTheme.typography.headlineMedium,
            color = colorScheme.onSurface,
            modifier = Modifier.weight(1f).semantics { heading() }.testTag("feed_month_header"),
        )
        JournalHeaderOverflowMenu(onOpenArchive = onOpenArchive, onOpenSettings = onOpenSettings)
    }
}

@Composable
private fun FeedBanners(
    uiState: JournalUiState,
    onOpenRollover: () -> Unit,
    onOpenDailyReflection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = uiState.pendingRolloverTarget != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        uiState.pendingRolloverTarget?.let { targetMonth ->
            RolloverBanner(
                targetMonth = targetMonth,
                onStartRollover = onOpenRollover,
                hasDraftInProgress = uiState.hasRolloverDraftInProgress,
                modifier = modifier,
            )
        }
    }
    AnimatedVisibility(
        visible = uiState.pendingRolloverTarget == null && uiState.hasLateSyncedPriorOpenTasks,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        LateSyncedTasksBanner(
            onReview = onOpenRollover,
            hasDraftInProgress = uiState.hasRolloverDraftInProgress,
            modifier = modifier,
        )
    }
    AnimatedVisibility(
        visible = uiState.isDailyReflectionPending,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        DailyReflectionBanner(
            onStartDailyReflection = onOpenDailyReflection,
            modifier = modifier,
        )
    }
}

@Composable
private fun ColumnScope.FeedBody(
    uiState: JournalUiState,
    monthTitle: String,
    onIntent: (JournalIntent) -> Unit,
    listState: LazyListState,
) {
    when {
        uiState.hasLoadError -> {
            LoadErrorState(
                title = stringResource(R.string.journal_error_load_title),
                body = stringResource(R.string.journal_error_load_body),
                onRetry = { onIntent(JournalIntent.RetryLoad) },
                modifier = Modifier.testTag("feed_load_error_state"),
                retryButtonTestTag = "feed_retry_button",
            )
        }

        uiState.isLoading -> {
            val loadingCd = stringResource(R.string.loading_journal_cd)
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.semantics { contentDescription = loadingCd }.testTag("feed_loading_indicator"),
                )
            }
        }

        uiState.feed.isEmpty -> {
            EmptyJournalState(
                title = stringResource(R.string.empty_feed_title, monthTitle),
                body = stringResource(R.string.empty_feed_body),
                modifier = Modifier.testTag("feed_empty_state"),
            )
        }

        else -> {
            FeedTaskList(uiState = uiState, onIntent = onIntent, listState = listState)
        }
    }
}

@Composable
private fun FeedTaskList(
    uiState: JournalUiState,
    onIntent: (JournalIntent) -> Unit,
    listState: LazyListState,
) {
    val onToggleComplete = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.ToggleTaskDone(taskId)) } }
    val onEditClick = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.OpenTaskEditor(taskId)) } }
    val onToggleCrossOut =
        remember(onIntent) { { taskId: String -> onIntent(JournalIntent.ToggleTaskCrossedOut(taskId)) } }
    val onDelete = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.DeleteTask(taskId)) } }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("feed_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
    ) {
        dailyLogSections(
            sections = uiState.feed.dailyLogs,
            today = uiState.today,
            keyPrefix = "feed",
            onToggleComplete = onToggleComplete,
            onEditClick = onEditClick,
            onToggleCrossOut = onToggleCrossOut,
            onDelete = onDelete,
        )
        monthlySpreadSection(
            tasks = uiState.feed.monthlySpread,
            today = uiState.today,
            keyPrefix = "feed",
            onToggleComplete = onToggleComplete,
            onEditClick = onEditClick,
            onToggleCrossOut = onToggleCrossOut,
            onDelete = onDelete,
        )
    }
}

@Composable
private fun QuickCaptureSection(
    captureTextFlow: StateFlow<String>,
    onIntent: (JournalIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val captureText by captureTextFlow.collectAsStateWithLifecycle()
    QuickCaptureBar(
        value = captureText,
        onValueChange = { onIntent(JournalIntent.CaptureTextChanged(it)) },
        onSubmit = { onIntent(JournalIntent.SubmitCapture) },
        modifier = modifier,
    )
}
