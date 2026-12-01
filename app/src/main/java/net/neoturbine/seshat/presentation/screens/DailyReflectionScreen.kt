package net.neoturbine.seshat.presentation.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.components.DailyLogDateHeader
import net.neoturbine.seshat.presentation.components.DailyReflectionCompletionFooter
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.JournalHeaderOverflowMenu
import net.neoturbine.seshat.presentation.components.MonthlySpreadHeader
import net.neoturbine.seshat.presentation.components.OfflineIndicatorPill
import net.neoturbine.seshat.presentation.components.TaskRow
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalUiState

@Composable
fun DailyReflectionScreen(
    uiState: JournalUiState,
    onIntent: (JournalIntent) -> Unit,
    onOpenArchive: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val monthTitle =
        remember(uiState.activeYearMonth) {
            formatMonthHeader(uiState.activeYearMonth)
        }
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .testTag("reflection_screen"),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = monthTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.reflection_subtitle),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }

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

        if (!uiState.isLoading && uiState.reflectionFeed.isEmpty) {
            EmptyJournalState(
                title = stringResource(R.string.empty_reflection_title),
                body = stringResource(R.string.empty_reflection_body),
                modifier = Modifier.testTag("reflection_empty_state"),
            )
        } else {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .testTag("reflection_list"),
                contentPadding =
                    PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = 32.dp,
                    ),
            ) {
                // Opens strictly at the top of Monthly Spread (carried-over items)
                if (uiState.reflectionFeed.monthlySpread.isNotEmpty()) {
                    item(
                        key = "reflection_monthly_spread_header",
                        contentType = "monthly_spread_header",
                    ) {
                        MonthlySpreadHeader(
                            itemCount = uiState.reflectionFeed.monthlySpread.size,
                            modifier =
                                Modifier
                                    .padding(horizontal = 4.dp)
                                    .testTag("reflection_monthly_spread_header")
                                    .animateItem(),
                        )
                    }
                    items(
                        items = uiState.reflectionFeed.monthlySpread,
                        key = { task -> "reflection_spread_${task.id}" },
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

                // Followed by Daily Logs in ascending chronological order ending at Today
                uiState.reflectionFeed.dailyLogs.forEach { section ->
                    item(
                        key = "reflection_date_${section.date}",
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
                        key = { task -> "reflection_task_${task.id}" },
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

                if (uiState.isDailyReflectionPending) {
                    item(
                        key = "reflection_completion_footer",
                        contentType = "reflection_completion_footer",
                    ) {
                        DailyReflectionCompletionFooter(
                            onCompleteReflection = {
                                onIntent(JournalIntent.CompleteDailyReflection)
                            },
                            modifier =
                                Modifier
                                    .padding(horizontal = 4.dp)
                                    .animateItem(),
                        )
                    }
                }

                item(
                    key = "reflection_bottom_spacer",
                    contentType = "bottom_spacer",
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}
