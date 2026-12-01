package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.ui.theme.JetBrainsMonoFontFamily
import net.neoturbine.seshat.ui.theme.SeshatThemeTokens
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ArchiveTargetDateFormatter = DateTimeFormatter.ofPattern("MMM d")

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

    val glyphChar =
        when (task.status) {
            TaskStatus.DONE -> "x"
            TaskStatus.MIGRATED -> ">"
            TaskStatus.OPEN, TaskStatus.CROSSED_OUT -> "•"
        }

    val textDecoration =
        when (task.status) {
            TaskStatus.DONE, TaskStatus.CROSSED_OUT -> TextDecoration.LineThrough
            TaskStatus.MIGRATED, TaskStatus.OPEN -> TextDecoration.None
        }

    val rowDescription =
        when (task.status) {
            TaskStatus.DONE -> stringResource(R.string.archive_task_done_cd, task.title)
            TaskStatus.CROSSED_OUT -> stringResource(R.string.archive_task_crossed_out_cd, task.title)
            TaskStatus.MIGRATED -> stringResource(R.string.archive_task_migrated_cd, task.title)
            TaskStatus.OPEN -> stringResource(R.string.archive_task_open_cd, task.title)
        }

    val useMonoGlyph = task.status == TaskStatus.DONE || task.status == TaskStatus.MIGRATED

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    contentDescription = rowDescription
                }.padding(horizontal = 4.dp, vertical = 4.dp)
                .testTag("archive_task_row_${task.id}"),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier.size(width = 40.dp, height = 40.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = glyphChar,
                color = textColor,
                fontFamily =
                    if (useMonoGlyph) {
                        JetBrainsMonoFontFamily
                    } else {
                        MaterialTheme.typography.bodyLarge.fontFamily
                    },
                fontSize = if (useMonoGlyph) 16.sp else 20.sp,
                fontWeight = if (useMonoGlyph) FontWeight.Medium else FontWeight.SemiBold,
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
                        ArchiveTargetDatePill(targetDate = targetDate)
                    }
                    if (task.carryoverCount >= 1) {
                        ArchiveCarryoverPill(carryoverCount = task.carryoverCount)
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchiveTargetDatePill(targetDate: LocalDate) {
    val extendedColors = SeshatThemeTokens.extendedColors
    val locale = Locale.getDefault()
    val formatted =
        remember(targetDate, locale) {
            targetDate.format(ArchiveTargetDateFormatter.withLocale(locale))
        }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, extendedColors.resolvedOutline),
    ) {
        Text(
            text = stringResource(R.string.target_date_pill, formatted),
            style = MaterialTheme.typography.labelSmall,
            color = extendedColors.resolvedInk,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun ArchiveCarryoverPill(carryoverCount: Int) {
    val extendedColors = SeshatThemeTokens.extendedColors
    val label =
        if (carryoverCount == 1) {
            stringResource(R.string.carryover_badge_singular)
        } else {
            stringResource(R.string.carryover_badge_plural, carryoverCount)
        }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = extendedColors.resolvedContainer,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = extendedColors.resolvedInk,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}
