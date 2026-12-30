package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.DailyLogSection
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalTaskActions
import java.time.LocalDate

@Composable
internal fun rememberJournalTaskActions(onIntent: (JournalIntent) -> Unit): JournalTaskActions =
    remember(onIntent) {
        JournalTaskActions(
            onToggleComplete = { taskId -> onIntent(JournalIntent.ToggleTaskDone(taskId)) },
            onEditClick = { taskId -> onIntent(JournalIntent.OpenTaskEditor(taskId)) },
            onToggleCrossOut = { taskId -> onIntent(JournalIntent.ToggleTaskCrossedOut(taskId)) },
            onDelete = { taskId -> onIntent(JournalIntent.DeleteTask(taskId)) },
        )
    }

@Composable
internal fun JournalHeader(
    monthTitle: String,
    titleTestTag: String,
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
            modifier = Modifier.weight(1f).semantics { heading() }.testTag(titleTestTag),
        )
        JournalHeaderOverflowMenu(onOpenArchive = onOpenArchive, onOpenSettings = onOpenSettings)
    }
}

internal enum class JournalPlaceholderState(
    val compactKey: String,
    val contentType: String,
) {
    LOAD_ERROR("feed_compact_error", "error_state"),
    LOADING("feed_compact_loading", "loading_state"),
    EMPTY("feed_compact_empty", "empty_state"),
}

internal fun resolveJournalPlaceholderState(
    hasLoadError: Boolean,
    isLoading: Boolean,
    isEmpty: Boolean,
): JournalPlaceholderState? =
    when {
        hasLoadError -> JournalPlaceholderState.LOAD_ERROR
        isLoading -> JournalPlaceholderState.LOADING
        isEmpty -> JournalPlaceholderState.EMPTY
        else -> null
    }

@Composable
internal fun JournalFeedPlaceholder(
    state: JournalPlaceholderState,
    emptyTitle: String,
    emptyBody: String,
    onRetry: () -> Unit,
    tagPrefix: String,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
) {
    when (state) {
        JournalPlaceholderState.LOAD_ERROR -> {
            LoadErrorState(
                title = stringResource(R.string.journal_error_load_title),
                body = stringResource(R.string.journal_error_load_body),
                onRetry = onRetry,
                modifier = modifier.testTag("${tagPrefix}_load_error_state"),
                retryButtonTestTag = "${tagPrefix}_retry_button",
                scrollable = scrollable,
            )
        }

        JournalPlaceholderState.LOADING -> {
            EditorialLoadingState(
                contentDescription = stringResource(R.string.loading_journal_cd),
                modifier = modifier,
                indicatorTestTag = "${tagPrefix}_loading_indicator",
            )
        }

        JournalPlaceholderState.EMPTY -> {
            EmptyJournalState(
                title = emptyTitle,
                body = emptyBody,
                modifier = modifier.testTag("${tagPrefix}_empty_state"),
                scrollable = scrollable,
            )
        }
    }
}

internal fun LazyListScope.dailyLogSections(
    sections: List<DailyLogSection>,
    today: LocalDate,
    keyPrefix: String,
    rowContent: @Composable LazyItemScope.(Task) -> Unit,
) {
    sections.forEach { section ->
        item(
            key = "${keyPrefix}_date_${section.date}",
            contentType = "date_header",
        ) {
            DailyLogDateHeader(
                date = section.date,
                today = today,
                modifier =
                    Modifier
                        .padding(horizontal = 4.dp)
                        .animateItem(),
            )
        }
        items(
            items = section.tasks,
            key = { task -> "${keyPrefix}_task_${task.id}" },
            contentType = { "task_row" },
        ) { task ->
            rowContent(task)
        }
    }
}

internal fun LazyListScope.monthlySpreadSection(
    tasks: List<Task>,
    keyPrefix: String,
    rowContent: @Composable LazyItemScope.(Task) -> Unit,
) {
    if (tasks.isEmpty()) return

    item(
        key = "${keyPrefix}_monthly_spread_header",
        contentType = "monthly_spread_header",
    ) {
        MonthlySpreadHeader(
            modifier =
                Modifier
                    .padding(horizontal = 4.dp)
                    .testTag("${keyPrefix}_monthly_spread_header")
                    .animateItem(),
        )
    }
    items(
        items = tasks,
        key = { task -> "${keyPrefix}_spread_${task.id}" },
        contentType = { "task_row" },
    ) { task ->
        rowContent(task)
    }
}

@Composable
internal fun JournalTaskRowItem(
    task: Task,
    today: LocalDate,
    actions: JournalTaskActions,
    modifier: Modifier = Modifier,
) {
    val taskId = task.id
    val handleToggleComplete = remember(taskId, actions) { { actions.onToggleComplete(taskId) } }
    val handleEditClick = remember(taskId, actions) { { actions.onEditClick(taskId) } }
    val handleToggleCrossOut = remember(taskId, actions) { { actions.onToggleCrossOut(taskId) } }
    val handleDelete = remember(taskId, actions) { { actions.onDelete(taskId) } }
    TaskRow(
        task = task,
        today = today,
        onToggleComplete = handleToggleComplete,
        onEditClick = handleEditClick,
        onToggleCrossOut = handleToggleCrossOut,
        onDelete = handleDelete,
        modifier = modifier,
    )
}

@Composable
fun DailyLogDateHeader(
    date: LocalDate,
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    val formattedDay = rememberFormattedDayHeader(date)
    val label =
        if (date == today) {
            stringResource(R.string.section_today_prefix, formattedDay)
        } else {
            formattedDay
        }
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(top = 20.dp, bottom = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color =
                if (date == today) {
                    colorScheme.onSurface
                } else {
                    colorScheme.onSurfaceVariant
                },
            modifier = Modifier.semantics { heading() },
        )
        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(
            thickness = 0.75.dp,
            color = colorScheme.outlineVariant.copy(alpha = 0.7f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonthlySpreadHeader(modifier: Modifier = Modifier) {
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(top = 24.dp, bottom = 6.dp),
    ) {
        FlowRow(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) { heading() },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = stringResource(R.string.section_monthly_spread),
                style = MaterialTheme.typography.titleMedium,
                color = colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.section_monthly_spread_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(
            thickness = 1.dp,
            color = colorScheme.primary.copy(alpha = 0.25f),
        )
    }
}

@Composable
fun EmptyJournalState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
) {
    EditorialPlaceholder(
        title = title,
        body = body,
        verticalPadding = 56.dp,
        scrollable = scrollable,
        modifier = modifier,
    )
}

@Composable
fun LoadErrorState(
    title: String,
    body: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    retryButtonTestTag: String = "load_error_retry_button",
    scrollable: Boolean = true,
) {
    EditorialPlaceholder(
        title = title,
        body = body,
        verticalPadding = 36.dp,
        scrollable = scrollable,
        isLiveRegion = true,
        modifier = modifier,
        action = {
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onRetry,
                shape = RoundedCornerShape(12.dp),
                modifier =
                    Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(retryButtonTestTag),
            ) {
                Text(stringResource(R.string.action_retry))
            }
        },
    )
}

@Composable
private fun EditorialPlaceholder(
    title: String,
    body: String,
    verticalPadding: Dp,
    scrollable: Boolean,
    modifier: Modifier = Modifier,
    isLiveRegion: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    val liveRegionModifier =
        if (isLiveRegion) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
    val scrollModifier = if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .then(liveRegionModifier)
                .then(scrollModifier)
                .padding(horizontal = 32.dp, vertical = verticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Editorial three-mark journal triad (•, x, >)
        SeshatTriadMark(
            modifier =
                Modifier
                    .size(44.dp)
                    .testTag("empty_state_brand_mark"),
            primaryMarkColor = colorScheme.primary.copy(alpha = 0.65f),
            accentMarkColor = colorScheme.tertiary.copy(alpha = 0.78f),
        )

        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )

        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        action?.invoke()
    }
}
