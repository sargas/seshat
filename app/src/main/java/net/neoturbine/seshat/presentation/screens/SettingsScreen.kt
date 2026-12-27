package net.neoturbine.seshat.presentation.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.BuildConfig
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.adaptive.LARGE_FONT_SCALE_THRESHOLD
import net.neoturbine.seshat.presentation.components.AccountSyncCard
import net.neoturbine.seshat.presentation.components.EditorialTopBar
import net.neoturbine.seshat.presentation.components.LiveInkPreviewCard
import net.neoturbine.seshat.presentation.components.SeshatBrandBadge
import net.neoturbine.seshat.presentation.settings.AccountDeletionError
import net.neoturbine.seshat.presentation.settings.AccountManagementActions
import net.neoturbine.seshat.presentation.settings.JournalExportError
import net.neoturbine.seshat.presentation.settings.SettingsIntent
import net.neoturbine.seshat.presentation.settings.SettingsUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onIntent: (SettingsIntent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    accountManagement: AccountManagementActions = AccountManagementActions(),
    onOpenExternalUrl: ((String) -> Unit)? = null,
    onOpenLicenses: () -> Unit = {},
) {
    val isLargeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    var showSignOutConfirm by rememberSaveable { mutableStateOf(false) }
    var showDeleteAccountConfirm by rememberSaveable { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .testTag("settings_screen"),
        ) {
            EditorialTopBar(
                title = stringResource(R.string.settings_title),
                subtitle = stringResource(R.string.settings_subtitle),
                onNavigateBack = onNavigateBack,
                backContentDescription = stringResource(R.string.settings_back_cd),
                backButtonTestTag = "settings_back_button",
                titleTestTag = "settings_title",
            )

            SettingsContentList(
                uiState = uiState,
                isLargeFont = isLargeFont,
                isDeletingAccount = accountManagement.deletionState.isDeleting,
                onIntent = onIntent,
                onSignOutRequest = { showSignOutConfirm = true },
                onDeleteAccountRequest = { showDeleteAccountConfirm = true },
                onOpenExternalUrl = onOpenExternalUrl,
                onOpenLicenses = onOpenLicenses,
            )
        }
    }

    SettingsDialogs(
        uiState = uiState,
        showSignOutConfirm = showSignOutConfirm,
        showDeleteAccountConfirm = showDeleteAccountConfirm,
        deletionError = accountManagement.deletionState.error,
        onDismissSignOut = { showSignOutConfirm = false },
        onConfirmSignOut = {
            showSignOutConfirm = false
            accountManagement.onSignOut()
        },
        onDismissDeleteAccount = { showDeleteAccountConfirm = false },
        onExportBeforeDelete = {
            showDeleteAccountConfirm = false
            onIntent(SettingsIntent.RequestExportJournal)
        },
        onConfirmDeleteAccount = {
            showDeleteAccountConfirm = false
            accountManagement.onDeleteAccount()
        },
        onDismissDeleteAccountError = accountManagement.onDismissDeleteAccountError,
        onDismissExportError = { onIntent(SettingsIntent.DismissExportError) },
    )
}

@Composable
private fun SettingsContentList(
    uiState: SettingsUiState,
    isLargeFont: Boolean,
    isDeletingAccount: Boolean,
    onIntent: (SettingsIntent) -> Unit,
    onSignOutRequest: () -> Unit,
    onDeleteAccountRequest: () -> Unit,
    onOpenExternalUrl: ((String) -> Unit)? = null,
    onOpenLicenses: () -> Unit = {},
) {
    LazyColumn(
        modifier =
            Modifier
                .fillMaxSize()
                .testTag("settings_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item(key = "section_appearance") {
            AppearanceSettingsSection(
                displayPreferences = uiState.displayPreferences,
                isLargeFont = isLargeFont,
                onIntent = onIntent,
            )
        }
        item(key = "section_durability") {
            AccountSettingsSection(
                uiState = uiState,
                isDeletingAccount = isDeletingAccount,
                onExportDataRequest = { onIntent(SettingsIntent.RequestExportJournal) },
                onSignOutRequest = onSignOutRequest,
                onDeleteAccountRequest = onDeleteAccountRequest,
            )
        }
        item(key = "section_privacy") {
            PrivacySettingsSection(
                crashDiagnosticsEnabled = uiState.crashDiagnosticsEnabled,
                onToggleCrashDiagnostics = { enabled ->
                    onIntent(SettingsIntent.SetCrashDiagnosticsEnabled(enabled))
                },
            )
        }
        item(key = "section_about") {
            AboutSettingsSection(
                onOpenExternalUrl = onOpenExternalUrl,
                onOpenLicenses = onOpenLicenses,
            )
        }
        item(key = "section_attribution") {
            BulletJournalAttributionSection(
                onOpenExternalUrl = onOpenExternalUrl,
            )
        }
    }
}

@Composable
private fun SettingsDialogs(
    uiState: SettingsUiState,
    showSignOutConfirm: Boolean,
    showDeleteAccountConfirm: Boolean,
    deletionError: AccountDeletionError?,
    onDismissSignOut: () -> Unit,
    onConfirmSignOut: () -> Unit,
    onDismissDeleteAccount: () -> Unit,
    onExportBeforeDelete: () -> Unit = {},
    onConfirmDeleteAccount: () -> Unit = {},
    onDismissDeleteAccountError: () -> Unit = {},
    onDismissExportError: () -> Unit = {},
) {
    if (showSignOutConfirm) {
        SettingsAlertDialog(
            titleRes = R.string.settings_sign_out_dialog_title,
            bodyRes = R.string.settings_sign_out_dialog_body,
            confirmLabelRes = R.string.settings_sign_out_confirm,
            dialogTestTag = "settings_sign_out_dialog",
            confirmButtonTestTag = "settings_sign_out_confirm_button",
            onConfirm = onConfirmSignOut,
            onDismiss = onDismissSignOut,
            isDestructive = true,
            dismissLabelRes = R.string.action_cancel,
            dismissButtonTestTag = "settings_sign_out_cancel_button",
        )
    }
    if (showDeleteAccountConfirm) {
        DeleteAccountConfirmDialog(
            canExport = !uiState.isOffline && !uiState.isExporting,
            onExportFirst = onExportBeforeDelete,
            onConfirmDelete = onConfirmDeleteAccount,
            onDismiss = onDismissDeleteAccount,
        )
    }
    deletionError?.let { error ->
        val messageRes =
            when (error) {
                AccountDeletionError.OFFLINE -> R.string.settings_delete_account_error_offline
                AccountDeletionError.WRONG_ACCOUNT -> R.string.settings_delete_account_error_wrong_account
                AccountDeletionError.GENERIC -> R.string.settings_delete_account_error_generic
            }
        SettingsAlertDialog(
            titleRes = R.string.settings_delete_account_error_title,
            bodyRes = messageRes,
            confirmLabelRes = R.string.action_dismiss,
            dialogTestTag = "settings_delete_account_error_dialog",
            confirmButtonTestTag = "settings_delete_account_error_dismiss_button",
            onConfirm = onDismissDeleteAccountError,
            onDismiss = onDismissDeleteAccountError,
        )
    }
    uiState.exportError?.let { error ->
        val messageRes =
            when (error) {
                JournalExportError.OFFLINE -> R.string.settings_export_error_offline
                JournalExportError.WRITE_FAILED -> R.string.settings_export_error_write
                JournalExportError.GENERIC -> R.string.settings_export_error_generic
            }
        SettingsAlertDialog(
            titleRes = R.string.settings_export_error_title,
            bodyRes = messageRes,
            confirmLabelRes = R.string.action_dismiss,
            dialogTestTag = "settings_export_error_dialog",
            confirmButtonTestTag = "settings_export_error_dismiss_button",
            onConfirm = onDismissExportError,
            onDismiss = onDismissExportError,
        )
    }
}

@Composable
private fun DeleteAccountConfirmDialog(
    canExport: Boolean,
    onExportFirst: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.settings_delete_account_dialog_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_delete_account_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = onExportFirst,
                    enabled = canExport,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, colorScheme.outline),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("settings_delete_account_export_button"),
                ) {
                    Icon(
                        imageVector = ImageVector.vectorResource(R.drawable.ic_download),
                        contentDescription = null,
                        tint = if (canExport) colorScheme.onSurface else colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_delete_account_export_first),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (canExport) colorScheme.onSurface else colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirmDelete,
                modifier =
                    Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("settings_delete_account_confirm_button"),
            ) {
                Text(
                    text = stringResource(R.string.settings_delete_account_confirm),
                    color = colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier =
                    Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("settings_delete_account_cancel_button"),
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
        modifier = Modifier.testTag("settings_delete_account_dialog"),
    )
}

@Composable
private fun AppearanceSettingsSection(
    displayPreferences: net.neoturbine.seshat.domain.model.DisplayPreferences,
    isLargeFont: Boolean,
    onIntent: (SettingsIntent) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsSectionHeading(title = stringResource(R.string.settings_section_appearance))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ThemePreferenceSetting(displayPreferences.themePreference, isLargeFont) { preference ->
                    onIntent(SettingsIntent.SelectThemePreference(preference))
                }
                HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)
                DynamicColorSetting(displayPreferences.dynamicColor) { enabled ->
                    onIntent(SettingsIntent.SetDynamicColor(enabled))
                }
            }
        }
        LiveInkPreviewCard(dynamicColorEnabled = displayPreferences.dynamicColor)
    }
}

@Composable
private fun ThemePreferenceSetting(
    selectedPreference: ThemePreference,
    isLargeFont: Boolean,
    onSelect: (ThemePreference) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.settings_theme_label),
            style = MaterialTheme.typography.titleSmall,
            color = colorScheme.onSurface,
        )
        ThemePreferenceSelector(selectedPreference, isLargeFont, onSelect)
    }
}

@Composable
private fun DynamicColorSetting(
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .toggleable(value = enabled, role = Role.Switch, onValueChange = onChange)
                .testTag("settings_dynamic_color_row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.settings_dynamic_color_title),
                style = MaterialTheme.typography.titleSmall,
                color = colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.settings_dynamic_color_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = enabled, onCheckedChange = null, modifier = Modifier.testTag("settings_dynamic_color_switch"))
    }
}

@Composable
private fun AccountSettingsSection(
    uiState: SettingsUiState,
    isDeletingAccount: Boolean,
    onExportDataRequest: () -> Unit,
    onSignOutRequest: () -> Unit,
    onDeleteAccountRequest: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsSectionHeading(title = stringResource(R.string.settings_section_durability))
        AccountSyncCard(
            userAccount = uiState.userAccount,
            isOffline = uiState.isOffline,
            onExportDataClick = onExportDataRequest,
            isExportingData = uiState.isExporting,
            onSignOutClick = onSignOutRequest,
            onDeleteAccountClick = onDeleteAccountRequest,
            isDeletingAccount = isDeletingAccount,
        )
    }
}

@Composable
private fun PrivacySettingsSection(
    crashDiagnosticsEnabled: Boolean,
    onToggleCrashDiagnostics: (Boolean) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsSectionHeading(title = stringResource(R.string.settings_section_privacy))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().testTag("settings_privacy_card"),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .toggleable(
                            value = crashDiagnosticsEnabled,
                            role = Role.Switch,
                            onValueChange = onToggleCrashDiagnostics,
                        ).testTag("settings_crash_diagnostics_row")
                        .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.settings_crash_diagnostics_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_crash_diagnostics_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = crashDiagnosticsEnabled,
                    onCheckedChange = null,
                    modifier = Modifier.testTag("settings_crash_diagnostics_switch"),
                )
            }
        }
    }
}

@Composable
private fun AboutSettingsSection(
    onOpenExternalUrl: ((String) -> Unit)?,
    onOpenLicenses: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val openInNewIcon = ImageVector.vectorResource(R.drawable.ic_open_in_new)
    val sourceCodeUrl = stringResource(R.string.source_code_url)
    val feedbackIssuesUrl = stringResource(R.string.feedback_issues_url)
    val privacyPolicyUrl = stringResource(R.string.privacy_policy_url)
    val termsOfUseUrl = stringResource(R.string.terms_of_use_url)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsSectionHeading(title = stringResource(R.string.settings_section_about))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, colorScheme.outlineVariant),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag("settings_about_card"),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                AboutCardHeader()
                HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)
                AboutActionRow(
                    label = stringResource(R.string.settings_about_source_code),
                    trailingIcon = openInNewIcon,
                    testTag = "settings_source_code_button",
                    onClick = { openExternalUrl(uriHandler, sourceCodeUrl, onOpenExternalUrl) },
                )
                AboutCardRowDivider()
                AboutActionRow(
                    label = stringResource(R.string.settings_about_feedback),
                    trailingIcon = openInNewIcon,
                    testTag = "settings_feedback_button",
                    onClick = { openExternalUrl(uriHandler, feedbackIssuesUrl, onOpenExternalUrl) },
                )
                AboutCardRowDivider()
                AboutActionRow(
                    label = stringResource(R.string.privacy_policy_label),
                    trailingIcon = openInNewIcon,
                    testTag = "settings_privacy_policy_button",
                    onClick = { openExternalUrl(uriHandler, privacyPolicyUrl, onOpenExternalUrl) },
                )
                AboutCardRowDivider()
                AboutActionRow(
                    label = stringResource(R.string.terms_of_use_label),
                    trailingIcon = openInNewIcon,
                    testTag = "settings_terms_of_use_button",
                    onClick = { openExternalUrl(uriHandler, termsOfUseUrl, onOpenExternalUrl) },
                )
                AboutCardRowDivider()
                AboutActionRow(
                    label = stringResource(R.string.settings_about_open_source_licenses),
                    trailingIcon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    testTag = "settings_open_source_licenses_button",
                    trailingIconSize = 20.dp,
                    onClick = onOpenLicenses,
                )
            }
        }
    }
}

@Composable
private fun AboutCardHeader() {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SeshatBrandBadge(markTestTag = "settings_about_brand_mark")
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.labelMedium,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("settings_about_version"),
            )
            Text(
                text = stringResource(R.string.settings_about_note),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AboutCardRowDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        thickness = 1.dp,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun AboutActionRow(
    label: String,
    trailingIcon: ImageVector,
    testTag: String,
    onClick: () -> Unit,
    trailingIconSize: Dp = 18.dp,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .minimumInteractiveComponentSize()
                .clickable(role = Role.Button, onClick = onClick)
                .testTag(testTag)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = trailingIcon,
            contentDescription = null,
            tint = colorScheme.onSurfaceVariant,
            modifier = Modifier.size(trailingIconSize),
        )
    }
}

@Composable
private fun BulletJournalAttributionSection(onOpenExternalUrl: ((String) -> Unit)?) {
    val colorScheme = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val bulletJournalUrl = stringResource(R.string.bullet_journal_url)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp)
                .padding(bottom = 12.dp)
                .testTag("settings_about_attribution"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_about_inspiration),
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("settings_about_inspiration"),
        )
        TextButton(
            onClick = { openExternalUrl(uriHandler, bulletJournalUrl, onOpenExternalUrl) },
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
            modifier = Modifier.minimumInteractiveComponentSize().testTag("settings_bullet_journal_link_button"),
        ) {
            Text(
                text = stringResource(R.string.settings_about_bullet_journal_link),
                style = MaterialTheme.typography.labelLarge,
                color = colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = ImageVector.vectorResource(R.drawable.ic_open_in_new),
                contentDescription = null,
                tint = colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

internal fun openExternalUrl(
    uriHandler: androidx.compose.ui.platform.UriHandler,
    url: String,
    onOpenExternalUrl: ((String) -> Unit)?,
) {
    openExternalUri(
        uriHandler = uriHandler,
        url = url,
        onOpenOverride = onOpenExternalUrl?.let { handler -> { handler(url) } },
    )
}

internal fun openExternalUri(
    uriHandler: androidx.compose.ui.platform.UriHandler,
    url: String,
    onOpenOverride: (() -> Unit)?,
) {
    if (onOpenOverride != null) {
        onOpenOverride()
    } else {
        try {
            uriHandler.openUri(url)
        } catch (_: IllegalArgumentException) {
            // No browser available on device to handle the link.
        }
    }
}

@Composable
private fun SettingsAlertDialog(
    @StringRes titleRes: Int,
    @StringRes bodyRes: Int,
    @StringRes confirmLabelRes: Int,
    dialogTestTag: String,
    confirmButtonTestTag: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    isDestructive: Boolean = false,
    @StringRes dismissLabelRes: Int? = null,
    dismissButtonTestTag: String? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text = stringResource(bodyRes),
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.minimumInteractiveComponentSize().testTag(confirmButtonTestTag),
            ) {
                Text(
                    text = stringResource(confirmLabelRes),
                    color = if (isDestructive) colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified,
                )
            }
        },
        dismissButton =
            dismissLabelRes?.let { labelRes ->
                {
                    TextButton(
                        onClick = onDismiss,
                        modifier =
                            Modifier
                                .minimumInteractiveComponentSize()
                                .then(dismissButtonTestTag?.let(Modifier::testTag) ?: Modifier),
                    ) {
                        Text(text = stringResource(labelRes))
                    }
                }
            },
        modifier = Modifier.testTag(dialogTestTag),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemePreferenceSelector(
    selectedPreference: ThemePreference,
    isLargeFont: Boolean,
    onSelect: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier,
) {
    val themeOptions =
        listOf(
            ThemeOption(ThemePreference.SYSTEM, R.string.settings_theme_system, "settings_theme_system"),
            ThemeOption(ThemePreference.LIGHT, R.string.settings_theme_light, "settings_theme_light"),
            ThemeOption(ThemePreference.DARK, R.string.settings_theme_dark, "settings_theme_dark"),
        )

    if (isLargeFont) {
        LargeFontThemeOptions(themeOptions, selectedPreference, onSelect, modifier)
    } else {
        SegmentedThemeOptions(themeOptions, selectedPreference, onSelect, modifier)
    }
}

private data class ThemeOption(
    val preference: ThemePreference,
    val labelRes: Int,
    val testTag: String,
)

@Composable
private fun LargeFontThemeOptions(
    options: List<ThemeOption>,
    selectedPreference: ThemePreference,
    onSelect: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().selectableGroup().testTag("settings_theme_segmented_row"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            LargeFontThemeOption(
                option = option,
                selected = selectedPreference == option.preference,
                onSelect = onSelect,
            )
        }
    }
}

@Composable
private fun LargeFontThemeOption(
    option: ThemeOption,
    selected: Boolean,
    onSelect: (ThemePreference) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) colorScheme.primaryContainer else colorScheme.surface,
        border = BorderStroke(1.dp, colorScheme.outline),
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .selectable(
                    selected = selected,
                    role = Role.RadioButton,
                    onClick = { onSelect(option.preference) },
                ).testTag(option.testTag),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(option.labelRes),
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SegmentedThemeOptions(
    options: List<ThemeOption>,
    selectedPreference: ThemePreference,
    onSelect: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    SingleChoiceSegmentedButtonRow(
        modifier = modifier.fillMaxWidth().testTag("settings_theme_segmented_row"),
    ) {
        options.forEachIndexed { index, option ->
            val selected = selectedPreference == option.preference
            SegmentedButton(
                selected = selected,
                onClick = { onSelect(option.preference) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                colors =
                    SegmentedButtonDefaults.colors(
                        activeContainerColor = colorScheme.primaryContainer,
                        activeContentColor = colorScheme.onPrimaryContainer,
                        activeBorderColor = colorScheme.outline,
                        inactiveContainerColor = colorScheme.surface,
                        inactiveContentColor = colorScheme.onSurfaceVariant,
                        inactiveBorderColor = colorScheme.outline,
                    ),
                modifier = Modifier.minimumInteractiveComponentSize().testTag(option.testTag),
            ) {
                Text(text = stringResource(option.labelRes), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun SettingsSectionHeading(
    title: String,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    Text(
        text = title.uppercase(locale),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            modifier
                .padding(horizontal = 2.dp)
                .semantics { heading() },
    )
}
