package net.neoturbine.seshat.presentation.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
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
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.adaptive.LARGE_FONT_SCALE_THRESHOLD
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout
import net.neoturbine.seshat.presentation.components.AccountSyncCard
import net.neoturbine.seshat.presentation.components.EditorialCard
import net.neoturbine.seshat.presentation.components.EditorialLinkButton
import net.neoturbine.seshat.presentation.components.EditorialScreenScaffold
import net.neoturbine.seshat.presentation.components.EditorialSwitchRow
import net.neoturbine.seshat.presentation.components.LiveInkPreviewCard
import net.neoturbine.seshat.presentation.components.SeshatBrandBadge
import net.neoturbine.seshat.presentation.components.ThemePreferenceSelector
import net.neoturbine.seshat.presentation.components.openExternalUrl
import net.neoturbine.seshat.presentation.settings.AccountDeletionError
import net.neoturbine.seshat.presentation.settings.AccountManagementActions
import net.neoturbine.seshat.presentation.settings.JournalExportError
import net.neoturbine.seshat.presentation.settings.SettingsIntent
import net.neoturbine.seshat.presentation.settings.SettingsUiState

private data class AboutRowSpec(
    @StringRes val labelRes: Int,
    val testTag: String,
    @StringRes val urlRes: Int? = null,
)

private val ABOUT_ROWS =
    listOf(
        AboutRowSpec(R.string.settings_about_source_code, "settings_source_code_button", R.string.source_code_url),
        AboutRowSpec(R.string.settings_about_feedback, "settings_feedback_button", R.string.feedback_issues_url),
        AboutRowSpec(R.string.privacy_policy_label, "settings_privacy_policy_button", R.string.privacy_policy_url),
        AboutRowSpec(R.string.terms_of_use_label, "settings_terms_of_use_button", R.string.terms_of_use_url),
        AboutRowSpec(R.string.settings_about_open_source_licenses, "settings_open_source_licenses_button"),
    )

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
    windowLayout: SeshatWindowLayout = SeshatWindowLayout.CompactPortrait,
) {
    val isLargeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    var showSignOutConfirm by rememberSaveable { mutableStateOf(false) }
    var showDeleteAccountConfirm by rememberSaveable { mutableStateOf(false) }

    EditorialScreenScaffold(
        title = stringResource(R.string.settings_title),
        subtitle = stringResource(R.string.settings_subtitle),
        onNavigateBack = onNavigateBack,
        backButtonTestTag = "settings_back_button",
        titleTestTag = "settings_title",
        screenTestTag = "settings_screen",
        windowLayout = windowLayout,
        modifier = modifier,
    ) {
        SettingsContentList(
            uiState = uiState,
            accountManagement = accountManagement,
            isLargeFont = isLargeFont,
            onIntent = onIntent,
            onSignOutRequest = { showSignOutConfirm = true },
            onDeleteAccountRequest = { showDeleteAccountConfirm = true },
            onOpenExternalUrl = onOpenExternalUrl,
            onOpenLicenses = onOpenLicenses,
        )
    }

    SettingsDialogs(
        uiState = uiState,
        accountManagement = accountManagement,
        showSignOutConfirm = showSignOutConfirm,
        showDeleteAccountConfirm = showDeleteAccountConfirm,
        onDismissSignOut = { showSignOutConfirm = false },
        onDismissDeleteAccount = { showDeleteAccountConfirm = false },
        onExportBeforeDelete = {
            showDeleteAccountConfirm = false
            onIntent(SettingsIntent.RequestExportJournal)
        },
        onDismissExportError = { onIntent(SettingsIntent.DismissExportError) },
    )
}

@Composable
private fun SettingsContentList(
    uiState: SettingsUiState,
    accountManagement: AccountManagementActions,
    isLargeFont: Boolean,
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
                isDeletingAccount = accountManagement.deletionState.isDeleting,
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
    accountManagement: AccountManagementActions,
    showSignOutConfirm: Boolean,
    showDeleteAccountConfirm: Boolean,
    onDismissSignOut: () -> Unit,
    onDismissDeleteAccount: () -> Unit,
    onExportBeforeDelete: () -> Unit = {},
    onDismissExportError: () -> Unit = {},
) {
    if (showSignOutConfirm) {
        SettingsAlertDialog(
            titleRes = R.string.settings_sign_out_dialog_title,
            bodyRes = R.string.settings_sign_out_dialog_body,
            confirmLabelRes = R.string.settings_sign_out_action,
            dialogTestTag = "settings_sign_out_dialog",
            confirmButtonTestTag = "settings_sign_out_confirm_button",
            onConfirm = {
                onDismissSignOut()
                accountManagement.onSignOut()
            },
            onDismiss = onDismissSignOut,
            isDestructive = true,
            dismissLabelRes = R.string.action_cancel,
            dismissButtonTestTag = "settings_sign_out_cancel_button",
        )
    }
    if (showDeleteAccountConfirm) {
        SettingsAlertDialog(
            titleRes = R.string.settings_delete_account_dialog_title,
            bodyRes = R.string.settings_delete_account_dialog_body,
            confirmLabelRes = R.string.settings_delete_account_confirm,
            dialogTestTag = "settings_delete_account_dialog",
            confirmButtonTestTag = "settings_delete_account_confirm_button",
            onConfirm = {
                onDismissDeleteAccount()
                accountManagement.onDeleteAccount()
            },
            onDismiss = onDismissDeleteAccount,
            isDestructive = true,
            dismissLabelRes = R.string.action_cancel,
            dismissButtonTestTag = "settings_delete_account_cancel_button",
            extraContent = {
                ExportBeforeDeleteButton(
                    canExport = !uiState.isOffline && !uiState.isExporting,
                    onClick = onExportBeforeDelete,
                )
            },
        )
    }
    accountManagement.deletionState.error?.let { error ->
        val messageRes =
            when (error) {
                AccountDeletionError.OFFLINE -> R.string.settings_account_error_offline
                AccountDeletionError.WRONG_ACCOUNT -> R.string.settings_delete_account_error_wrong_account
                AccountDeletionError.GENERIC -> R.string.settings_delete_account_error_generic
            }
        SettingsAlertDialog(
            titleRes = R.string.settings_delete_account_error_title,
            bodyRes = messageRes,
            confirmLabelRes = R.string.action_dismiss,
            dialogTestTag = "settings_delete_account_error_dialog",
            confirmButtonTestTag = "settings_delete_account_error_dismiss_button",
            onConfirm = accountManagement.onDismissDeleteAccountError,
            onDismiss = accountManagement.onDismissDeleteAccountError,
        )
    }
    uiState.exportError?.let { error ->
        val messageRes =
            when (error) {
                JournalExportError.OFFLINE -> R.string.settings_account_error_offline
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
private fun ExportBeforeDeleteButton(
    canExport: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val contentColor = if (canExport) colorScheme.onSurface else colorScheme.onSurfaceVariant
    OutlinedButton(
        onClick = onClick,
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
            tint = contentColor,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.settings_delete_account_export_first),
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
        )
    }
}

@Composable
private fun AppearanceSettingsSection(
    displayPreferences: DisplayPreferences,
    isLargeFont: Boolean,
    onIntent: (SettingsIntent) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsSectionHeading(title = stringResource(R.string.settings_section_appearance))
        EditorialCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ThemePreferenceSetting(displayPreferences.themePreference, isLargeFont) { preference ->
                    onIntent(SettingsIntent.SelectThemePreference(preference))
                }
                HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)
                EditorialSwitchRow(
                    title = stringResource(R.string.settings_dynamic_color_title),
                    subtitle = stringResource(R.string.settings_dynamic_color_subtitle),
                    checked = displayPreferences.dynamicColor,
                    onCheckedChange = { enabled -> onIntent(SettingsIntent.SetDynamicColor(enabled)) },
                    rowTestTag = "settings_dynamic_color_row",
                    switchTestTag = "settings_dynamic_color_switch",
                )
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
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsSectionHeading(title = stringResource(R.string.settings_section_privacy))
        EditorialCard(modifier = Modifier.testTag("settings_privacy_card")) {
            EditorialSwitchRow(
                title = stringResource(R.string.settings_crash_diagnostics_title),
                subtitle = stringResource(R.string.settings_crash_diagnostics_subtitle),
                checked = crashDiagnosticsEnabled,
                onCheckedChange = onToggleCrashDiagnostics,
                rowTestTag = "settings_crash_diagnostics_row",
                switchTestTag = "settings_crash_diagnostics_switch",
                contentPadding = PaddingValues(16.dp),
            )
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

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsSectionHeading(title = stringResource(R.string.settings_section_about))
        EditorialCard(modifier = Modifier.testTag("settings_about_card")) {
            Column(modifier = Modifier.fillMaxWidth()) {
                AboutCardHeader()
                HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)
                ABOUT_ROWS.forEachIndexed { index, row ->
                    if (index > 0) {
                        AboutCardRowDivider()
                    }
                    val url = row.urlRes?.let { stringResource(it) }
                    AboutActionRow(
                        label = stringResource(row.labelRes),
                        trailingIcon =
                            if (url != null) openInNewIcon else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        testTag = row.testTag,
                        trailingIconSize = if (url != null) 18.dp else 20.dp,
                        onClick =
                            if (url != null) {
                                { openExternalUrl(uriHandler, url, onOpenExternalUrl) }
                            } else {
                                onOpenLicenses
                            },
                    )
                }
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
        EditorialLinkButton(
            label = stringResource(R.string.settings_about_bullet_journal_link),
            onClick = { openExternalUrl(uriHandler, bulletJournalUrl, onOpenExternalUrl) },
            testTag = "settings_bullet_journal_link_button",
            showExternalIcon = true,
        )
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
    extraContent: (@Composable ColumnScope.() -> Unit)? = null,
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
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(bodyRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
                extraContent?.invoke(this)
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.minimumInteractiveComponentSize().testTag(confirmButtonTestTag),
            ) {
                Text(
                    text = stringResource(confirmLabelRes),
                    color = if (isDestructive) colorScheme.error else Color.Unspecified,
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
