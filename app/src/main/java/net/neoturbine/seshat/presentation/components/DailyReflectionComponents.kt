package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R

/**
 * Calm, guilt-free invitation banner displayed at the top of the Feed screen when today's
 * Daily Reflection has not yet been read.
 *
 * Intentionally identical whether 1 day or many days have elapsed since the previous reflection,
 * and never blocks Quick Capture or task interactions.
 */
@Composable
fun DailyReflectionBanner(
    onStartDailyReflection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    JournalPromptBanner(
        leadingIcon = ImageVector.vectorResource(R.drawable.ic_menu_book_outlined),
        title = stringResource(R.string.daily_reflection_banner_title),
        actionLabel = stringResource(R.string.daily_reflection_banner_action),
        contentDescription = stringResource(R.string.daily_reflection_banner_cd),
        bannerTestTag = "daily_reflection_banner",
        titleTestTag = "daily_reflection_banner_title",
        onClick = onStartDailyReflection,
        modifier = modifier,
    )
}

/**
 * Scrollable end-of-page completion control shown at the bottom of the Daily Reflection list.
 * Marking today's reflection as read hides this card for the rest of the day (unless undone).
 */
@Composable
fun DailyReflectionCompletionFooter(
    onCompleteReflection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(top = 24.dp, bottom = 8.dp),
    ) {
        HorizontalDivider(
            thickness = 0.75.dp,
            color = colorScheme.outlineVariant.copy(alpha = 0.7f),
        )
        Spacer(modifier = Modifier.height(20.dp))

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, colorScheme.outlineVariant),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag("daily_reflection_completion_card"),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.daily_reflection_footer_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.daily_reflection_footer_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }

                FilledTonalButton(
                    onClick = onCompleteReflection,
                    shape = RoundedCornerShape(12.dp),
                    colors =
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = colorScheme.primaryContainer,
                            contentColor = colorScheme.onPrimaryContainer,
                        ),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("daily_reflection_complete_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.daily_reflection_complete_action),
                        style =
                            MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                    )
                }
            }
        }
    }
}
