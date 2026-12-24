package net.neoturbine.seshat.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

@Immutable
data class SeshatExtendedColors(
    val resolvedInk: Color,
    val resolvedOutline: Color,
    val resolvedContainer: Color,
    val mutedActionIcon: Color,
)

internal val LightSeshatExtendedColors =
    SeshatExtendedColors(
        resolvedInk = ResolvedInkLight,
        resolvedOutline = ResolvedOutlineLight,
        resolvedContainer = ResolvedContainerLight,
        mutedActionIcon = MutedActionIconLight,
    )

internal val DarkSeshatExtendedColors =
    SeshatExtendedColors(
        resolvedInk = ResolvedInkDark,
        resolvedOutline = ResolvedOutlineDark,
        resolvedContainer = ResolvedContainerDark,
        mutedActionIcon = MutedActionIconDark,
    )

internal fun dynamicExtendedColors(
    colorScheme: ColorScheme,
    darkTheme: Boolean,
): SeshatExtendedColors =
    SeshatExtendedColors(
        resolvedInk =
            colorScheme.onSurfaceVariant.copy(
                alpha = if (darkTheme) DynamicResolvedInkDarkAlpha else DynamicResolvedInkLightAlpha,
            ),
        resolvedOutline = colorScheme.outlineVariant.copy(alpha = DynamicResolvedOutlineAlpha),
        resolvedContainer = colorScheme.surfaceContainerLow.copy(alpha = DynamicResolvedContainerAlpha),
        mutedActionIcon = colorScheme.onSurfaceVariant.copy(alpha = DynamicMutedActionIconAlpha),
    )

val LocalSeshatExtendedColors = staticCompositionLocalOf { LightSeshatExtendedColors }

object SeshatThemeTokens {
    val extendedColors: SeshatExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSeshatExtendedColors.current
}

internal val SeshatLightColorScheme =
    lightColorScheme(
        primary = SlateInk,
        onPrimary = ParchmentBackground,
        primaryContainer = SlateInkContainer,
        onPrimaryContainer = OnSlateInkContainer,
        secondary = WarmStone,
        onSecondary = ParchmentBackground,
        secondaryContainer = WarmStoneContainer,
        onSecondaryContainer = OnWarmStoneContainer,
        tertiary = TerracottaAccent,
        onTertiary = ParchmentBackground,
        tertiaryContainer = TerracottaWash,
        onTertiaryContainer = OnTerracottaWash,
        background = ParchmentBackground,
        onBackground = CarbonInk,
        surface = ParchmentBackground,
        onSurface = CarbonInk,
        surfaceVariant = ParchmentSurfaceLow,
        onSurfaceVariant = MutedGraphite,
        surfaceContainerLowest = ParchmentSurfaceLowest,
        surfaceContainerLow = ParchmentSurfaceLow,
        surfaceContainer = ParchmentSurfaceContainer,
        surfaceContainerHigh = ParchmentSurfaceHigh,
        surfaceContainerHighest = ParchmentSurfaceHighest,
        outline = SepiaOutline,
        outlineVariant = SepiaRule,
        error = EditorialErrorLight,
        onError = ParchmentBackground,
        errorContainer = EditorialErrorContainerLight,
        onErrorContainer = OnEditorialErrorContainerLight,
    )

internal val SeshatDarkColorScheme =
    darkColorScheme(
        primary = PeriwinkleSlate,
        onPrimary = OnPeriwinkleSlate,
        primaryContainer = PeriwinkleSlateContainer,
        onPrimaryContainer = OnPeriwinkleSlateContainer,
        secondary = WarmAshSecondary,
        onSecondary = OnWarmAshSecondary,
        secondaryContainer = WarmAshContainer,
        onSecondaryContainer = OnWarmAshContainer,
        tertiary = MutedClay,
        onTertiary = OnMutedClay,
        tertiaryContainer = MutedClayContainer,
        onTertiaryContainer = OnMutedClayContainer,
        background = ObsidianBackground,
        onBackground = SoftParchment,
        surface = ObsidianBackground,
        onSurface = SoftParchment,
        surfaceVariant = ObsidianSurfaceLow,
        onSurfaceVariant = WarmAsh,
        surfaceContainerLowest = ObsidianSurfaceLowest,
        surfaceContainerLow = ObsidianSurfaceLow,
        surfaceContainer = ObsidianSurfaceContainer,
        surfaceContainerHigh = ObsidianSurfaceHigh,
        surfaceContainerHighest = ObsidianSurfaceHighest,
        outline = DarkAshOutline,
        outlineVariant = DarkSepiaRule,
        error = EditorialErrorDark,
        onError = OnEditorialErrorDark,
        errorContainer = EditorialErrorContainerDark,
        onErrorContainer = OnEditorialErrorContainerDark,
    )

@Composable
fun SeshatTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val colorScheme =
        remember(darkTheme, dynamicColor, context, configuration) {
            when {
                dynamicColor && darkTheme -> dynamicDarkColorScheme(context)
                dynamicColor && !darkTheme -> dynamicLightColorScheme(context)
                darkTheme -> SeshatDarkColorScheme
                else -> SeshatLightColorScheme
            }
        }
    val extendedColors =
        remember(darkTheme, dynamicColor, colorScheme) {
            when {
                dynamicColor -> dynamicExtendedColors(colorScheme = colorScheme, darkTheme = darkTheme)
                darkTheme -> DarkSeshatExtendedColors
                else -> LightSeshatExtendedColors
            }
        }

    CompositionLocalProvider(LocalSeshatExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SeshatTypography,
            content = content,
        )
    }
}
