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
import androidx.compose.ui.platform.LocalLocale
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
internal fun JournalTabHeader(
    monthTitle: String,
    titleTestTag: String,
    onOpenArchive: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = monthTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }.testTag(titleTestTag),
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
        JournalHeaderOverflowMenu(onOpenArchive = onOpenArchive, onOpenSettings = onOpenSettings)
    }
}

internal fun LazyListScope.dailyLogSections(
    sections: List<DailyLogSection>,
    today: LocalDate,
    keyPrefix: String,
    actions: JournalTaskActions,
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
            JournalTaskRowItem(
                task = task,
                today = today,
                actions = actions,
                modifier = Modifier.animateItem(),
            )
        }
    }
}

internal fun LazyListScope.monthlySpreadSection(
    tasks: List<Task>,
    today: LocalDate,
    keyPrefix: String,
    actions: JournalTaskActions,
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
        JournalTaskRowItem(
            task = task,
            today = today,
            actions = actions,
            modifier = Modifier.animateItem(),
        )
    }
}

@Composable
private fun JournalTaskRowItem(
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
    val locale = LocalLocale.current.platformLocale
    val formattedDay =
        remember(date, locale) {
            formatDayHeader(date, locale)
        }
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
