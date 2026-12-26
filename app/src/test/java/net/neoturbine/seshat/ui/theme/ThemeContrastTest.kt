package net.neoturbine.seshat.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/**
 * Verifies WCAG 2.1 AA contrast compliance across Seshat's Archival Parchment (Light),
 * Evening Desk (Dark), and Dynamic Color extended palettes:
 * - Normal text pairs: >= 4.5:1
 * - Non-text interactive borders & action icons (WCAG 1.4.11): >= 3.0:1
 * - Visual hierarchy invariants: mutedActionIcon >= resolvedInk < onSurfaceVariant
 */
class ThemeContrastTest {
    @Test
    fun `light theme text pairs meet WCAG AA 4_5 contrast`() {
        assertTextSchemeCompliance(
            schemeName = "Light",
            colorScheme = SeshatLightColorScheme,
            extendedColors = LightSeshatExtendedColors,
        )
    }

    @Test
    fun `dark theme text pairs meet WCAG AA 4_5 contrast`() {
        assertTextSchemeCompliance(
            schemeName = "Dark",
            colorScheme = SeshatDarkColorScheme,
            extendedColors = DarkSeshatExtendedColors,
        )
    }

    @Test
    fun `light and dark interactive borders and action icons meet WCAG AA 3_0 contrast`() {
        assertNonTextCompliance(
            schemeName = "Light",
            colorScheme = SeshatLightColorScheme,
            extendedColors = LightSeshatExtendedColors,
        )
        assertNonTextCompliance(
            schemeName = "Dark",
            colorScheme = SeshatDarkColorScheme,
            extendedColors = DarkSeshatExtendedColors,
        )
    }

    @Test
    fun `dynamic color extended tokens preserve WCAG AA contrast when alpha composited`() {
        val dynamicPalettes =
            listOf(
                Triple("Dynamic Light (M3 baseline)", lightColorScheme(), false),
                Triple("Dynamic Dark (M3 baseline)", darkColorScheme(), true),
                Triple("Dynamic Light (Editorial baseline)", SeshatLightColorScheme, false),
                Triple("Dynamic Dark (Editorial baseline)", SeshatDarkColorScheme, true),
            )

        dynamicPalettes.forEach { (label, scheme, isDark) ->
            val extended = dynamicExtendedColors(colorScheme = scheme, darkTheme = isDark)
            val resolvedRatio = contrastRatio(extended.resolvedInk, scheme.surface)
            val actionIconRatio = contrastRatio(extended.mutedActionIcon, scheme.surface)

            assertContrastAtLeast(
                pairLabel = "$label: dynamic resolvedInk on surface",
                foreground = extended.resolvedInk,
                background = scheme.surface,
                minimum = WCAG_AA_NORMAL_TEXT,
            )
            assertContrastAtLeast(
                pairLabel = "$label: dynamic mutedActionIcon on surface",
                foreground = extended.mutedActionIcon,
                background = scheme.surface,
                minimum = WCAG_AA_NON_TEXT,
            )
            assertTrue(
                "$label: mutedActionIcon (${formatRatio(actionIconRatio)}) must be at least as " +
                    "contrasting as resolvedInk (${formatRatio(resolvedRatio)})",
                actionIconRatio >= resolvedRatio,
            )
        }
    }

    private fun assertTextSchemeCompliance(
        schemeName: String,
        colorScheme: ColorScheme,
        extendedColors: SeshatExtendedColors,
    ) {
        val textPairs =
            listOf(
                "onBackground on background" to (colorScheme.onBackground to colorScheme.background),
                "onSurface on surface" to (colorScheme.onSurface to colorScheme.surface),
                "onSurface on surfaceContainerLow" to (colorScheme.onSurface to colorScheme.surfaceContainerLow),
                "onSurface on surfaceContainer" to (colorScheme.onSurface to colorScheme.surfaceContainer),
                "onSurface on surfaceContainerHigh" to (colorScheme.onSurface to colorScheme.surfaceContainerHigh),
                "onSurfaceVariant on surface" to (colorScheme.onSurfaceVariant to colorScheme.surface),
                "onSurfaceVariant on surfaceContainerLow (QuickCapture placeholder)" to
                    (colorScheme.onSurfaceVariant to colorScheme.surfaceContainerLow),
                "onSurfaceVariant on surfaceContainer" to
                    (colorScheme.onSurfaceVariant to colorScheme.surfaceContainer),
                "onSurfaceVariant on surfaceContainerHigh" to
                    (colorScheme.onSurfaceVariant to colorScheme.surfaceContainerHigh),
                "onPrimary on primary" to (colorScheme.onPrimary to colorScheme.primary),
                "primary on surface" to (colorScheme.primary to colorScheme.surface),
                "primary on surfaceContainerLow" to (colorScheme.primary to colorScheme.surfaceContainerLow),
                "onPrimaryContainer on primaryContainer" to
                    (colorScheme.onPrimaryContainer to colorScheme.primaryContainer),
                "onSecondary on secondary" to (colorScheme.onSecondary to colorScheme.secondary),
                "onSecondaryContainer on secondaryContainer" to
                    (colorScheme.onSecondaryContainer to colorScheme.secondaryContainer),
                "onTertiary on tertiary" to (colorScheme.onTertiary to colorScheme.tertiary),
                "tertiary on surface" to (colorScheme.tertiary to colorScheme.surface),
                "tertiary on surfaceContainerLow" to (colorScheme.tertiary to colorScheme.surfaceContainerLow),
                "onTertiaryContainer on tertiaryContainer" to
                    (colorScheme.onTertiaryContainer to colorScheme.tertiaryContainer),
                "onError on error" to (colorScheme.onError to colorScheme.error),
                "error on surface" to (colorScheme.error to colorScheme.surface),
                "error on surfaceContainerLow" to (colorScheme.error to colorScheme.surfaceContainerLow),
                "onErrorContainer on errorContainer" to (colorScheme.onErrorContainer to colorScheme.errorContainer),
                "resolvedInk on surface" to (extendedColors.resolvedInk to colorScheme.surface),
                "resolvedInk on resolvedContainer" to (extendedColors.resolvedInk to extendedColors.resolvedContainer),
            )

        textPairs.forEach { (label, pair) ->
            assertContrastAtLeast(
                pairLabel = "$schemeName: $label",
                foreground = pair.first,
                background = pair.second,
                minimum = WCAG_AA_NORMAL_TEXT,
            )
        }
    }

    private fun assertNonTextCompliance(
        schemeName: String,
        colorScheme: ColorScheme,
        extendedColors: SeshatExtendedColors,
    ) {
        val nonTextPairs =
            listOf(
                "outline on surface" to (colorScheme.outline to colorScheme.surface),
                "outline on surfaceContainerLow" to (colorScheme.outline to colorScheme.surfaceContainerLow),
                "outline on surfaceContainer" to (colorScheme.outline to colorScheme.surfaceContainer),
                "primary border on surfaceContainerLow" to (colorScheme.primary to colorScheme.surfaceContainerLow),
                "secondary border on surface" to (colorScheme.secondary to colorScheme.surface),
                "error border on surfaceContainerLow" to (colorScheme.error to colorScheme.surfaceContainerLow),
                "mutedActionIcon on surface" to (extendedColors.mutedActionIcon to colorScheme.surface),
            )

        nonTextPairs.forEach { (label, pair) ->
            assertContrastAtLeast(
                pairLabel = "$schemeName: $label",
                foreground = pair.first,
                background = pair.second,
                minimum = WCAG_AA_NON_TEXT,
            )
        }

        val resolvedRatio = contrastRatio(extendedColors.resolvedInk, colorScheme.surface)
        val mutedActionRatio = contrastRatio(extendedColors.mutedActionIcon, colorScheme.surface)
        val secondaryMetadataRatio = contrastRatio(colorScheme.onSurfaceVariant, colorScheme.surface)

        assertTrue(
            "$schemeName: mutedActionIcon (${formatRatio(mutedActionRatio)}) should not be " +
                "dimmer than resolvedInk (${formatRatio(resolvedRatio)})",
            mutedActionRatio >= resolvedRatio,
        )
        assertTrue(
            "$schemeName: resolvedInk (${formatRatio(resolvedRatio)}) should remain softly " +
                "receded beneath onSurfaceVariant (${formatRatio(secondaryMetadataRatio)})",
            resolvedRatio < secondaryMetadataRatio,
        )
    }

    private fun assertContrastAtLeast(
        pairLabel: String,
        foreground: Color,
        background: Color,
        minimum: Double,
    ) {
        val ratio = contrastRatio(foreground, background)
        assertTrue(
            "Expected $pairLabel contrast >= ${formatRatio(minimum)}, but was ${formatRatio(ratio)}",
            ratio >= minimum,
        )
    }

    private fun contrastRatio(
        foreground: Color,
        background: Color,
    ): Double {
        val opaqueForeground =
            if (foreground.alpha < 1f) {
                foreground.compositeOver(background)
            } else {
                foreground
            }
        val fgLuminance = opaqueForeground.luminance().toDouble()
        val bgLuminance = background.luminance().toDouble()
        val lighter = max(fgLuminance, bgLuminance)
        val darker = min(fgLuminance, bgLuminance)
        return (lighter + LUMINANCE_OFFSET) / (darker + LUMINANCE_OFFSET)
    }

    private fun formatRatio(ratio: Double): String = "%.2f:1".format(ratio)

    private companion object {
        const val WCAG_AA_NORMAL_TEXT = 4.5
        const val WCAG_AA_NON_TEXT = 3.0
        const val LUMINANCE_OFFSET = 0.05
    }
}
