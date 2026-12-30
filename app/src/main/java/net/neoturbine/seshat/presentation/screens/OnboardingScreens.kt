package net.neoturbine.seshat.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.components.EditorialCard
import net.neoturbine.seshat.presentation.components.EditorialLinkButton
import net.neoturbine.seshat.presentation.components.EditorialSwitchRow
import net.neoturbine.seshat.presentation.components.SeshatBrandBadge
import net.neoturbine.seshat.presentation.components.openExternalUrl

/**
 * Shared archival stationery shell used across Seshat's pre-login onboarding and sign-in screens.
 */
@Composable
internal fun OnboardingEditorialScaffold(
    screenTestTag: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val ruleColor = colorScheme.outlineVariant.copy(alpha = 0.35f)

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(colorScheme.background)
                .drawBehind {
                    val stepPx = 36.dp.toPx()
                    var y = stepPx * 2f
                    while (y < size.height * 0.28f) {
                        drawLine(
                            color = ruleColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1.dp.toPx(),
                        )
                        y += stepPx
                    }
                }.windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag(screenTestTag),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            content = content,
        )
    }
}

/**
 * Step 1 of pre-login onboarding: a calm, guilt-free introduction to what Seshat is.
 */
@Composable
fun OnboardingWelcomeScreen(
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    OnboardingEditorialScaffold(
        screenTestTag = "onboarding_welcome_screen",
        modifier = modifier,
    ) {
        OnboardingBrandEyebrow(
            eyebrow = stringResource(R.string.auth_eyebrow),
            markTestTag = "onboarding_welcome_brand_mark",
        )
        OnboardingMasthead(
            title = stringResource(R.string.app_name),
            headline = stringResource(R.string.onboarding_welcome_headline),
            body = stringResource(R.string.onboarding_welcome_body),
            titleTestTag = "onboarding_welcome_title",
        )
        HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)
        OnboardingWelcomeHighlights()
        OnboardingPrimaryButton(
            testTag = "onboarding_welcome_continue_button",
            onClick = onContinue,
        ) {
            Text(text = stringResource(R.string.action_continue), style = MaterialTheme.typography.labelLarge)
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

/**
 * Step 2 of pre-login onboarding: explains optional error & crash diagnostics with an explicit
 * opt-in toggle that defaults to off.
 */
@Composable
fun OnboardingCrashDiagnosticsScreen(
    initialOptIn: Boolean,
    onContinue: (optIn: Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    isSaving: Boolean = false,
    onOpenExternalUrl: ((String) -> Unit)? = null,
) {
    var optInEnabled by rememberSaveable(initialOptIn) { mutableStateOf(initialOptIn) }
    val uriHandler = LocalUriHandler.current
    val privacyPolicyUrl = stringResource(R.string.privacy_policy_url)

    BackHandler(enabled = !isSaving, onBack = onBack)

    OnboardingEditorialScaffold(
        screenTestTag = "onboarding_diagnostics_screen",
        modifier = modifier,
    ) {
        OnboardingBrandEyebrow(
            eyebrow = stringResource(R.string.onboarding_diagnostics_eyebrow),
            markTestTag = "onboarding_diagnostics_brand_mark",
        )
        OnboardingMasthead(
            title = stringResource(R.string.onboarding_diagnostics_headline),
            body = stringResource(R.string.onboarding_diagnostics_body),
            titleTestTag = "onboarding_diagnostics_title",
        )
        OnboardingDiagnosticsDetailsCard()
        OnboardingDiagnosticsToggleCard(
            checked = optInEnabled,
            enabled = !isSaving,
            onCheckedChange = { optInEnabled = it },
        )
        EditorialLinkButton(
            label = stringResource(R.string.onboarding_diagnostics_privacy_link),
            onClick = { openExternalUrl(uriHandler, privacyPolicyUrl, onOpenExternalUrl) },
            testTag = "onboarding_diagnostics_privacy_button",
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OnboardingPrimaryButton(
                testTag = "onboarding_diagnostics_continue_button",
                enabled = !isSaving,
                onClick = { onContinue(optInEnabled) },
            ) {
                Text(text = stringResource(R.string.action_continue), style = MaterialTheme.typography.labelLarge)
            }
            OnboardingBackButton(
                enabled = !isSaving,
                testTag = "onboarding_diagnostics_back_button",
                onClick = onBack,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
internal fun OnboardingBrandEyebrow(
    eyebrow: String,
    markTestTag: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SeshatBrandBadge(markTestTag = markTestTag)
        Text(
            text = eyebrow,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun OnboardingBackButton(
    onClick: () -> Unit,
    testTag: String,
    enabled: Boolean = true,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier =
            Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag(testTag),
    ) {
        Text(
            text = stringResource(R.string.action_back),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun OnboardingMasthead(
    title: String,
    body: String,
    titleTestTag: String,
    modifier: Modifier = Modifier,
    headline: String? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style =
                if (headline != null) {
                    MaterialTheme.typography.displaySmall
                } else {
                    MaterialTheme.typography.headlineMedium
                },
            color = colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }.testTag(titleTestTag),
        )
        if (headline != null) {
            Text(
                text = headline,
                style = MaterialTheme.typography.headlineSmall,
                color = colorScheme.onSurface,
            )
        }
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun OnboardingPrimaryButton(
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors =
            ButtonDefaults.buttonColors(
                containerColor = colorScheme.primary,
                contentColor = colorScheme.onPrimary,
            ),
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .minimumInteractiveComponentSize()
                .testTag(testTag),
        content = content,
    )
}

@Composable
private fun OnboardingWelcomeHighlights() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        OnboardingHighlightRow(
            iconRes = R.drawable.ic_calendar_today,
            titleRes = R.string.onboarding_welcome_point_capture_title,
            bodyRes = R.string.onboarding_welcome_point_capture_body,
        )
        OnboardingHighlightRow(
            iconRes = R.drawable.ic_event_repeat,
            titleRes = R.string.onboarding_welcome_point_rollover_title,
            bodyRes = R.string.onboarding_welcome_point_rollover_body,
        )
        OnboardingHighlightRow(
            iconRes = R.drawable.ic_cloud_sync,
            titleRes = R.string.onboarding_welcome_point_sync_title,
            bodyRes = R.string.onboarding_welcome_point_sync_body,
        )
    }
}

@Composable
private fun OnboardingHighlightRow(
    @DrawableRes iconRes: Int,
    @StringRes titleRes: Int,
    @StringRes bodyRes: Int,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, colorScheme.outlineVariant),
        ) {
            Icon(
                imageVector = ImageVector.vectorResource(iconRes),
                contentDescription = null,
                tint = colorScheme.primary,
                modifier = Modifier.padding(8.dp).size(20.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleSmall,
                color = colorScheme.onSurface,
            )
            Text(
                text = stringResource(bodyRes),
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OnboardingDiagnosticsDetailsCard() {
    val colorScheme = MaterialTheme.colorScheme
    EditorialCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.onboarding_diagnostics_shared_heading),
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.onboarding_diagnostics_shared_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.onboarding_diagnostics_never_heading),
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.onboarding_diagnostics_never_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun OnboardingDiagnosticsToggleCard(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    EditorialCard {
        EditorialSwitchRow(
            title = stringResource(R.string.onboarding_diagnostics_toggle_title),
            subtitle = stringResource(R.string.onboarding_diagnostics_toggle_subtitle),
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            rowTestTag = "onboarding_diagnostics_toggle_row",
            switchTestTag = "onboarding_diagnostics_switch",
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        )
    }
}
