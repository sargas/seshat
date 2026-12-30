package net.neoturbine.seshat.presentation.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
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
    onExportDataClick: () -> Unit = {},
    isExportingData: Boolean = false,
    onDeleteAccountClick: () -> Unit = {},
    isDeletingAccount: Boolean = false,
) {
    val colorScheme = MaterialTheme.colorScheme
    val displayName =
        userAccount?.displayName
            ?: userAccount?.email
            ?: stringResource(R.string.settings_account_default_name)
    val locale = LocalLocale.current.platformLocale
    val initial = displayName.firstOrNull { it.isLetterOrDigit() }?.toString()?.uppercase(locale) ?: "S"

    EditorialCard(
        modifier = modifier.testTag("settings_account_sync_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AccountIdentity(userAccount = userAccount, displayName = displayName, initial = initial)

            SyncStatusPill(isOffline = isOffline)

            Text(
                text = stringResource(R.string.settings_sync_note),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )

            if (userAccount != null) {
                HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountActionButton(
                        label = stringResource(R.string.settings_export_data_action),
                        iconRes = R.drawable.ic_download,
                        enabled = !isOffline && !isExportingData && !isDeletingAccount,
                        testTag = "settings_export_data_button",
                        onClick = onExportDataClick,
                        isInProgress = isExportingData,
                        inProgressLabel = stringResource(R.string.settings_export_data_in_progress),
                        progressTestTag = "settings_export_data_progress",
                    )
                    AccountActionButton(
                        label = stringResource(R.string.settings_sign_out_action),
                        iconRes = R.drawable.ic_logout,
                        enabled = !isDeletingAccount && !isExportingData,
                        testTag = "settings_sign_out_button",
                        onClick = onSignOutClick,
                    )
                    AccountActionButton(
                        label = stringResource(R.string.settings_delete_account_action),
                        iconRes = R.drawable.ic_delete_outline,
                        enabled = !isOffline && !isDeletingAccount && !isExportingData,
                        testTag = "settings_delete_account_button",
                        onClick = onDeleteAccountClick,
                        outlined = false,
                        isDestructive = true,
                        isInProgress = isDeletingAccount,
                        inProgressLabel = stringResource(R.string.settings_delete_account_in_progress),
                        progressTestTag = "settings_delete_account_progress",
                    )
                    if (isOffline) {
                        Text(
                            text = stringResource(R.string.settings_delete_account_offline_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("settings_delete_account_offline_note"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountIdentity(
    userAccount: UserAccount?,
    displayName: String,
    initial: String,
) {
    val colorScheme = MaterialTheme.colorScheme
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
}

@Composable
private fun SyncStatusPill(isOffline: Boolean) {
    val colorScheme = MaterialTheme.colorScheme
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
                        if (isOffline) R.string.sync_offline_pill else R.string.settings_sync_status_active,
                    ),
                style = MaterialTheme.typography.labelMedium,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AccountActionButton(
    label: String,
    @DrawableRes iconRes: Int,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    outlined: Boolean = true,
    isDestructive: Boolean = false,
    isInProgress: Boolean = false,
    inProgressLabel: String? = null,
    progressTestTag: String? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    val activeColor = if (isDestructive) colorScheme.error else colorScheme.onSurface
    val contentColor = if (enabled || isInProgress) activeColor else colorScheme.onSurfaceVariant
    val progressColor = if (isDestructive) colorScheme.error else colorScheme.primary
    val buttonModifier =
        modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag(testTag)

    if (outlined) {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, colorScheme.outline),
            modifier = buttonModifier,
        ) {
            AccountActionButtonContent(
                label = label,
                iconRes = iconRes,
                contentColor = contentColor,
                progressColor = progressColor,
                isInProgress = isInProgress,
                inProgressLabel = inProgressLabel,
                progressTestTag = progressTestTag,
            )
        }
    } else {
        TextButton(
            onClick = onClick,
            enabled = enabled,
            shape = RoundedCornerShape(10.dp),
            modifier = buttonModifier,
        ) {
            AccountActionButtonContent(
                label = label,
                iconRes = iconRes,
                contentColor = contentColor,
                progressColor = progressColor,
                isInProgress = isInProgress,
                inProgressLabel = inProgressLabel,
                progressTestTag = progressTestTag,
            )
        }
    }
}

@Composable
private fun RowScope.AccountActionButtonContent(
    label: String,
    @DrawableRes iconRes: Int,
    contentColor: Color,
    progressColor: Color,
    isInProgress: Boolean,
    inProgressLabel: String?,
    progressTestTag: String?,
) {
    if (isInProgress) {
        CircularProgressIndicator(
            strokeWidth = 2.dp,
            color = progressColor,
            modifier =
                Modifier
                    .size(16.dp)
                    .then(progressTestTag?.let(Modifier::testTag) ?: Modifier),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = inProgressLabel.orEmpty(),
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
        )
    } else {
        Icon(
            imageVector = ImageVector.vectorResource(iconRes),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
        )
    }
}
