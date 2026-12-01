package net.neoturbine.seshat.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.components.DailyLogDateHeader
import net.neoturbine.seshat.presentation.components.DailyReflectionBanner
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.JournalHeaderOverflowMenu
import net.neoturbine.seshat.presentation.components.MonthlySpreadHeader
import net.neoturbine.seshat.presentation.components.OfflineIndicatorPill
import net.neoturbine.seshat.presentation.components.QuickCaptureBar
import net.neoturbine.seshat.presentation.components.RolloverBanner
import net.neoturbine.seshat.presentation.components.TaskRow
import net.neoturbine.seshat.presentation.components.formatMonthHeader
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
) {
    val monthTitle =
        remember(uiState.activeYearMonth) {
            formatMonthHeader(uiState.activeYearMonth)
        }
    val openCountLabel =
        when (val count = uiState.feed.openTaskCount) {
            0 -> stringResource(R.string.open_count_zero)
            else -> pluralStringResource(R.plurals.open_count, count, count)
        }
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .testTag("feed_screen"),
    ) {
        // Editorial top header with open counter and single overflow menu
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = monthTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = colorScheme.onSurface,
                modifier =
                    Modifier
                        .weight(1f)
                        .testTag("feed_month_header"),
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colorScheme.surfaceContainerLow,
                ) {
                    Text(
                        text = openCountLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                        modifier =
                            Modifier
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("feed_open_count"),
                    )
                }

                Spacer(modifier = Modifier.width(2.dp))

                JournalHeaderOverflowMenu(
                    onOpenArchive = onOpenArchive,
                    onOpenSettings = onOpenSettings,
                )
            }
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

        if (!uiState.isLoading && uiState.feed.isEmpty) {
            EmptyJournalState(
                title = stringResource(R.string.empty_feed_title, monthTitle),
                body = stringResource(R.string.empty_feed_body),
                modifier = Modifier.testTag("feed_empty_state"),
            )
        } else {
            LazyColumn(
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
                uiState.feed.dailyLogs.forEach { section ->
                    item(
                        key = "feed_date_${section.date}",
                        contentType = "date_header",
                    ) {
                        DailyLogDateHeader(
                            date = section.date,
                            today = uiState.today,
                            modifier =
                                Modifier
                                    .padding(horizontal = 4.dp)
                                    .animateItem(),
                        )
                    }
                    items(
                        items = section.tasks,
                        key = { task -> "feed_task_${task.id}" },
                        contentType = { "task_row" },
                    ) { task ->
                        TaskRow(
                            task = task,
                            today = uiState.today,
                            onToggleComplete = { onIntent(JournalIntent.ToggleTaskDone(task.id)) },
                            onEditClick = { onIntent(JournalIntent.OpenTaskEditor(task.id)) },
                            onToggleCrossOut = {
                                onIntent(JournalIntent.ToggleTaskCrossedOut(task.id))
                            },
                            onDelete = { onIntent(JournalIntent.DeleteTask(task.id)) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }

                // Monthly Spread (carried-over items) positioned below daily logs in daytime feed
                if (uiState.feed.monthlySpread.isNotEmpty()) {
                    item(
                        key = "feed_monthly_spread_header",
                        contentType = "monthly_spread_header",
                    ) {
                        MonthlySpreadHeader(
                            itemCount = uiState.feed.monthlySpread.size,
                            modifier =
                                Modifier
                                    .padding(horizontal = 4.dp)
                                    .testTag("feed_monthly_spread_header")
                                    .animateItem(),
                        )
                    }
                    items(
                        items = uiState.feed.monthlySpread,
                        key = { task -> "feed_spread_${task.id}" },
                        contentType = { "task_row" },
                    ) { task ->
                        TaskRow(
                            task = task,
                            today = uiState.today,
                            onToggleComplete = { onIntent(JournalIntent.ToggleTaskDone(task.id)) },
                            onEditClick = { onIntent(JournalIntent.OpenTaskEditor(task.id)) },
                            onToggleCrossOut = {
                                onIntent(JournalIntent.ToggleTaskCrossedOut(task.id))
                            },
                            onDelete = { onIntent(JournalIntent.DeleteTask(task.id)) },
                            modifier = Modifier.animateItem(),
                        )
                    }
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
