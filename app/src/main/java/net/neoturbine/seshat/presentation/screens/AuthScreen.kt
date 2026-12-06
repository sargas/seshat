package net.neoturbine.seshat.presentation.screens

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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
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
import net.neoturbine.seshat.presentation.components.SeshatTriadMark

private const val LARGE_FONT_SCALE_THRESHOLD = 1.5f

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
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, colorScheme.outlineVariant),
            ) {
                SeshatTriadMark(
                    modifier =
                        Modifier
                            .padding(12.dp)
                            .size(36.dp)
                            .testTag("auth_checking_brand_mark"),
                    primaryMarkColor = colorScheme.onSurface,
                    accentMarkColor = colorScheme.tertiary,
                )
            }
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
    onOpenPrivacyPolicy: (() -> Unit)? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    val ruleColor = colorScheme.outlineVariant.copy(alpha = 0.35f)
    val privacyPolicyUrl = stringResource(R.string.privacy_policy_url)
    val isLargeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD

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
            AuthStatusBanner(statusMessage = statusMessage, isLargeFont = isLargeFont, onDismiss = onDismissStatus)
            AuthErrorBanner(errorMessage = errorMessage, isLargeFont = isLargeFont, onDismiss = onDismissError)
            GoogleSignInButton(isLoading = isLoading, onClick = onContinueWithGoogle)
            AuthPrivacyActions(privacyPolicyUrl = privacyPolicyUrl, onOpenPrivacyPolicy = onOpenPrivacyPolicy)

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun AuthBranding() {
    val colorScheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, colorScheme.outlineVariant),
        ) {
            SeshatTriadMark(
                modifier = Modifier.padding(7.dp).size(22.dp).testTag("auth_brand_mark"),
                primaryMarkColor = colorScheme.onSurface,
                accentMarkColor = colorScheme.tertiary,
            )
        }
        Text(
            text = stringResource(R.string.auth_eyebrow),
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant,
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

@Composable
private fun AuthStatusBanner(
    statusMessage: String?,
    isLargeFont: Boolean,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = statusMessage != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        val colorScheme = MaterialTheme.colorScheme
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, colorScheme.outlineVariant),
            modifier =
                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag(
                    "auth_status_banner",
                ),
        ) {
            if (isLargeFont) {
                LargeFontAuthStatus(statusMessage.orEmpty(), onDismiss)
            } else {
                CompactAuthStatus(statusMessage.orEmpty(), onDismiss)
            }
        }
    }
}

@Composable
private fun LargeFontAuthStatus(
    statusMessage: String,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AuthErrorText(statusMessage, colorScheme.onSurface)
        AuthDismissButton(
            onDismiss = onDismiss,
            contentColor = colorScheme.onSurface,
            modifier = Modifier.align(Alignment.End).testTag("auth_status_dismiss_button"),
        )
    }
}

@Composable
private fun CompactAuthStatus(
    statusMessage: String,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AuthErrorText(statusMessage, colorScheme.onSurface, Modifier.weight(1f))
        AuthDismissButton(
            onDismiss = onDismiss,
            contentColor = colorScheme.onSurface,
            modifier = Modifier.testTag("auth_status_dismiss_button"),
        )
    }
}

@Composable
private fun AuthErrorBanner(
    errorMessage: String?,
    isLargeFont: Boolean,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = errorMessage != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        val colorScheme = MaterialTheme.colorScheme
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = colorScheme.errorContainer,
            modifier =
                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive }.testTag(
                    "auth_error_banner",
                ),
        ) {
            if (isLargeFont) {
                LargeFontAuthError(errorMessage.orEmpty(), onDismiss)
            } else {
                CompactAuthError(errorMessage.orEmpty(), onDismiss)
            }
        }
    }
}

@Composable
private fun LargeFontAuthError(
    errorMessage: String,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AuthErrorIcon(colorScheme.onErrorContainer)
            AuthErrorText(errorMessage, colorScheme.onErrorContainer, Modifier.weight(1f))
        }
        AuthDismissButton(onDismiss, colorScheme.onErrorContainer, Modifier.align(Alignment.End))
    }
}

@Composable
private fun CompactAuthError(
    errorMessage: String,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AuthErrorIcon(colorScheme.onErrorContainer)
        AuthErrorText(errorMessage, colorScheme.onErrorContainer, Modifier.weight(1f))
        AuthDismissButton(onDismiss, colorScheme.onErrorContainer)
    }
}

@Composable
private fun AuthErrorIcon(contentColor: androidx.compose.ui.graphics.Color) {
    Icon(
        imageVector = ImageVector.vectorResource(R.drawable.ic_error_outline),
        contentDescription = null,
        tint = contentColor,
        modifier = Modifier.size(18.dp),
    )
}

@Composable
private fun AuthErrorText(
    message: String,
    contentColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = contentColor,
        modifier = modifier,
    )
}

@Composable
private fun AuthDismissButton(
    onDismiss: () -> Unit,
    contentColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    TextButton(onClick = onDismiss, modifier = modifier.minimumInteractiveComponentSize()) {
        Text(text = stringResource(R.string.action_dismiss), color = contentColor)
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

@Composable
private fun AuthPrivacyActions(
    privacyPolicyUrl: String,
    onOpenPrivacyPolicy: (() -> Unit)?,
) {
    val colorScheme = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(R.string.auth_privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
        )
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
            modifier = Modifier.minimumInteractiveComponentSize().testTag("auth_privacy_policy_button"),
        ) {
            Text(
                text = stringResource(R.string.privacy_policy_label),
                style = MaterialTheme.typography.labelLarge,
                color = colorScheme.primary,
            )
        }
    }
}
