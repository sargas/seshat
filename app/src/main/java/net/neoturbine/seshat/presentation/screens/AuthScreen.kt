package net.neoturbine.seshat.presentation.screens

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.components.SeshatBrandBadge

/**
 * Calm editorial loading screen shown briefly while silent Google auto sign-in restores
 * a returning user's session.
 */
@Composable
fun AuthCheckingScreen(modifier: Modifier = Modifier) {
    val colorScheme = MaterialTheme.colorScheme
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("auth_checking_screen"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SeshatBrandBadge(
                cornerRadius = 16.dp,
                innerPadding = 12.dp,
                markSize = 36.dp,
                markTestTag = "auth_checking_brand_mark",
            )
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                color = colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            val checkingLabel = stringResource(R.string.auth_checking_session)
            CircularProgressIndicator(
                modifier =
                    Modifier
                        .size(22.dp)
                        .semantics { contentDescription = checkingLabel },
                strokeWidth = 2.dp,
                color = colorScheme.primary,
            )
            Text(
                text = checkingLabel,
                style = MaterialTheme.typography.labelMedium,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Tactile stationery Welcome screen gating cloud sync behind one-tap Google Sign-In.
 * Honors Seshat's Archival Parchment / Evening Desk / Material You theme tokens.
 */
@Composable
fun AuthScreen(
    isLoading: Boolean,
    errorMessage: String?,
    onContinueWithGoogle: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    statusMessage: String? = null,
    onDismissStatus: () -> Unit = {},
    onOpenExternalUrl: ((String) -> Unit)? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    val ruleColor = colorScheme.outlineVariant.copy(alpha = 0.35f)
    val privacyPolicyUrl = stringResource(R.string.privacy_policy_url)
    val termsOfUseUrl = stringResource(R.string.terms_of_use_url)

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(colorScheme.background)
                .drawBehind {
                    // Subtle archival stationery margin line along the top edge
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
                .testTag("auth_screen"),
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
        ) {
            AuthBranding()
            AuthMasthead()

            HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)
            AuthBanner(
                message = statusMessage,
                containerColor = colorScheme.surfaceContainerLow,
                contentColor = colorScheme.onSurface,
                liveRegion = LiveRegionMode.Polite,
                bannerTestTag = "auth_status_banner",
                onDismiss = onDismissStatus,
                border = BorderStroke(1.dp, colorScheme.outlineVariant),
                dismissButtonTestTag = "auth_status_dismiss_button",
            )
            AuthBanner(
                message = errorMessage,
                containerColor = colorScheme.errorContainer,
                contentColor = colorScheme.onErrorContainer,
                liveRegion = LiveRegionMode.Assertive,
                bannerTestTag = "auth_error_banner",
                onDismiss = onDismissError,
                leadingIconRes = R.drawable.ic_error_outline,
            )
            GoogleSignInButton(isLoading = isLoading, onClick = onContinueWithGoogle)
            AuthLegalActions(
                privacyPolicyUrl = privacyPolicyUrl,
                termsOfUseUrl = termsOfUseUrl,
                onOpenExternalUrl = onOpenExternalUrl,
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun AuthBranding() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SeshatBrandBadge(markTestTag = "auth_brand_mark")
        Text(
            text = stringResource(R.string.auth_eyebrow),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AuthMasthead() {
    val colorScheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.displaySmall,
            color = colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }.testTag("auth_app_title"),
        )
        Text(
            text = stringResource(R.string.auth_headline),
            style = MaterialTheme.typography.headlineSmall,
            color = colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.auth_body),
            style = MaterialTheme.typography.bodyLarge,
            color = colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthBanner(
    message: String?,
    containerColor: Color,
    contentColor: Color,
    liveRegion: LiveRegionMode,
    bannerTestTag: String,
    onDismiss: () -> Unit,
    border: BorderStroke? = null,
    @DrawableRes leadingIconRes: Int? = null,
    dismissButtonTestTag: String? = null,
) {
    AnimatedVisibility(
        visible = message != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = containerColor,
            border = border,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .semantics { this.liveRegion = liveRegion }
                    .testTag(bannerTestTag),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(end = 10.dp),
                ) {
                    if (leadingIconRes != null) {
                        Icon(
                            imageVector = ImageVector.vectorResource(leadingIconRes),
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = message.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    modifier =
                        Modifier
                            .minimumInteractiveComponentSize()
                            .then(dismissButtonTestTag?.let(Modifier::testTag) ?: Modifier),
                ) {
                    Text(text = stringResource(R.string.action_dismiss), color = contentColor)
                }
            }
        }
    }
}

@Composable
private fun GoogleSignInButton(
    isLoading: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = !isLoading,
        shape = RoundedCornerShape(12.dp),
        colors =
            ButtonDefaults.buttonColors(
                containerColor = colorScheme.primary,
                contentColor = colorScheme.onPrimary,
            ),
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(
                    min = 52.dp,
                ).minimumInteractiveComponentSize()
                .testTag("auth_google_sign_in_button"),
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = colorScheme.onPrimary,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(text = stringResource(R.string.auth_signing_in), style = MaterialTheme.typography.labelLarge)
        } else {
            Icon(
                imageVector = ImageVector.vectorResource(R.drawable.ic_cloud_sync),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(text = stringResource(R.string.auth_continue_with_google), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthLegalActions(
    privacyPolicyUrl: String,
    termsOfUseUrl: String,
    onOpenExternalUrl: ((String) -> Unit)?,
) {
    val colorScheme = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(R.string.auth_privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AuthLegalLinkButton(
                label = stringResource(R.string.privacy_policy_label),
                testTag = "auth_privacy_policy_button",
                onClick = { openExternalUrl(uriHandler, privacyPolicyUrl, onOpenExternalUrl) },
            )
            AuthLegalLinkButton(
                label = stringResource(R.string.terms_of_use_label),
                testTag = "auth_terms_of_use_button",
                onClick = { openExternalUrl(uriHandler, termsOfUseUrl, onOpenExternalUrl) },
            )
        }
    }
}

@Composable
private fun AuthLegalLinkButton(
    label: String,
    testTag: String,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
        modifier = Modifier.minimumInteractiveComponentSize().testTag(testTag),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
