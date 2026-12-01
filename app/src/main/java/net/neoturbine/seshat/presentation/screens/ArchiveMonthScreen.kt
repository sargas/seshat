package net.neoturbine.seshat.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.presentation.components.ArchiveTaskRow
import net.neoturbine.seshat.presentation.components.DailyLogDateHeader
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.MonthlySpreadHeader
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun ArchiveMonthScreen(
    yearMonth: YearMonth,
    detail: ArchivedMonthDetail?,
    isLoading: Boolean,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val monthTitle = remember(yearMonth) { formatMonthHeader(yearMonth) }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .testTag("archive_month_screen"),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier =
                        Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("archive_detail_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.archive_back_cd),
                        tint = colorScheme.onSurface,
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                Text(
                    text = monthTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = colorScheme.onSurface,
                    modifier = Modifier.testTag("archive_detail_month_header"),
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = stringResource(R.string.archive_month_read_only_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }

        HorizontalDivider(
            thickness = 0.75.dp,
            color = colorScheme.outlineVariant.copy(alpha = 0.6f),
        )

        when {
            isLoading || detail == null -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = colorScheme.primary,
                        strokeWidth = 2.dp,
                    )
                }
            }

            detail.isEmpty -> {
                EmptyJournalState(
                    title = stringResource(R.string.archive_month_empty_title),
                    body = stringResource(R.string.archive_month_empty_body, monthTitle),
                    modifier = Modifier.testTag("archive_month_empty_state"),
                )
            }

            else -> {
                LazyColumn(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .testTag("archive_month_task_list"),
                    contentPadding =
                        PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 32.dp,
                        ),
                ) {
                    if (detail.monthlySpread.isNotEmpty()) {
                        item(
                            key = "archive_spread_header",
                            contentType = "spread_header",
                        ) {
                            MonthlySpreadHeader(
                                itemCount = detail.monthlySpread.size,
                                modifier =
                                    Modifier
                                        .padding(horizontal = 4.dp)
                                        .testTag("archive_monthly_spread_header"),
                            )
                        }
                        items(
                            items = detail.monthlySpread,
                            key = { task -> "archive_spread_${task.id}" },
                            contentType = { "archive_task" },
                        ) { task ->
                            ArchiveTaskRow(task = task)
                        }
                    }

                    detail.dailyLogs.forEach { section ->
                        item(
                            key = "archive_date_${section.date}",
                            contentType = "date_header",
                        ) {
                            DailyLogDateHeader(
                                date = section.date,
                                today = LocalDate.MIN,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                        items(
                            items = section.tasks,
                            key = { task -> "archive_task_${task.id}" },
                            contentType = { "archive_task" },
                        ) { task ->
                            ArchiveTaskRow(task = task)
                        }
                    }
                }
            }
        }
    }
}
