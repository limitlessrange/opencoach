package dev.opencoach.mobile.ui.theme

import androidx.compose.ui.graphics.toArgb
import dev.opencoach.mobile.api.AccentChoice
import dev.opencoach.mobile.api.ColourMode

// The person's two display settings (ADR 0034 section 17, design v5 §3) as the theme reads them. Pure, so the decisions are tested.

/** Whether the app draws dark: DARK and LIGHT force it, SYSTEM (and a value this build does not know) follows the phone. */
fun resolveDark(mode: ColourMode, systemDark: Boolean): Boolean = when (mode) {
    ColourMode.DARK -> true
    ColourMode.LIGHT -> false
    ColourMode.SYSTEM, ColourMode.UNKNOWN -> systemDark
}

/** The accent theme of the setting: an unknown value reads as Volt. */
fun AccentChoice.theme(): AccentTheme = when (this) {
    AccentChoice.FLARE -> AccentTheme.Flare
    AccentChoice.PULSE -> AccentTheme.Pulse
    AccentChoice.VOLT, AccentChoice.UNKNOWN -> AccentTheme.Volt
}

/**
 * The accent text colour of [accent] in this (dark x contrast) set as 0xAARRGGBB, for the SwiftUI shell's `.tint` (ADR 0034 section 17: the
 * shell tints with `accentText`; its hex stays in [GcColors], never in Swift).
 */
fun accentTextArgb(accent: AccentTheme, dark: Boolean, highContrast: Boolean): Long =
    GcColors.of(dark, highContrast).accentsFor(accent).accentText.toArgb().toLong() and 0xFFFFFFFFL

/**
 * #92 (p1-app-rulings): the canvas of the shell (behind Compose's first frame, the opaque navigation bar) = the page's `bg` of the same
 * four palettes, so there is no seam between bar and page. 0xAARRGGBB; no hex in Swift.
 */
fun shellBgArgb(dark: Boolean, highContrast: Boolean): Long = GcColors.of(dark, highContrast).bg.toArgb().toLong() and 0xFFFFFFFFL

/** #92: the panel of a native list on the shell (the model list's rows) = the page's `surface` of the same four palettes. */
fun shellSurfaceArgb(dark: Boolean, highContrast: Boolean): Long = GcColors.of(dark, highContrast).surface.toArgb().toLong() and 0xFFFFFFFFL
