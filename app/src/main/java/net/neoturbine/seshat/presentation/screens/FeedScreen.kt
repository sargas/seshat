package net.neoturbine.seshat.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import net.neoturbine.seshat.presentation.components.DailyReflectionBanner
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.JournalHeaderOverflowMenu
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
) {
    val locale = LocalLocale.current.platformLocale
    val monthTitle =
        remember(uiState.activeYearMonth, locale) {
            formatMonthHeader(uiState.activeYearMonth)
        }
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .testTag("feed_screen"),
    ) {
        // Editorial top header with single overflow menu
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = monthTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = colorScheme.onSurface,
                modifier =
                    Modifier
                        .weight(1f)
                        .semantics { heading() }
                        .testTag("feed_month_header"),
            )

            JournalHeaderOverflowMenu(
                onOpenArchive = onOpenArchive,
                onOpenSettings = onOpenSettings,
            )
        }

        // Subtle offline-only indicator (never shown on routine online edits)
        OfflineIndicatorPill(
            isOffline = uiState.isOffline,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )

        // Guilt-free Rollover Banner when a new calendar month begins (never blocks quick capture)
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
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                )
            }
        }

        // Guilt-free Daily Reflection Banner (hidden during pending monthly rollover, empty journal, or once read today)
        AnimatedVisibility(
            visible = uiState.isDailyReflectionPending,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            DailyReflectionBanner(
                onStartDailyReflection = onOpenDailyReflection,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
            )
        }

        // Persistent Quick-Capture Bar isolated in its own recomposition scope so typing
        // never recomposes the LazyColumn below.
        QuickCaptureSection(
            captureTextFlow = captureTextFlow,
            onIntent = onIntent,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )

        Spacer(modifier = Modifier.height(6.dp))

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
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier =
                            Modifier
                                .semantics { contentDescription = loadingCd }
                                .testTag("feed_loading_indicator"),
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
                LazyColumn(
                    state = listState,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .testTag("feed_list"),
                    contentPadding =
                        PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 32.dp,
                        ),
                ) {
                    // Daily Log sections in newest-first order
                    dailyLogSections(
                        sections = uiState.feed.dailyLogs,
                        today = uiState.today,
                        keyPrefix = "feed",
                        onToggleComplete = { taskId -> onIntent(JournalIntent.ToggleTaskDone(taskId)) },
                        onEditClick = { taskId -> onIntent(JournalIntent.OpenTaskEditor(taskId)) },
                        onToggleCrossOut = { taskId -> onIntent(JournalIntent.ToggleTaskCrossedOut(taskId)) },
                        onDelete = { taskId -> onIntent(JournalIntent.DeleteTask(taskId)) },
                    )

                    // Monthly Spread (carried-over items) positioned below daily logs in daytime feed
                    monthlySpreadSection(
                        tasks = uiState.feed.monthlySpread,
                        today = uiState.today,
                        keyPrefix = "feed",
                        onToggleComplete = { taskId -> onIntent(JournalIntent.ToggleTaskDone(taskId)) },
                        onEditClick = { taskId -> onIntent(JournalIntent.OpenTaskEditor(taskId)) },
                        onToggleCrossOut = { taskId -> onIntent(JournalIntent.ToggleTaskCrossedOut(taskId)) },
                        onDelete = { taskId -> onIntent(JournalIntent.DeleteTask(taskId)) },
                    )
                }
            }
        }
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
