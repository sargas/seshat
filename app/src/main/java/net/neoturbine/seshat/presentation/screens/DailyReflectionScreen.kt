package net.neoturbine.seshat.presentation.screens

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout
import net.neoturbine.seshat.presentation.components.DailyReflectionCompletionFooter
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.JournalHeaderOverflowMenu
import net.neoturbine.seshat.presentation.components.LoadErrorState
import net.neoturbine.seshat.presentation.components.OfflineIndicatorPill
import net.neoturbine.seshat.presentation.components.dailyLogSections
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.components.monthlySpreadSection
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalUiState

@Composable
fun DailyReflectionScreen(
    uiState: JournalUiState,
    onIntent: (JournalIntent) -> Unit,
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
                    .testTag("reflection_screen"),
        ) {
            if (windowLayout.isHeightCompact) {
                CompactHeightDailyReflectionList(
                    uiState = uiState,
                    monthTitle = monthTitle,
                    onIntent = onIntent,
                    onOpenArchive = onOpenArchive,
                    onOpenSettings = onOpenSettings,
                    listState = listState,
                )
            } else {
                DailyReflectionHeader(
                    monthTitle = monthTitle,
                    onOpenArchive = onOpenArchive,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
                )
                OfflineIndicatorPill(
                    isOffline = uiState.isOffline,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
                )
                DailyReflectionBody(uiState = uiState, onIntent = onIntent, listState = listState)
            }
        }
    }
}

@Composable
private fun CompactHeightDailyReflectionList(
    uiState: JournalUiState,
    monthTitle: String,
    onIntent: (JournalIntent) -> Unit,
    onOpenArchive: () -> Unit,
    onOpenSettings: () -> Unit,
    listState: LazyListState,
) {
    val onToggleComplete = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.ToggleTaskDone(taskId)) } }
    val onEditClick = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.OpenTaskEditor(taskId)) } }
    val onToggleCrossOut =
        remember(onIntent) { { taskId: String -> onIntent(JournalIntent.ToggleTaskCrossedOut(taskId)) } }
    val onDelete = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.DeleteTask(taskId)) } }
    val onCompleteReflection = remember(onIntent) { { onIntent(JournalIntent.CompleteDailyReflection) } }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("reflection_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
    ) {
        item(key = "reflection_compact_header", contentType = "header") {
            DailyReflectionHeader(
                monthTitle = monthTitle,
                onOpenArchive = onOpenArchive,
                onOpenSettings = onOpenSettings,
                modifier = Modifier.padding(start = 4.dp, end = 0.dp, top = 8.dp, bottom = 8.dp),
            )
        }
        if (uiState.isOffline) {
            item(key = "reflection_compact_offline", contentType = "offline_pill") {
                OfflineIndicatorPill(
                    isOffline = true,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                )
            }
        }
        dailyReflectionCompactBodyItems(
            uiState = uiState,
            onIntent = onIntent,
            onToggleComplete = onToggleComplete,
            onEditClick = onEditClick,
            onToggleCrossOut = onToggleCrossOut,
            onDelete = onDelete,
            onCompleteReflection = onCompleteReflection,
        )
    }
}

private fun LazyListScope.dailyReflectionCompactBodyItems(
    uiState: JournalUiState,
    onIntent: (JournalIntent) -> Unit,
    onToggleComplete: (String) -> Unit,
    onEditClick: (String) -> Unit,
    onToggleCrossOut: (String) -> Unit,
    onDelete: (String) -> Unit,
    onCompleteReflection: () -> Unit,
) {
    when {
        uiState.hasLoadError -> {
            item(key = "reflection_compact_error", contentType = "error_state") {
                LoadErrorState(
                    title = stringResource(R.string.journal_error_load_title),
                    body = stringResource(R.string.journal_error_load_body),
                    onRetry = { onIntent(JournalIntent.RetryLoad) },
                    modifier = Modifier.testTag("reflection_load_error_state"),
                    retryButtonTestTag = "reflection_retry_button",
                    scrollable = false,
                )
            }
        }

        uiState.isLoading -> {
            item(key = "reflection_compact_loading", contentType = "loading_state") {
                val loadingCd = stringResource(R.string.loading_journal_cd)
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier =
                            Modifier.semantics { contentDescription = loadingCd }.testTag(
                                "reflection_loading_indicator",
                            ),
                    )
                }
            }
        }

        uiState.reflectionFeed.isEmpty -> {
            item(key = "reflection_compact_empty", contentType = "empty_state") {
                EmptyJournalState(
                    title = stringResource(R.string.empty_reflection_title),
                    body = stringResource(R.string.empty_reflection_body),
                    modifier = Modifier.testTag("reflection_empty_state"),
                    scrollable = false,
                )
            }
        }

        else -> {
            monthlySpreadSection(
                tasks = uiState.reflectionFeed.monthlySpread,
                today = uiState.today,
                keyPrefix = "reflection",
                onToggleComplete = onToggleComplete,
                onEditClick = onEditClick,
                onToggleCrossOut = onToggleCrossOut,
                onDelete = onDelete,
            )
            dailyLogSections(
                sections = uiState.reflectionFeed.dailyLogs,
                today = uiState.today,
                keyPrefix = "reflection",
                onToggleComplete = onToggleComplete,
                onEditClick = onEditClick,
                onToggleCrossOut = onToggleCrossOut,
                onDelete = onDelete,
            )
            if (uiState.isDailyReflectionPending) {
                item(key = "reflection_completion_footer", contentType = "reflection_completion_footer") {
                    DailyReflectionCompletionFooter(
                        onCompleteReflection = onCompleteReflection,
                        modifier = Modifier.padding(horizontal = 4.dp).animateItem(),
                    )
                }
            }
            item(key = "reflection_bottom_spacer", contentType = "bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun DailyReflectionHeader(
    monthTitle: String,
    onOpenArchive: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = monthTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }.testTag("reflection_month_header"),
            )
            Text(
                text = stringResource(R.string.reflection_subtitle),
                style = MaterialTheme.typography.labelMedium,
                color = colorScheme.onSurfaceVariant,
            )
        }
        JournalHeaderOverflowMenu(onOpenArchive = onOpenArchive, onOpenSettings = onOpenSettings)
    }
}

@Composable
private fun ColumnScope.DailyReflectionBody(
    uiState: JournalUiState,
    onIntent: (JournalIntent) -> Unit,
    listState: LazyListState,
) {
    when {
        uiState.hasLoadError -> {
            LoadErrorState(
                title = stringResource(R.string.journal_error_load_title),
                body = stringResource(R.string.journal_error_load_body),
                onRetry = { onIntent(JournalIntent.RetryLoad) },
                modifier = Modifier.testTag("reflection_load_error_state"),
                retryButtonTestTag = "reflection_retry_button",
            )
        }

        uiState.isLoading -> {
            val loadingCd = stringResource(R.string.loading_journal_cd)
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier =
                        Modifier.semantics { contentDescription = loadingCd }.testTag(
                            "reflection_loading_indicator",
                        ),
                )
            }
        }

        uiState.reflectionFeed.isEmpty -> {
            EmptyJournalState(
                title = stringResource(R.string.empty_reflection_title),
                body = stringResource(R.string.empty_reflection_body),
                modifier = Modifier.testTag("reflection_empty_state"),
            )
        }

        else -> {
            DailyReflectionList(uiState = uiState, onIntent = onIntent, listState = listState)
        }
    }
}

@Composable
private fun DailyReflectionList(
    uiState: JournalUiState,
    onIntent: (JournalIntent) -> Unit,
    listState: LazyListState,
) {
    val onToggleComplete = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.ToggleTaskDone(taskId)) } }
    val onEditClick = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.OpenTaskEditor(taskId)) } }
    val onToggleCrossOut =
        remember(onIntent) { { taskId: String -> onIntent(JournalIntent.ToggleTaskCrossedOut(taskId)) } }
    val onDelete = remember(onIntent) { { taskId: String -> onIntent(JournalIntent.DeleteTask(taskId)) } }
    val onCompleteReflection = remember(onIntent) { { onIntent(JournalIntent.CompleteDailyReflection) } }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("reflection_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
    ) {
        monthlySpreadSection(
            tasks = uiState.reflectionFeed.monthlySpread,
            today = uiState.today,
            keyPrefix = "reflection",
            onToggleComplete = onToggleComplete,
            onEditClick = onEditClick,
            onToggleCrossOut = onToggleCrossOut,
            onDelete = onDelete,
        )
        dailyLogSections(
            sections = uiState.reflectionFeed.dailyLogs,
            today = uiState.today,
            keyPrefix = "reflection",
            onToggleComplete = onToggleComplete,
            onEditClick = onEditClick,
            onToggleCrossOut = onToggleCrossOut,
            onDelete = onDelete,
        )
        if (uiState.isDailyReflectionPending) {
            item(key = "reflection_completion_footer", contentType = "reflection_completion_footer") {
                DailyReflectionCompletionFooter(
                    onCompleteReflection = onCompleteReflection,
                    modifier = Modifier.padding(horizontal = 4.dp).animateItem(),
                )
            }
        }
        item(key = "reflection_bottom_spacer", contentType = "bottom_spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
