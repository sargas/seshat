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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.rollover.RolloverSyncNotice

/**
 * Sticky bottom commit footer for Monthly Reflection showing inline commit errors,
 * calm sync-refresh notices, live triage progress counts, and the commit CTA for the target calendar month.
 */
@Composable
fun RolloverCommitBar(
    totalCount: Int,
    decidedCount: Int,
    carryOverCount: Int,
    markDoneCount: Int,
    crossOutCount: Int,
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
                AnimatedVisibility(
                    visible = syncNotice != null,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colorScheme.secondaryContainer,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("rollover_sync_notice_banner"),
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
                                text = stringResource(R.string.rollover_notice_queue_refreshed),
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = onDismissSyncNotice,
                                modifier =
                                    Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("rollover_sync_notice_dismiss_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.action_dismiss),
                                    tint = colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                if (hasCommitError) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colorScheme.errorContainer,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("rollover_error_banner"),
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
                                text = stringResource(R.string.rollover_error_commit),
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = onDismissError,
                                modifier =
                                    Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("rollover_error_dismiss_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.action_dismiss),
                                    tint = colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                if (totalCount > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text =
                                stringResource(
                                    R.string.rollover_progress_count,
                                    decidedCount,
                                    totalCount,
                                ),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurface,
                            modifier = Modifier.testTag("rollover_progress_text"),
                        )
                        Text(
                            text =
                                stringResource(
                                    R.string.rollover_tally_summary,
                                    carryOverCount,
                                    markDoneCount,
                                    crossOutCount,
                                ),
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("rollover_tally_text"),
                        )
                    }
                }

                Button(
                    onClick = onCommit,
                    enabled = canCommit,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 14.dp),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("rollover_commit_button"),
                ) {
                    if (isCommitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.rollover_commit_button, targetMonthName),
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
}
