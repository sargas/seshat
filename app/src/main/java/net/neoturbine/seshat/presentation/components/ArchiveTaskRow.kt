package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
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
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArchiveTaskRow(
    task: Task,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val fadedColor = SeshatThemeTokens.extendedColors.resolvedInk

    val textColor =
        when (task.status) {
            TaskStatus.OPEN -> colorScheme.onSurface
            TaskStatus.DONE, TaskStatus.CROSSED_OUT, TaskStatus.MIGRATED -> fadedColor
        }

    val textDecoration =
        when (task.status) {
            TaskStatus.DONE, TaskStatus.CROSSED_OUT -> TextDecoration.LineThrough
            TaskStatus.MIGRATED, TaskStatus.OPEN -> TextDecoration.None
        }

    val rowDescription = archiveTaskRowDescription(task)

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("archive_task_row_${task.id}")
                .clearAndSetSemantics {
                    contentDescription = rowDescription
                }.padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier.defaultMinSize(minWidth = 40.dp, minHeight = 40.dp),
            contentAlignment = Alignment.Center,
        ) {
            TaskBulletGlyph(
                status = task.status,
                color = textColor,
                showMigratedChevron = true,
                modifier = Modifier.testTag("archive_task_glyph_${task.id}"),
            )
        }

        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .padding(top = 8.dp, bottom = 8.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = task.title,
                style =
                    MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (task.isOpen) FontWeight.Medium else FontWeight.Normal,
                        textDecoration = textDecoration,
                    ),
                color = textColor,
                modifier = Modifier.testTag("archive_task_title_${task.id}"),
            )

            val hasMetadata = task.targetDate != null || task.carryoverCount >= 1
            if (hasMetadata) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    task.targetDate?.let { targetDate ->
                        TargetDatePill(
                            targetDate = targetDate,
                            isResolved = true,
                        )
                    }
                    if (task.carryoverCount >= 1) {
                        CarryoverPill(
                            carryoverCount = task.carryoverCount,
                            isResolved = true,
                        )
                    }
                }
            }
        }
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
    val locale = LocalLocale.current.platformLocale
    val targetDateSuffix =
        task.targetDate?.let { targetDate ->
            val formatted =
                remember(targetDate, locale) { targetDate.format(ShortMonthDayFormatter.withLocale(locale)) }
            stringResource(R.string.target_date_pill, formatted)
        }
    val carryoverSuffix =
        if (task.carryoverCount >= 1) {
            pluralStringResource(R.plurals.rollover_carryover_history, task.carryoverCount, task.carryoverCount)
        } else {
            null
        }
    return listOfNotNull(baseDescription, targetDateSuffix, carryoverSuffix).joinToString(separator = ", ")
}
