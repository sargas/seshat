package net.neoturbine.seshat.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.ArchivedMonthDetail
import net.neoturbine.seshat.presentation.archive.ArchiveMonthUiState
import net.neoturbine.seshat.presentation.components.ArchiveOpenTasksBanner
import net.neoturbine.seshat.presentation.components.ArchiveTaskRow
import net.neoturbine.seshat.presentation.components.EditorialLoadingState
import net.neoturbine.seshat.presentation.components.EditorialScreenScaffold
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.LoadErrorState
import net.neoturbine.seshat.presentation.components.dailyLogSections
import net.neoturbine.seshat.presentation.components.monthlySpreadSection
import net.neoturbine.seshat.presentation.components.rememberFormattedMonthHeader
import java.time.LocalDate

@Composable
fun ArchiveMonthScreen(
    uiState: ArchiveMonthUiState,
    onNavigateBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onReviewOpenTasks: () -> Unit = {},
    onRetry: () -> Unit = {},
) {
    val monthTitle = rememberFormattedMonthHeader(uiState.yearMonth)
    val matchingDetail = uiState.detail?.takeIf { it.activeMonth == uiState.yearMonth }
    EditorialScreenScaffold(
        title = monthTitle,
        onNavigateBack = onNavigateBack,
        backButtonTestTag = "archive_detail_back_button",
        titleTestTag = "archive_detail_month_header",
        screenTestTag = "archive_month_screen",
        modifier = modifier,
        trailingContent = {
            val colorScheme = MaterialTheme.colorScheme
            Surface(shape = RoundedCornerShape(999.dp), color = colorScheme.surfaceContainerLow) {
                Text(
                    text = stringResource(R.string.archive_month_read_only_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        },
    ) {
        AnimatedVisibility(
            visible = !uiState.isLoading && !uiState.hasLoadError && uiState.hasOpenTasks,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            ArchiveOpenTasksBanner(
                onReview = onReviewOpenTasks,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
            )
        }
        ArchiveMonthBody(
            uiState = uiState,
            monthTitle = monthTitle,
            detail = matchingDetail,
            onRetry = onRetry,
        )
    }
}

@Composable
private fun ArchiveMonthBody(
    uiState: ArchiveMonthUiState,
    monthTitle: String,
    detail: ArchivedMonthDetail?,
    onRetry: () -> Unit,
) {
    when {
        uiState.hasLoadError -> {
            LoadErrorState(
                title = stringResource(R.string.archive_month_error_load_title, monthTitle),
                body = stringResource(R.string.archive_month_error_load_body),
                onRetry = onRetry,
                modifier = Modifier.testTag("archive_month_load_error_state"),
                retryButtonTestTag = "archive_month_retry_button",
            )
        }

        uiState.isLoading || detail == null -> {
            EditorialLoadingState(
                contentDescription = stringResource(R.string.loading_archive_month_cd, monthTitle),
                modifier = Modifier.fillMaxSize(),
            )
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
private fun ArchiveMonthTaskList(detail: ArchivedMonthDetail) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("archive_month_task_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
    ) {
        monthlySpreadSection(
            tasks = detail.monthlySpread,
            keyPrefix = "archive",
        ) { task ->
            ArchiveTaskRow(task = task)
        }
        dailyLogSections(
            sections = detail.dailyLogs,
            today = LocalDate.MIN,
            keyPrefix = "archive",
        ) { task ->
            ArchiveTaskRow(task = task)
        }
    }
}
