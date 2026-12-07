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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.ui.theme.JetBrainsMonoFontFamily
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
    val locale = LocalLocale.current.platformLocale
    val sampleTargetDate = remember(locale) { formatShortMonthDay(previewSampleTargetDate, locale) }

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
                glyph = "•",
                useMonoGlyph = false,
                title = stringResource(R.string.settings_preview_open_with_date),
                inkColor = openInk,
                isOpen = true,
                targetDateLabel = stringResource(R.string.target_date_pill, sampleTargetDate),
            )

            PreviewTaskLine(
                glyph = "•",
                useMonoGlyph = false,
                title = stringResource(R.string.settings_preview_open_plain),
                inkColor = openInk,
                isOpen = true,
            )

            PreviewTaskLine(
                glyph = "x",
                useMonoGlyph = true,
                title = stringResource(R.string.settings_preview_done),
                inkColor = resolvedInk,
                isOpen = false,
            )

            PreviewTaskLine(
                glyph = "•",
                useMonoGlyph = false,
                title = stringResource(R.string.settings_preview_crossed_out),
                inkColor = resolvedInk,
                isOpen = false,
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
    glyph: String,
    useMonoGlyph: Boolean,
    title: String,
    inkColor: Color,
    isOpen: Boolean,
    targetDateLabel: String? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.defaultMinSize(minWidth = 20.dp, minHeight = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = glyph,
                color = inkColor,
                fontFamily =
                    if (useMonoGlyph) {
                        JetBrainsMonoFontFamily
                    } else {
                        MaterialTheme.typography.bodyLarge.fontFamily
                    },
                fontSize = if (useMonoGlyph) 15.sp else 19.sp,
                fontWeight = if (useMonoGlyph) FontWeight.Medium else FontWeight.SemiBold,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style =
                    MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isOpen) FontWeight.Medium else FontWeight.Normal,
                        textDecoration = if (isOpen) TextDecoration.None else TextDecoration.LineThrough,
                    ),
                color = inkColor,
            )
            if (targetDateLabel != null) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = colorScheme.tertiaryContainer,
                ) {
                    Text(
                        text = targetDateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}
