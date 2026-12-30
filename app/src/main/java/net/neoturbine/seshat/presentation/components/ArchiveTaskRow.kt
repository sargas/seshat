package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.ui.theme.SeshatThemeTokens

/**
 * Strictly read-only task row used in the Past Months Archive.
 *
 * Visual rules:
 * - DONE: lowercase `x` glyph, faded muted text with strikethrough.
 * - CROSSED_OUT: solid `•` glyph, faded muted text with strikethrough.
 * - MIGRATED: right chevron `>` glyph, faded muted text WITHOUT strikethrough.
 */
@Composable
fun ArchiveTaskRow(
    task: Task,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val fadedColor = SeshatThemeTokens.extendedColors.resolvedInk

    val textColor = if (task.isOpen) colorScheme.onSurface else fadedColor
    val textDecoration =
        if (task.status == TaskStatus.DONE || task.status == TaskStatus.CROSSED_OUT) {
            TextDecoration.LineThrough
        } else {
            TextDecoration.None
        }
    val rowDescription = archiveTaskRowDescription(task)
    val metrics = taskFirstLineMetrics(minSlotHeight = 40.dp)

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("archive_task_row_${task.id}")
                .clearAndSetSemantics { contentDescription = rowDescription }
                .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        TaskGlyphSlot(
            status = task.status,
            color = textColor,
            slotHeight = metrics.slotHeight,
            minWidth = 40.dp,
            showMigratedChevron = true,
            glyphTestTag = "archive_task_glyph_${task.id}",
        )

        TaskEntryBody(
            task = task,
            inkColor = textColor,
            textDecoration = textDecoration,
            titleTestTag = "archive_task_title_${task.id}",
            pillsResolved = true,
            modifier = Modifier.weight(1f).padding(top = metrics.textTopPadding, bottom = 8.dp, end = 8.dp),
        )
    }
}

@Composable
private fun archiveTaskRowDescription(task: Task): String {
    val baseDescription =
        when (task.status) {
            TaskStatus.DONE -> stringResource(R.string.archive_task_done_cd, task.title)
            TaskStatus.CROSSED_OUT -> stringResource(R.string.archive_task_crossed_out_cd, task.title)
            TaskStatus.MIGRATED -> stringResource(R.string.archive_task_migrated_cd, task.title)
            TaskStatus.OPEN -> stringResource(R.string.archive_task_open_cd, task.title)
        }
    val targetDateSuffix =
        task.targetDate?.let { targetDate ->
            stringResource(R.string.target_date_pill, rememberFormattedShortMonthDay(targetDate))
        }
    val carryoverSuffix =
        if (task.carryoverCount >= 1) {
            pluralStringResource(R.plurals.rollover_carryover_history, task.carryoverCount, task.carryoverCount)
        } else {
            null
        }
    return listOfNotNull(baseDescription, targetDateSuffix, carryoverSuffix).joinToString(separator = ", ")
}
