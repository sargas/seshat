package net.neoturbine.seshat.ui.theme

import androidx.compose.ui.graphics.Color

// Light Mode — "Archival Parchment" (Warm Paper & Ink)
val ParchmentBackground = Color(0xFFFAF7F2)
val ParchmentSurface = Color(0xFFFAF7F2)
val ParchmentSurfaceLowest = Color(0xFFFFFDFA)
val ParchmentSurfaceLow = Color(0xFFF3EEE6)
val ParchmentSurfaceContainer = Color(0xFFECE5DA)
val ParchmentSurfaceHigh = Color(0xFFE5DDD0)
val ParchmentSurfaceHighest = Color(0xFFDED4C5)

val CarbonInk = Color(0xFF1C1B18)
val MutedGraphite = Color(0xFF5E5A52)

val SlateInk = Color(0xFF3D4A5D)
val SlateInkContainer = Color(0xFFDDE4EE)
val OnSlateInkContainer = Color(0xFF1F2937)

val WarmStone = Color(0xFF6B655B)
val WarmStoneContainer = Color(0xFFE8E1D6)
val OnWarmStoneContainer = Color(0xFF2C2924)

val TerracottaAccent = Color(0xFF8A4F33)
val TerracottaWash = Color(0xFFF2DFD3)
val OnTerracottaWash = Color(0xFF6E3B22)

val SepiaOutline = Color(0xFF867E72)
val SepiaRule = Color(0xFFDDD5C8)

val EditorialErrorLight = Color(0xFF9F3D34)
val EditorialErrorContainerLight = Color(0xFFF6DFDC)
val OnEditorialErrorContainerLight = Color(0xFF5D1D17)

// Dark Mode — "Evening Desk" (Warm Obsidian & Soft Parchment)
val ObsidianBackground = Color(0xFF171614)
val ObsidianSurface = Color(0xFF171614)
val ObsidianSurfaceLowest = Color(0xFF121110)
val ObsidianSurfaceLow = Color(0xFF201E1B)
val ObsidianSurfaceContainer = Color(0xFF282521)
val ObsidianSurfaceHigh = Color(0xFF312D28)
val ObsidianSurfaceHighest = Color(0xFF3B3630)

val SoftParchment = Color(0xFFECE7DF)
val WarmAsh = Color(0xFFA59F94)

val PeriwinkleSlate = Color(0xFFB4C5DC)
val OnPeriwinkleSlate = Color(0xFF1B2533)
val PeriwinkleSlateContainer = Color(0xFF2E3A4B)
val OnPeriwinkleSlateContainer = Color(0xFFDCE6F4)

val WarmAshSecondary = Color(0xFFC5BEB3)
val OnWarmAshSecondary = Color(0xFF2B2823)
val WarmAshContainer = Color(0xFF38342E)
val OnWarmAshContainer = Color(0xFFE6E0D6)

val MutedClay = Color(0xFFDDA58B)
val OnMutedClay = Color(0xFF462617)
val MutedClayContainer = Color(0xFF4B3022)
val OnMutedClayContainer = Color(0xFFF2CBB6)

val DarkAshOutline = Color(0xFF7D776D)
val DarkSepiaRule = Color(0xFF3B3731)

val EditorialErrorDark = Color(0xFFE59890)
val OnEditorialErrorDark = Color(0xFF4A1A15)
val EditorialErrorContainerDark = Color(0xFF662721)
val OnEditorialErrorContainerDark = Color(0xFFFADAD6)

// Calibrated resolved-item tokens for DONE (x), CROSSED_OUT (•), and Archive MIGRATED (>).
// Tuned separately for Archival Parchment (~5.03:1 on surface, ~4.65:1 on resolvedContainer) and
// Evening Desk (~5.14:1 on surface, ~4.67:1 on resolvedContainer) so resolved items stay softly
// receded behind open ink while meeting WCAG 2.1 AA (4.5:1) legibility.
val ResolvedInkLight = Color(0xFF6F6A61)
val ResolvedOutlineLight = Color(0xFFCFC7BA)
val ResolvedContainerLight = Color(0xFFF3EEE6)
val MutedActionIconLight = Color(0xFF676259)

val ResolvedInkDark = Color(0xFF8E887E)
val ResolvedOutlineDark = Color(0xFF3E3A34)
val ResolvedContainerDark = Color(0xFF211F1C)
val MutedActionIconDark = Color(0xFF969086)

// Calibrated alphas used only when Material You Dynamic Color is active, keeping resolved ink
// and muted action icons WCAG AA compliant while softly receded beneath primary ink.
const val DynamicResolvedInkLightAlpha = 0.86f
const val DynamicResolvedInkDarkAlpha = 0.84f
const val DynamicResolvedOutlineAlpha = 0.45f
const val DynamicResolvedContainerAlpha = 0.50f
const val DynamicMutedActionIconAlpha = 0.90f
