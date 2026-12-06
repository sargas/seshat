package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.UserAccount

/**
 * Stateless Google Account & Cloud Sync status card rendered inside Settings, showing the
 * active account identity, live online/offline sync status pill, and sign-out trigger.
 */
@Composable
fun AccountSyncCard(
    userAccount: UserAccount?,
    isOffline: Boolean,
    onSignOutClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val displayName =
        userAccount?.displayName
            ?: userAccount?.email
            ?: stringResource(R.string.settings_account_default_name)
    val initial = displayName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "S"

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("settings_account_sync_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = colorScheme.primaryContainer,
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = initial,
                            style = MaterialTheme.typography.titleMedium,
                            color = colorScheme.onPrimaryContainer,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("settings_account_name"),
                    )
                    val accountEmail = userAccount?.email
                    if (!accountEmail.isNullOrBlank() && accountEmail != displayName) {
                        Text(
                            text = accountEmail,
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("settings_account_email"),
                        )
                    }
                }
            }

            // Live status pill (online vs offline)
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colorScheme.surface,
                border = BorderStroke(1.dp, colorScheme.outlineVariant),
            ) {
                Row(
                    modifier =
                        Modifier
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("settings_sync_status_pill"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector =
                            ImageVector.vectorResource(
                                if (isOffline) R.drawable.ic_cloud_off else R.drawable.ic_cloud_done,
                            ),
                        contentDescription = null,
                        tint = if (isOffline) colorScheme.tertiary else colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text =
                            stringResource(
                                if (isOffline) {
                                    R.string.settings_sync_status_offline
                                } else {
                                    R.string.settings_sync_status_active
                                },
                            ),
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(
                text = stringResource(R.string.settings_sync_note),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )

            if (userAccount != null) {
                HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)

                OutlinedButton(
                    onClick = onSignOutClick,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, colorScheme.outline),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("settings_sign_out_button"),
                ) {
                    Icon(
                        imageVector = ImageVector.vectorResource(R.drawable.ic_logout),
                        contentDescription = null,
                        tint = colorScheme.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_sign_out_action),
                        style = MaterialTheme.typography.labelLarge,
                        color = colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
