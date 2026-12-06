package net.neoturbine.seshat.presentation.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.BuildConfig
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.components.AccountSyncCard
import net.neoturbine.seshat.presentation.components.EditorialTopBar
import net.neoturbine.seshat.presentation.components.LiveInkPreviewCard
import net.neoturbine.seshat.presentation.components.SeshatTriadMark
import net.neoturbine.seshat.presentation.settings.SettingsIntent
import net.neoturbine.seshat.presentation.settings.SettingsUiState

private const val LARGE_FONT_SCALE_THRESHOLD = 1.5f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onIntent: (SettingsIntent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSignOut: () -> Unit = {},
    onOpenPrivacyPolicy: (() -> Unit)? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    val displayPrefs = uiState.displayPreferences
    val uriHandler = LocalUriHandler.current
    val privacyPolicyUrl = stringResource(R.string.privacy_policy_url)
    var showSignOutConfirm by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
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

        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .testTag("settings_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            // 1. Appearance Section (per-device local preferences)
            item(key = "section_appearance") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    SettingsSectionHeading(
                        title = stringResource(R.string.settings_section_appearance),
                    )

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_theme_label),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colorScheme.onSurface,
                                )

                                val isLargeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
                                ThemePreferenceSelector(
                                    selectedPreference = displayPrefs.themePreference,
                                    isLargeFont = isLargeFont,
                                    onSelect = { option ->
                                        onIntent(SettingsIntent.SelectThemePreference(option))
                                    },
                                )
                            }

                            HorizontalDivider(
                                color = colorScheme.outlineVariant,
                                thickness = 1.dp,
                            )

                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .toggleable(
                                            value = displayPrefs.dynamicColor,
                                            role = Role.Switch,
                                            onValueChange = { enabled ->
                                                onIntent(SettingsIntent.SetDynamicColor(enabled))
                                            },
                                        ).testTag("settings_dynamic_color_row"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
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

                                Switch(
                                    checked = displayPrefs.dynamicColor,
                                    onCheckedChange = null,
                                    modifier = Modifier.testTag("settings_dynamic_color_switch"),
                                )
                            }
                        }
                    }

                    LiveInkPreviewCard(dynamicColorEnabled = displayPrefs.dynamicColor)
                }
            }

            // 2. Google Account & Cloud Sync Section
            item(key = "section_durability") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsSectionHeading(
                        title = stringResource(R.string.settings_section_durability),
                    )
                    AccountSyncCard(
                        userAccount = uiState.userAccount,
                        isOffline = uiState.isOffline,
                        onSignOutClick = { showSignOutConfirm = true },
                    )
                }
            }

            // 3. Editorial About Colophon
            item(key = "section_about") {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, colorScheme.outlineVariant),
                        ) {
                            SeshatTriadMark(
                                modifier =
                                    Modifier
                                        .padding(7.dp)
                                        .size(22.dp)
                                        .testTag("settings_about_brand_mark"),
                                primaryMarkColor = colorScheme.onSurface,
                                accentMarkColor = colorScheme.tertiary,
                            )
                        }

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

                    TextButton(
                        onClick = {
                            if (onOpenPrivacyPolicy != null) {
                                onOpenPrivacyPolicy()
                            } else {
                                try {
                                    uriHandler.openUri(privacyPolicyUrl)
                                } catch (_: IllegalArgumentException) {
                                    // No browser available on device to handle the link.
                                }
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                        modifier =
                            Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_privacy_policy_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.privacy_policy_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = colorScheme.primary,
                        )
                    }
                }
            }
        }
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = {
                Text(
                    text = stringResource(R.string.settings_sign_out_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.settings_sign_out_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutConfirm = false
                        onSignOut()
                    },
                    modifier =
                        Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("settings_sign_out_confirm_button"),
                ) {
                    Text(
                        text = stringResource(R.string.settings_sign_out_confirm),
                        color = colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSignOutConfirm = false },
                    modifier =
                        Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("settings_sign_out_cancel_button"),
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
            modifier = Modifier.testTag("settings_sign_out_dialog"),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemePreferenceSelector(
    selectedPreference: ThemePreference,
    isLargeFont: Boolean,
    onSelect: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val themeOptions =
        listOf(
            Triple(ThemePreference.SYSTEM, R.string.settings_theme_system, "settings_theme_system"),
            Triple(ThemePreference.LIGHT, R.string.settings_theme_light, "settings_theme_light"),
            Triple(ThemePreference.DARK, R.string.settings_theme_dark, "settings_theme_dark"),
        )

    if (isLargeFont) {
        Column(
            modifier =
                modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .testTag("settings_theme_segmented_row"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            themeOptions.forEach { (option, labelRes, tag) ->
                val selected = selectedPreference == option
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
                                onClick = { onSelect(option) },
                            ).testTag(tag),
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            color =
                                if (selected) {
                                    colorScheme.onPrimaryContainer
                                } else {
                                    colorScheme.onSurfaceVariant
                                },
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
        }
    } else {
        SingleChoiceSegmentedButtonRow(
            modifier =
                modifier
                    .fillMaxWidth()
                    .testTag("settings_theme_segmented_row"),
        ) {
            themeOptions.forEachIndexed { index, (option, labelRes, tag) ->
                val selected = selectedPreference == option
                SegmentedButton(
                    selected = selected,
                    onClick = { onSelect(option) },
                    shape =
                        SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = themeOptions.size,
                        ),
                    colors =
                        SegmentedButtonDefaults.colors(
                            activeContainerColor = colorScheme.primaryContainer,
                            activeContentColor = colorScheme.onPrimaryContainer,
                            activeBorderColor = colorScheme.outline,
                            inactiveContainerColor = colorScheme.surface,
                            inactiveContentColor = colorScheme.onSurfaceVariant,
                            inactiveBorderColor = colorScheme.outline,
                        ),
                    modifier =
                        Modifier
                            .minimumInteractiveComponentSize()
                            .testTag(tag),
                ) {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeading(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            modifier
                .padding(horizontal = 2.dp)
                .semantics { heading() },
    )
}
