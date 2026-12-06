package net.neoturbine.seshat.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.rollover.RolloverSyncNotice

/**
 * Sticky bottom commit footer for Monthly Reflection showing inline commit errors,
 * calm sync-refresh notices, and the commit CTA for the target calendar month.
 */
@Composable
fun RolloverCommitBar(
    canCommit: Boolean,
    isCommitting: Boolean,
    hasCommitError: Boolean,
    targetMonthName: String,
    onDismissError: () -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
    syncNotice: RolloverSyncNotice? = null,
    onDismissSyncNotice: () -> Unit = {},
) {
    val colorScheme = MaterialTheme.colorScheme

    Surface(
        color = colorScheme.surface,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = 0.75.dp,
                color = colorScheme.outlineVariant.copy(alpha = 0.75f),
            )
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SyncNoticeBanner(visible = syncNotice != null, onDismiss = onDismissSyncNotice)
                if (hasCommitError) CommitErrorBanner(onDismiss = onDismissError)
                CommitRolloverButton(
                    canCommit = canCommit,
                    isCommitting = isCommitting,
                    targetMonthName = targetMonthName,
                    onCommit = onCommit,
                )
            }
        }
    }
}

@Composable
private fun SyncNoticeBanner(
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        StatusBanner(
            text = stringResource(R.string.rollover_notice_queue_refreshed),
            containerColor = colorScheme.secondaryContainer,
            contentColor = colorScheme.onSecondaryContainer,
            testTag = "rollover_sync_notice_banner",
            liveRegion = LiveRegionMode.Polite,
            onDismiss = onDismiss,
            dismissButtonTestTag = "rollover_sync_notice_dismiss_button",
        )
    }
}

@Composable
private fun CommitErrorBanner(onDismiss: () -> Unit) {
    val colorScheme = MaterialTheme.colorScheme
    StatusBanner(
        text = stringResource(R.string.rollover_error_commit),
        containerColor = colorScheme.errorContainer,
        contentColor = colorScheme.onErrorContainer,
        testTag = "rollover_error_banner",
        liveRegion = LiveRegionMode.Assertive,
        onDismiss = onDismiss,
        dismissButtonTestTag = "rollover_error_dismiss_button",
    )
}

@Composable
private fun StatusBanner(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    testTag: String,
    liveRegion: LiveRegionMode,
    onDismiss: () -> Unit,
    dismissButtonTestTag: String,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics { this.liveRegion = liveRegion }
                .testTag(testTag),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier =
                    Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(dismissButtonTestTag),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.action_dismiss),
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun CommitRolloverButton(
    canCommit: Boolean,
    isCommitting: Boolean,
    targetMonthName: String,
    onCommit: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val committingCd = stringResource(R.string.rollover_committing_cd, targetMonthName)
    Button(
        onClick = onCommit,
        enabled = canCommit,
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("rollover_commit_button"),
    ) {
        if (isCommitting) {
            CircularProgressIndicator(
                modifier =
                    Modifier
                        .size(18.dp)
                        .semantics { contentDescription = committingCd },
                color = colorScheme.onPrimary,
                strokeWidth = 2.dp,
            )
        } else {
            Text(
                text = stringResource(R.string.rollover_commit_button, targetMonthName),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}
