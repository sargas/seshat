package net.neoturbine.seshat.ui.theme

import androidx.compose.ui.graphics.Color

// Light Mode — "Archival Parchment" (Warm Paper & Ink)
internal val ParchmentBackground = Color(0xFFFAF7F2)
internal val ParchmentSurfaceLowest = Color(0xFFFFFDFA)
internal val ParchmentSurfaceLow = Color(0xFFF3EEE6)
internal val ParchmentSurfaceContainer = Color(0xFFECE5DA)
internal val ParchmentSurfaceHigh = Color(0xFFE5DDD0)
internal val ParchmentSurfaceHighest = Color(0xFFDED4C5)

internal val CarbonInk = Color(0xFF1C1B18)
internal val MutedGraphite = Color(0xFF5E5A52)

internal val SlateInk = Color(0xFF3D4A5D)
internal val SlateInkContainer = Color(0xFFDDE4EE)
internal val OnSlateInkContainer = Color(0xFF1F2937)

internal val WarmStone = Color(0xFF6B655B)
internal val WarmStoneContainer = Color(0xFFE8E1D6)
internal val OnWarmStoneContainer = Color(0xFF2C2924)

internal val TerracottaAccent = Color(0xFF8A4F33)
internal val TerracottaWash = Color(0xFFF2DFD3)
internal val OnTerracottaWash = Color(0xFF6E3B22)

internal val SepiaOutline = Color(0xFF867E72)
internal val SepiaRule = Color(0xFFDDD5C8)

internal val EditorialErrorLight = Color(0xFF9F3D34)
internal val EditorialErrorContainerLight = Color(0xFFF6DFDC)
internal val OnEditorialErrorContainerLight = Color(0xFF5D1D17)

// Dark Mode — "Evening Desk" (Warm Obsidian & Soft Parchment)
internal val ObsidianBackground = Color(0xFF171614)
internal val ObsidianSurfaceLowest = Color(0xFF121110)
internal val ObsidianSurfaceLow = Color(0xFF201E1B)
internal val ObsidianSurfaceContainer = Color(0xFF282521)
internal val ObsidianSurfaceHigh = Color(0xFF312D28)
internal val ObsidianSurfaceHighest = Color(0xFF3B3630)

internal val SoftParchment = Color(0xFFECE7DF)
internal val WarmAsh = Color(0xFFA59F94)

internal val PeriwinkleSlate = Color(0xFFB4C5DC)
internal val OnPeriwinkleSlate = Color(0xFF1B2533)
internal val PeriwinkleSlateContainer = Color(0xFF2E3A4B)
internal val OnPeriwinkleSlateContainer = Color(0xFFDCE6F4)

internal val WarmAshSecondary = Color(0xFFC5BEB3)
internal val OnWarmAshSecondary = Color(0xFF2B2823)
internal val WarmAshContainer = Color(0xFF38342E)
internal val OnWarmAshContainer = Color(0xFFE6E0D6)

internal val MutedClay = Color(0xFFDDA58B)
internal val OnMutedClay = Color(0xFF462617)
internal val MutedClayContainer = Color(0xFF4B3022)
internal val OnMutedClayContainer = Color(0xFFF2CBB6)

internal val DarkAshOutline = Color(0xFF7D776D)
internal val DarkSepiaRule = Color(0xFF3B3731)

internal val EditorialErrorDark = Color(0xFFE59890)
internal val OnEditorialErrorDark = Color(0xFF4A1A15)
internal val EditorialErrorContainerDark = Color(0xFF662721)
internal val OnEditorialErrorContainerDark = Color(0xFFFADAD6)

// Calibrated resolved-item tokens for DONE (x), CROSSED_OUT (•), and Archive MIGRATED (>).
// Tuned separately for Archival Parchment (~5.03:1 on surface, ~4.65:1 on resolvedContainer) and
// Evening Desk (~5.14:1 on surface, ~4.67:1 on resolvedContainer) so resolved items stay softly
// receded behind open ink while meeting WCAG 2.1 AA (4.5:1) legibility.
internal val ResolvedInkLight = Color(0xFF6F6A61)
internal val ResolvedOutlineLight = Color(0xFFCFC7BA)
internal val ResolvedContainerLight = Color(0xFFF3EEE6)
internal val MutedActionIconLight = Color(0xFF676259)

internal val ResolvedInkDark = Color(0xFF8E887E)
internal val ResolvedOutlineDark = Color(0xFF3E3A34)
internal val ResolvedContainerDark = Color(0xFF211F1C)
internal val MutedActionIconDark = Color(0xFF969086)

// Calibrated alphas used only when Material You Dynamic Color is active, keeping resolved ink
// and muted action icons WCAG AA compliant while softly receded beneath primary ink.
internal const val DynamicResolvedInkLightAlpha = 0.86f
internal const val DynamicResolvedInkDarkAlpha = 0.84f
internal const val DynamicResolvedOutlineAlpha = 0.45f
internal const val DynamicResolvedContainerAlpha = 0.50f
internal const val DynamicMutedActionIconAlpha = 0.90f
