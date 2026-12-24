package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.ui.theme.JetBrainsMonoFontFamily
import net.neoturbine.seshat.ui.theme.SeshatThemeTokens
import java.time.LocalDate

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

    val locale = LocalLocale.current.platformLocale
    val formatted =
        remember(targetDate, locale) {
            formatShortMonthDay(targetDate, locale)
        }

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
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = SeshatThemeTokens.extendedColors
    val label = pluralStringResource(R.plurals.carryover_badge, carryoverCount, carryoverCount)
    val carryoverDescription =
        pluralStringResource(R.plurals.rollover_carryover_history, carryoverCount, carryoverCount)

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (isResolved) extendedColors.resolvedContainer else colorScheme.surfaceContainerLow,
        modifier = modifier.semantics { contentDescription = carryoverDescription },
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
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp).clearAndSetSemantics {},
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
    val locale = LocalLocale.current.platformLocale
    val formattedDate =
        remember(targetDate, locale) {
            targetDate?.let { formatMediumDate(it, locale) }
        }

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
