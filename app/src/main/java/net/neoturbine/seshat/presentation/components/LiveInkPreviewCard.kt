package net.neoturbine.seshat.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.ui.theme.SeshatThemeTokens
import java.time.LocalDate
import java.time.Month

private val previewSampleTargetDate: LocalDate = LocalDate.of(2026, Month.DECEMBER, 3)

/**
 * Stateless live ink & paper preview card rendered inside Settings to demonstrate
 * editorial vs Material You palette tokens across open, done, and crossed-out entries.
 */
@Composable
fun LiveInkPreviewCard(
    dynamicColorEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = SeshatThemeTokens.extendedColors

    val surfaceColor by animateColorAsState(
        targetValue = colorScheme.surface,
        animationSpec = spring(stiffness = 450f),
        label = "preview_surface",
    )
    val openInk by animateColorAsState(
        targetValue = colorScheme.onSurface,
        animationSpec = spring(stiffness = 450f),
        label = "preview_open_ink",
    )
    val resolvedInk by animateColorAsState(
        targetValue = extendedColors.resolvedInk,
        animationSpec = spring(stiffness = 450f),
        label = "preview_resolved_ink",
    )

    val paletteLabel =
        if (dynamicColorEnabled) {
            stringResource(R.string.settings_preview_palette_dynamic)
        } else {
            stringResource(R.string.settings_preview_palette_editorial)
        }

    val previewSummary = stringResource(R.string.settings_preview_summary_cd, paletteLabel)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
        modifier =
            modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    contentDescription = previewSummary
                }.testTag("settings_live_preview_card"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PreviewPaletteHeader(paletteLabel, openInk, colorScheme.onSurfaceVariant)

            HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)

            PreviewTaskLine(
                status = TaskStatus.OPEN,
                title = stringResource(R.string.settings_preview_open_with_date),
                inkColor = openInk,
                targetDate = previewSampleTargetDate,
            )

            PreviewTaskLine(
                status = TaskStatus.OPEN,
                title = stringResource(R.string.settings_preview_open_plain),
                inkColor = openInk,
            )

            PreviewTaskLine(
                status = TaskStatus.DONE,
                title = stringResource(R.string.settings_preview_done),
                inkColor = resolvedInk,
            )

            PreviewTaskLine(
                status = TaskStatus.CROSSED_OUT,
                title = stringResource(R.string.settings_preview_crossed_out),
                inkColor = resolvedInk,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewPaletteHeader(
    paletteLabel: String,
    openInk: Color,
    secondaryInk: Color,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.settings_preview_header),
            style = MaterialTheme.typography.titleMedium,
            color = openInk,
        )
        Text(
            text = paletteLabel,
            style = MaterialTheme.typography.labelSmall,
            color = secondaryInk,
            modifier = Modifier.testTag("settings_preview_palette_label"),
        )
    }
}

@Composable
private fun PreviewTaskLine(
    status: TaskStatus,
    title: String,
    inkColor: Color,
    targetDate: LocalDate? = null,
) {
    val isOpen = status == TaskStatus.OPEN
    val titleStyle = MaterialTheme.typography.bodyMedium
    val firstLineHeight = with(LocalDensity.current) { titleStyle.lineHeight.toDp() }
    Row(
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.widthIn(min = 20.dp).height(firstLineHeight),
            contentAlignment = Alignment.Center,
        ) {
            TaskBulletGlyph(
                status = status,
                color = inkColor,
                modifier = Modifier.wrapContentHeight(unbounded = true).clearAndSetSemantics {},
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style =
                    titleStyle.copy(
                        fontWeight = if (isOpen) FontWeight.Medium else FontWeight.Normal,
                        textDecoration = if (isOpen) TextDecoration.None else TextDecoration.LineThrough,
                    ),
                color = inkColor,
            )
            if (targetDate != null) {
                TargetDatePill(
                    targetDate = targetDate,
                    today = targetDate,
                )
            }
        }
    }
}
