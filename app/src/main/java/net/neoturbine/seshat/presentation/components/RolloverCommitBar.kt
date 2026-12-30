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
import androidx.compose.ui.graphics.Color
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
import net.neoturbine.seshat.domain.model.RolloverMode

/**
 * Sticky bottom commit footer for Monthly Reflection showing inline commit errors,
 * calm sync-refresh notices, and the commit CTA for the target calendar month.
 */
@Composable
fun RolloverCommitBar(
    state: RolloverCommitBarState,
    onCommit: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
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
                OfflineRolloverNoticeBanner(
                    visible = state.isOffline,
                    mode = state.mode,
                    targetMonthName = state.targetMonthName,
                )
                SyncNoticeBanner(visible = state.hasNewSyncedTasks, onDismiss = onDismissSyncNotice)
                CommitErrorBanner(visible = state.hasCommitError, onDismiss = onDismissError)
                CommitRolloverButton(
                    canCommit = state.canCommit,
                    isCommitting = state.isCommitting,
                    mode = state.mode,
                    targetMonthName = state.targetMonthName,
                    onCommit = onCommit,
                )
            }
        }
    }
}

@Composable
private fun OfflineRolloverNoticeBanner(
    visible: Boolean,
    mode: RolloverMode,
    targetMonthName: String,
) {
    val colorScheme = MaterialTheme.colorScheme
    val noticeText =
        when (mode) {
            RolloverMode.MONTHLY_ADVANCE -> {
                stringResource(R.string.rollover_offline_notice, targetMonthName)
            }

            RolloverMode.LATE_SYNCED_RECOVERY -> {
                stringResource(R.string.rollover_recovery_offline_notice)
            }
        }
    AnimatedStatusBanner(
        visible = visible,
        text = noticeText,
        containerColor = colorScheme.secondaryContainer,
        contentColor = colorScheme.onSecondaryContainer,
        testTag = "rollover_offline_notice_banner",
        liveRegion = LiveRegionMode.Polite,
    )
}

@Composable
private fun SyncNoticeBanner(
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    AnimatedStatusBanner(
        visible = visible,
        text = stringResource(R.string.rollover_notice_queue_refreshed),
        containerColor = colorScheme.secondaryContainer,
        contentColor = colorScheme.onSecondaryContainer,
        testTag = "rollover_sync_notice_banner",
        liveRegion = LiveRegionMode.Polite,
        onDismiss = onDismiss,
        dismissButtonTestTag = "rollover_sync_notice_dismiss_button",
    )
}

@Composable
private fun CommitErrorBanner(
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    AnimatedStatusBanner(
        visible = visible,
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
private fun AnimatedStatusBanner(
    visible: Boolean,
    text: String,
    containerColor: Color,
    contentColor: Color,
    testTag: String,
    liveRegion: LiveRegionMode,
    onDismiss: (() -> Unit)? = null,
    dismissButtonTestTag: String? = null,
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        StatusBanner(
            text = text,
            containerColor = containerColor,
            contentColor = contentColor,
            testTag = testTag,
            liveRegion = liveRegion,
            onDismiss = onDismiss,
            dismissButtonTestTag = dismissButtonTestTag,
        )
    }
}

@Composable
private fun StatusBanner(
    text: String,
    containerColor: Color,
    contentColor: Color,
    testTag: String,
    liveRegion: LiveRegionMode,
    onDismiss: (() -> Unit)? = null,
    dismissButtonTestTag: String? = null,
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
        val rowPadding =
            if (onDismiss != null) {
                PaddingValues(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
            } else {
                PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            }
        Row(
            modifier = Modifier.fillMaxWidth().padding(rowPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                modifier = Modifier.weight(1f),
            )
            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier =
                        Modifier
                            .minimumInteractiveComponentSize()
                            .then(dismissButtonTestTag?.let(Modifier::testTag) ?: Modifier),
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
}

@Composable
private fun CommitRolloverButton(
    canCommit: Boolean,
    isCommitting: Boolean,
    mode: RolloverMode,
    targetMonthName: String,
    onCommit: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val committingCd =
        when (mode) {
            RolloverMode.MONTHLY_ADVANCE -> stringResource(R.string.rollover_committing_cd, targetMonthName)
            RolloverMode.LATE_SYNCED_RECOVERY -> stringResource(R.string.rollover_recovery_committing_cd)
        }
    val buttonLabel =
        when (mode) {
            RolloverMode.MONTHLY_ADVANCE -> stringResource(R.string.rollover_commit_button, targetMonthName)
            RolloverMode.LATE_SYNCED_RECOVERY -> stringResource(R.string.rollover_recovery_commit_button)
        }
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
                text = buttonLabel,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}
