package dev.garmincoach.mobile.ui.theme

import androidx.compose.ui.graphics.toArgb
import dev.garmincoach.mobile.api.AccentChoice
import dev.garmincoach.mobile.api.ColourMode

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
