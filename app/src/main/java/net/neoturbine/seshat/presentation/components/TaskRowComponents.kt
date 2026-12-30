package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.ui.theme.JetBrainsMonoFontFamily
import net.neoturbine.seshat.ui.theme.SeshatThemeTokens
import java.time.LocalDate

@Composable
internal fun TaskGlyphSlot(
    status: TaskStatus,
    color: Color,
    slotHeight: Dp,
    minWidth: Dp,
    modifier: Modifier = Modifier,
    showMigratedChevron: Boolean = false,
    glyphTestTag: String? = null,
    clearSemantics: Boolean = false,
) {
    Box(
        modifier =
            modifier
                .widthIn(min = minWidth)
                .height(slotHeight)
                .then(if (clearSemantics) Modifier.clearAndSetSemantics {} else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        TaskBulletGlyph(
            status = status,
            color = color,
            showMigratedChevron = showMigratedChevron,
            modifier =
                Modifier
                    .wrapContentHeight(unbounded = true)
                    .then(glyphTestTag?.let(Modifier::testTag) ?: Modifier),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskEntryBody(
    task: Task,
    inkColor: Color,
    textDecoration: TextDecoration,
    titleTestTag: String,
    modifier: Modifier = Modifier,
    today: LocalDate? = null,
    pillsResolved: Boolean = task.isResolved,
    targetDatePillTestTag: String? = null,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = task.title,
            style =
                MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (task.isOpen) FontWeight.Medium else FontWeight.Normal,
                    textDecoration = textDecoration,
                ),
            color = inkColor,
            modifier = Modifier.testTag(titleTestTag),
        )
        if (task.targetDate != null || task.carryoverCount >= 1) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                task.targetDate?.let { targetDate ->
                    TargetDatePill(
                        targetDate = targetDate,
                        today = today,
                        isResolved = pillsResolved,
                        modifier = targetDatePillTestTag?.let(Modifier::testTag) ?: Modifier,
                    )
                }
                if (task.carryoverCount >= 1) {
                    CarryoverPill(carryoverCount = task.carryoverCount, isResolved = pillsResolved)
                }
            }
        }
    }
}

@Composable
internal fun TaskBulletGlyph(
    status: TaskStatus,
    color: Color,
    modifier: Modifier = Modifier,
    showMigratedChevron: Boolean = false,
) {
    val glyphChar =
        when (status) {
            TaskStatus.DONE -> "x"
            TaskStatus.MIGRATED -> if (showMigratedChevron) ">" else "•"
            TaskStatus.OPEN, TaskStatus.CROSSED_OUT -> "•"
        }
    val isBullet = glyphChar == "•"
    val glyphFontSize = if (isBullet) 22.sp else 16.sp

    Text(
        text = glyphChar,
        color = color,
        style =
            TextStyle(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = glyphFontSize,
                lineHeight = glyphFontSize,
                fontWeight = if (isBullet) FontWeight.SemiBold else FontWeight.Medium,
                lineHeightStyle =
                    LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both,
                    ),
            ),
        modifier = modifier,
    )
}

@Composable
internal fun TargetDatePill(
    targetDate: LocalDate,
    modifier: Modifier = Modifier,
    today: LocalDate? = null,
    isResolved: Boolean = false,
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = SeshatThemeTokens.extendedColors
    val isApproaching = !isResolved && today != null && !targetDate.isAfter(today.plusDays(7))

    val containerColor =
        if (isApproaching) {
            colorScheme.tertiaryContainer
        } else {
            Color.Transparent
        }
    val contentColor =
        when {
            isResolved -> extendedColors.resolvedInk
            isApproaching -> colorScheme.onTertiaryContainer
            else -> colorScheme.onSurfaceVariant
        }
    val borderColor =
        when {
            isApproaching -> Color.Transparent
            isResolved -> extendedColors.resolvedOutline
            else -> colorScheme.outlineVariant
        }

    val formatted = rememberFormattedShortMonthDay(targetDate)

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        border = if (borderColor == Color.Transparent) null else BorderStroke(1.dp, borderColor),
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.target_date_pill, formatted),
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
internal fun CarryoverPill(
    carryoverCount: Int,
    modifier: Modifier = Modifier,
    isResolved: Boolean = false,
    verbose: Boolean = false,
    containerColor: Color =
        if (isResolved) {
            SeshatThemeTokens.extendedColors.resolvedContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = SeshatThemeTokens.extendedColors
    val fullDescription =
        pluralStringResource(R.plurals.rollover_carryover_history, carryoverCount, carryoverCount)
    val label =
        if (verbose) {
            fullDescription
        } else {
            pluralStringResource(R.plurals.carryover_badge, carryoverCount, carryoverCount)
        }
    val surfaceModifier =
        if (verbose) {
            modifier
        } else {
            modifier.semantics { contentDescription = fullDescription }
        }
    val textModifier =
        Modifier
            .padding(horizontal = if (verbose) 8.dp else 7.dp, vertical = 3.dp)
            .then(if (verbose) Modifier else Modifier.clearAndSetSemantics {})

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        modifier = surfaceModifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color =
                if (isResolved) {
                    extendedColors.resolvedInk
                } else {
                    colorScheme.onSurfaceVariant
                },
            modifier = textModifier,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TargetDateSelectorRow(
    targetDate: LocalDate?,
    onOpenDatePicker: () -> Unit,
    onClearTargetDate: () -> Unit,
    dateButtonTestTag: String,
    clearButtonTestTag: String,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val formattedDate = targetDate?.let { rememberFormattedMediumDate(it) }

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = onOpenDatePicker,
            shape = RoundedCornerShape(10.dp),
            color =
                if (targetDate != null) {
                    colorScheme.surfaceContainer
                } else {
                    colorScheme.surface
                },
            border = BorderStroke(1.dp, colorScheme.outline),
            modifier =
                Modifier
                    .heightIn(min = 48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag(dateButtonTestTag),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.ic_calendar_today),
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text =
                        formattedDate?.let { formatted ->
                            stringResource(R.string.target_date_pill, formatted)
                        } ?: stringResource(R.string.target_date_add),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurface,
                )
            }
        }

        if (targetDate != null) {
            IconButton(
                onClick = onClearTargetDate,
                modifier =
                    Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(clearButtonTestTag),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.action_clear_date),
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
