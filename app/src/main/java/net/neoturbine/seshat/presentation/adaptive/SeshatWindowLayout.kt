package net.neoturbine.seshat.presentation.adaptive

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.window.core.layout.WindowSizeClass

internal const val LARGE_FONT_SCALE_THRESHOLD = 1.5f

/**
 * Window-size layout flags derived once at the app shell from Material 3 adaptive window size classes
 * and passed down to screens so components stay previewable and decoupled from raw device dimensions.
 */
@Immutable
data class SeshatWindowLayout(
    val isWidthMediumOrWider: Boolean,
    val isWidthExpanded: Boolean,
    val isHeightCompact: Boolean,
) {
    companion object {
        val CompactPortrait =
            SeshatWindowLayout(
                isWidthMediumOrWider = false,
                isWidthExpanded = false,
                isHeightCompact = false,
            )
    }
}

@Composable
fun rememberSeshatWindowLayout(): SeshatWindowLayout {
    val sizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    return remember(sizeClass) {
        SeshatWindowLayout(
            isWidthMediumOrWider = sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND),
            isWidthExpanded = sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND),
            isHeightCompact = !sizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND),
        )
    }
}
