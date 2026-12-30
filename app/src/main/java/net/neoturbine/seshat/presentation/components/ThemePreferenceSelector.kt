package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.ThemePreference

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThemePreferenceSelector(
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
