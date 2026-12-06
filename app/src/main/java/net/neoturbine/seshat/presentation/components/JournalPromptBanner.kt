package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val LARGE_FONT_SCALE_THRESHOLD = 1.5f

@Composable
internal fun JournalPromptBanner(
    leadingIcon: ImageVector,
    title: String,
    actionLabel: String,
    contentDescription: String,
    bannerTestTag: String,
    titleTestTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    actionTestTag: String? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    val isLargeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outline),
        modifier =
            modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .semantics {
                    this.contentDescription = contentDescription
                    role = Role.Button
                }.testTag(bannerTestTag),
    ) {
        if (isLargeFont) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clearAndSetSemantics {}
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BannerTitleContent(
                    leadingIcon = leadingIcon,
                    title = title,
                    titleTestTag = titleTestTag,
                )
                BannerActionContent(
                    actionLabel = actionLabel,
                    actionTestTag = actionTestTag,
                )
            }
        } else {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clearAndSetSemantics {}
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BannerTitleContent(
                    leadingIcon = leadingIcon,
                    title = title,
                    titleTestTag = titleTestTag,
                    modifier = Modifier.weight(1f),
                )

                Spacer(modifier = Modifier.width(12.dp))

                BannerActionContent(
                    actionLabel = actionLabel,
                    actionTestTag = actionTestTag,
                )
            }
        }
    }
}

@Composable
private fun BannerTitleContent(
    leadingIcon: ImageVector,
    title: String,
    titleTestTag: String,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = title,
            style =
                MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                ),
            color = colorScheme.onSurface,
            modifier = Modifier.testTag(titleTestTag),
        )
    }
}

@Composable
private fun BannerActionContent(
    actionLabel: String,
    actionTestTag: String?,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        Text(
            text = actionLabel,
            style =
                MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                ),
            color = colorScheme.primary,
            modifier =
                if (actionTestTag != null) {
                    Modifier.testTag(actionTestTag)
                } else {
                    Modifier
                },
        )
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
            contentDescription = null,
            tint = colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
    }
}
