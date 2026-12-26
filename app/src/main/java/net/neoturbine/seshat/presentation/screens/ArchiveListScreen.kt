package net.neoturbine.seshat.presentation.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.archive.ArchiveUiState
import net.neoturbine.seshat.presentation.components.EditorialTopBar
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.LoadErrorState
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import java.time.YearMonth

@Composable
fun ArchiveListScreen(
    uiState: ArchiveUiState,
    onSelectMonth: (YearMonth) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    selectedMonth: YearMonth? = null,
    onRetry: () -> Unit = {},
    onLoadMore: () -> Unit = {},
) {
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier =
            modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .testTag("archive_list_screen"),
    ) {
        EditorialTopBar(
            title = stringResource(R.string.archive_title),
            subtitle = stringResource(R.string.archive_subtitle),
            onNavigateBack = onNavigateBack,
            backContentDescription = stringResource(R.string.archive_back_cd),
            backButtonTestTag = "archive_back_button",
        )

        when {
            uiState.isLoadingList -> {
                val loadingCd = stringResource(R.string.loading_archive_cd)
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = colorScheme.primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.semantics { contentDescription = loadingCd },
                    )
                }
            }

            uiState.hasListLoadError -> {
                LoadErrorState(
                    title = stringResource(R.string.archive_error_load_title),
                    body = stringResource(R.string.archive_error_load_body),
                    onRetry = onRetry,
                    modifier = Modifier.testTag("archive_list_load_error_state"),
                    retryButtonTestTag = "archive_list_retry_button",
                )
            }

            uiState.closedMonths.isEmpty() -> {
                EmptyJournalState(
                    title = stringResource(R.string.archive_empty_title),
                    body = stringResource(R.string.archive_empty_body),
                    modifier = Modifier.testTag("archive_empty_state"),
                )
            }

            else -> {
                ArchiveMonthList(
                    uiState = uiState,
                    selectedMonth = selectedMonth,
                    onSelectMonth = onSelectMonth,
                    onLoadMore = onLoadMore,
                )
            }
        }
    }
}

@Composable
private fun ArchiveMonthList(
    uiState: ArchiveUiState,
    selectedMonth: YearMonth?,
    onSelectMonth: (YearMonth) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier =
            modifier
                .fillMaxSize()
                .testTag("archive_month_list"),
        contentPadding =
            PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 16.dp,
                bottom = 32.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(
            items = uiState.closedMonths,
            key = { yearMonth -> "archive_summary_$yearMonth" },
            contentType = { "archive_summary" },
        ) { yearMonth ->
            ArchivedMonthCard(
                yearMonth = yearMonth,
                isSelected = yearMonth == selectedMonth,
                onClick = { onSelectMonth(yearMonth) },
            )
        }

        if (uiState.isLoadingMore || uiState.hasLoadMoreError || uiState.hasMoreMonths) {
            item(
                key = "archive_pagination_footer",
                contentType = "archive_pagination_footer",
            ) {
                ArchivePaginationFooter(
                    isLoadingMore = uiState.isLoadingMore,
                    hasLoadMoreError = uiState.hasLoadMoreError,
                    onLoadMore = onLoadMore,
                )
            }
        }
    }
}

@Composable
private fun ArchivePaginationFooter(
    isLoadingMore: Boolean,
    hasLoadMoreError: Boolean,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isLoadingMore -> {
                val loadingCd = stringResource(R.string.loading_more_archive_cd)
                CircularProgressIndicator(
                    color = colorScheme.primary,
                    strokeWidth = 2.dp,
                    modifier =
                        Modifier
                            .size(24.dp)
                            .semantics { contentDescription = loadingCd }
                            .testTag("archive_load_more_loading"),
                )
            }

            hasLoadMoreError -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("archive_load_more_error"),
                ) {
                    Text(
                        text = stringResource(R.string.archive_load_more_error),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onLoadMore,
                        modifier =
                            Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("archive_load_more_retry_button"),
                    ) {
                        Text(text = stringResource(R.string.action_retry))
                    }
                }
            }

            else -> {
                OutlinedButton(
                    onClick = onLoadMore,
                    modifier =
                        Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("archive_load_more_button"),
                ) {
                    Text(text = stringResource(R.string.archive_load_earlier_months))
                }
            }
        }
    }
}

@Composable
private fun ArchivedMonthCard(
    yearMonth: YearMonth,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val locale = LocalLocale.current.platformLocale
    val monthTitle =
        remember(yearMonth, locale) {
            formatMonthHeader(yearMonth, locale)
        }
    val containerColor = if (isSelected) colorScheme.secondaryContainer else colorScheme.surfaceContainerLow
    val contentColor = if (isSelected) colorScheme.onSecondaryContainer else colorScheme.onSurface
    val iconColor = if (isSelected) colorScheme.onSecondaryContainer else colorScheme.onSurfaceVariant
    val border =
        if (isSelected) {
            BorderStroke(1.5.dp, colorScheme.primary)
        } else {
            BorderStroke(1.dp, colorScheme.outline)
        }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = border,
        modifier =
            modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .semantics { selected = isSelected }
                .testTag("archive_month_card_$yearMonth"),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = monthTitle,
                style = MaterialTheme.typography.titleLarge,
                color = contentColor,
                modifier = Modifier.weight(1f),
            )

            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
