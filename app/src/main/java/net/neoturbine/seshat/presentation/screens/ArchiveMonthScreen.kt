package net.neoturbine.seshat.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.presentation.components.ArchiveOpenTasksBanner
import net.neoturbine.seshat.presentation.components.ArchiveTaskRow
import net.neoturbine.seshat.presentation.components.DailyLogDateHeader
import net.neoturbine.seshat.presentation.components.EditorialTopBar
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.LoadErrorState
import net.neoturbine.seshat.presentation.components.MonthlySpreadHeader
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun ArchiveMonthScreen(
    yearMonth: YearMonth,
    detail: ArchivedMonthDetail?,
    isLoading: Boolean,
    onNavigateBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    hasLoadError: Boolean = false,
    hasOpenTasks: Boolean = false,
    onReviewOpenTasks: () -> Unit = {},
    onRetry: () -> Unit = {},
) {
    val locale = LocalLocale.current.platformLocale
    val monthTitle = remember(yearMonth, locale) { formatMonthHeader(yearMonth, locale) }
    val matchingDetail = detail?.takeIf { it.yearMonth == yearMonth }
    Column(
        modifier =
            modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .testTag("archive_month_screen"),
    ) {
        ArchiveMonthTopBar(monthTitle = monthTitle, onNavigateBack = onNavigateBack)
        AnimatedVisibility(
            visible = !isLoading && !hasLoadError && hasOpenTasks,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            ArchiveOpenTasksBanner(
                onReview = onReviewOpenTasks,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
            )
        }
        ArchiveMonthBody(
            monthTitle = monthTitle,
            detail = matchingDetail,
            isLoading = isLoading,
            hasLoadError = hasLoadError,
            onRetry = onRetry,
        )
    }
}

@Composable
private fun ArchiveMonthTopBar(
    monthTitle: String,
    onNavigateBack: (() -> Unit)?,
) {
    val colorScheme = MaterialTheme.colorScheme
    EditorialTopBar(
        title = monthTitle,
        onNavigateBack = onNavigateBack,
        backContentDescription = stringResource(R.string.archive_back_cd),
        backButtonTestTag = "archive_detail_back_button",
        titleTestTag = "archive_detail_month_header",
        trailingContent = {
            Surface(shape = RoundedCornerShape(999.dp), color = colorScheme.surfaceContainerLow) {
                Text(
                    text = stringResource(R.string.archive_month_read_only_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        },
    )
}

@Composable
private fun ArchiveMonthBody(
    monthTitle: String,
    detail: ArchivedMonthDetail?,
    isLoading: Boolean,
    hasLoadError: Boolean,
    onRetry: () -> Unit,
) {
    when {
        hasLoadError -> {
            LoadErrorState(
                title = stringResource(R.string.archive_month_error_load_title, monthTitle),
                body = stringResource(R.string.archive_month_error_load_body),
                onRetry = onRetry,
                modifier = Modifier.testTag("archive_month_load_error_state"),
                retryButtonTestTag = "archive_month_retry_button",
            )
        }

        isLoading || detail == null -> {
            ArchiveMonthLoading(monthTitle)
        }

        detail.isEmpty -> {
            EmptyJournalState(
                title = stringResource(R.string.archive_month_empty_title),
                body = stringResource(R.string.archive_month_empty_body, monthTitle),
                modifier = Modifier.testTag("archive_month_empty_state"),
            )
        }

        else -> {
            ArchiveMonthTaskList(detail)
        }
    }
}

@Composable
private fun ArchiveMonthLoading(monthTitle: String) {
    val colorScheme = MaterialTheme.colorScheme
    val loadingCd = stringResource(R.string.loading_archive_month_cd, monthTitle)
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            color = colorScheme.primary,
            strokeWidth = 2.dp,
            modifier = Modifier.semantics { contentDescription = loadingCd },
        )
    }
}

@Composable
private fun ArchiveMonthTaskList(detail: ArchivedMonthDetail) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("archive_month_task_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
    ) {
        if (detail.monthlySpread.isNotEmpty()) {
            item(key = "archive_spread_header", contentType = "spread_header") {
                MonthlySpreadHeader(
                    modifier = Modifier.padding(horizontal = 4.dp).testTag("archive_monthly_spread_header"),
                )
            }
            items(
                items = detail.monthlySpread,
                key = { task -> "archive_spread_${task.id}" },
                contentType = { "archive_task" },
            ) { task -> ArchiveTaskRow(task = task) }
        }

        detail.dailyLogs.forEach { section ->
            item(key = "archive_date_${section.date}", contentType = "date_header") {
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
            ) { task -> ArchiveTaskRow(task = task) }
        }
    }
}
