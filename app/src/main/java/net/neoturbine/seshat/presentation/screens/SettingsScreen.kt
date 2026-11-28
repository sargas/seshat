package net.neoturbine.seshat.presentation.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.neoturbine.seshat.BuildConfig
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.JournalStats
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.settings.SettingsIntent
import net.neoturbine.seshat.presentation.settings.SettingsUiState
import net.neoturbine.seshat.ui.theme.JetBrainsMonoFontFamily
import net.neoturbine.seshat.ui.theme.SeshatThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onIntent: (SettingsIntent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val displayPrefs = uiState.displayPreferences

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .testTag("settings_screen")
    ) {
        // Editorial top bar matching Archive and Monthly Reflection
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.settings_back_cd),
                    tint = colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = colorScheme.onSurface,
                    modifier = Modifier.testTag("settings_title")
                )
                Text(
                    text = stringResource(R.string.settings_subtitle),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("settings_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // 1. Appearance Section
            item(key = "section_appearance") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    SettingsSectionHeading(
                        title = stringResource(R.string.settings_section_appearance)
                    )

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_theme_label),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colorScheme.onSurface
                                )

                                val themeOptions = listOf(
                                    ThemePreference.SYSTEM to R.string.settings_theme_system,
                                    ThemePreference.LIGHT to R.string.settings_theme_light,
                                    ThemePreference.DARK to R.string.settings_theme_dark
                                )

                                SingleChoiceSegmentedButtonRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_theme_segmented_row")
                                ) {
                                    themeOptions.forEachIndexed { index, (option, labelRes) ->
                                        val selected = displayPrefs.themePreference == option
                                        val tag = when (option) {
                                            ThemePreference.SYSTEM -> "settings_theme_system"
                                            ThemePreference.LIGHT -> "settings_theme_light"
                                            ThemePreference.DARK -> "settings_theme_dark"
                                        }
                                        SegmentedButton(
                                            selected = selected,
                                            onClick = {
                                                onIntent(SettingsIntent.SelectThemePreference(option))
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = themeOptions.size
                                            ),
                                            colors = SegmentedButtonDefaults.colors(
                                                activeContainerColor = colorScheme.primaryContainer,
                                                activeContentColor = colorScheme.onPrimaryContainer,
                                                activeBorderColor = colorScheme.outline,
                                                inactiveContainerColor = colorScheme.surface,
                                                inactiveContentColor = colorScheme.onSurfaceVariant,
                                                inactiveBorderColor = colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag(tag)
                                        ) {
                                            Text(
                                                text = stringResource(labelRes),
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(
                                color = colorScheme.outlineVariant,
                                thickness = 1.dp
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clickable(
                                        role = Role.Switch,
                                        onClick = {
                                            onIntent(
                                                SettingsIntent.SetDynamicColor(
                                                    !displayPrefs.dynamicColor
                                                )
                                            )
                                        }
                                    )
                                    .testTag("settings_dynamic_color_row"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_dynamic_color_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_dynamic_color_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                }

                                Switch(
                                    checked = displayPrefs.dynamicColor,
                                    onCheckedChange = { enabled ->
                                        onIntent(SettingsIntent.SetDynamicColor(enabled))
                                    },
                                    modifier = Modifier.testTag("settings_dynamic_color_switch")
                                )
                            }
                        }
                    }

                    LiveInkPreviewCard(dynamicColorEnabled = displayPrefs.dynamicColor)
                }
            }

            // 2. Data & Backup Section
            item(key = "section_durability") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsSectionHeading(
                        title = stringResource(R.string.settings_section_durability)
                    )
                    AutoBackupStatusCard(stats = uiState.stats)
                }
            }

            // 3. Editorial About Colophon
            item(key = "section_about") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("settings_about_version")
                    )
                    Text(
                        text = stringResource(R.string.settings_about_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeading(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 2.dp)
    )
}

@Composable
private fun LiveInkPreviewCard(
    dynamicColorEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = SeshatThemeTokens.extendedColors

    val surfaceColor by animateColorAsState(
        targetValue = colorScheme.surface,
        animationSpec = spring(stiffness = 450f),
        label = "preview_surface"
    )
    val openInk by animateColorAsState(
        targetValue = colorScheme.onSurface,
        animationSpec = spring(stiffness = 450f),
        label = "preview_open_ink"
    )
    val resolvedInk by animateColorAsState(
        targetValue = extendedColors.resolvedInk,
        animationSpec = spring(stiffness = 450f),
        label = "preview_resolved_ink"
    )

    val paletteLabel = if (dynamicColorEnabled) {
        stringResource(R.string.settings_preview_palette_dynamic)
    } else {
        stringResource(R.string.settings_preview_palette_editorial)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_live_preview_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_preview_header),
                    style = MaterialTheme.typography.titleMedium,
                    color = openInk
                )
                Text(
                    text = paletteLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("settings_preview_palette_label")
                )
            }

            HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)

            // Open task with approaching target-date pill
            PreviewTaskLine(
                glyph = "•",
                useMonoGlyph = false,
                title = stringResource(R.string.settings_preview_open_with_date),
                inkColor = openInk,
                isOpen = true,
                targetDateLabel = stringResource(R.string.settings_preview_target_date)
            )

            // Open plain task
            PreviewTaskLine(
                glyph = "•",
                useMonoGlyph = false,
                title = stringResource(R.string.settings_preview_open_plain),
                inkColor = openInk,
                isOpen = true
            )

            // Completed (DONE) task — lowercase x + calibrated resolved ink + strikethrough
            PreviewTaskLine(
                glyph = "x",
                useMonoGlyph = true,
                title = stringResource(R.string.settings_preview_done),
                inkColor = resolvedInk,
                isOpen = false
            )

            // Crossed-out task — solid • + identical calibrated resolved ink + strikethrough
            PreviewTaskLine(
                glyph = "•",
                useMonoGlyph = false,
                title = stringResource(R.string.settings_preview_crossed_out),
                inkColor = resolvedInk,
                isOpen = false
            )
        }
    }
}

@Composable
private fun PreviewTaskLine(
    glyph: String,
    useMonoGlyph: Boolean,
    title: String,
    inkColor: androidx.compose.ui.graphics.Color,
    isOpen: Boolean,
    targetDateLabel: String? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier.size(width = 20.dp, height = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = glyph,
                color = inkColor,
                fontFamily = if (useMonoGlyph) {
                    JetBrainsMonoFontFamily
                } else {
                    MaterialTheme.typography.bodyLarge.fontFamily
                },
                fontSize = if (useMonoGlyph) 15.sp else 19.sp,
                fontWeight = if (useMonoGlyph) FontWeight.Medium else FontWeight.SemiBold
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (isOpen) FontWeight.Medium else FontWeight.Normal,
                    textDecoration = if (isOpen) TextDecoration.None else TextDecoration.LineThrough
                ),
                color = inkColor
            )
            if (targetDateLabel != null) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = targetDateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoBackupStatusCard(
    stats: JournalStats,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val entriesText = if (stats.totalEntries == 1) {
        stringResource(R.string.settings_journal_stats_entry_singular)
    } else {
        stringResource(R.string.settings_journal_stats_entry_plural, stats.totalEntries)
    }
    val archivedText = when (stats.archivedMonthsCount) {
        0 -> stringResource(R.string.settings_journal_stats_archive_zero)
        1 -> stringResource(R.string.settings_journal_stats_archive_singular)
        else -> stringResource(
            R.string.settings_journal_stats_archive_plural,
            stats.archivedMonthsCount
        )
    }
    val statsSummary = stringResource(
        R.string.settings_journal_stats_combined,
        entriesText,
        archivedText
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_auto_backup_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudDone,
                    contentDescription = null,
                    tint = colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.settings_auto_backup_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurface
                )
            }

            Text(
                text = stringResource(R.string.settings_auto_backup_body),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant
            )

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colorScheme.surface
            ) {
                Text(
                    text = statsSummary,
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("settings_journal_stats")
                )
            }
        }
    }
}
