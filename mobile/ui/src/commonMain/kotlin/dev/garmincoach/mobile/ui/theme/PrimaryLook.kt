package dev.garmincoach.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// V5-3 §2.5 Ink & volt: how a Primary (and the selected tab pill and sidebar item) is built. Pure functions of the colour set, so the
// decisions are tested without a screen. Dark and dark IC: a flat volt (hue) fill, ink label. Light and light IC: an ink fill with the
// theme's hue as label and icon. No edge in any set (the ink fill is its own boundary). Pressed: light `LightPressedFill`; every other set
// keeps its fill and only scales (R1). The label is `onAccent` in every set and state.

/** The width of a Secondary (outline) button's edge: 1 dp. */
val SecondaryEdgeWidth: Dp = 1.dp

/** A Secondary's edge: the grey `edge` when enabled, the fainter `hair` when disabled (its label is `ink3` then); the fill is transparent in both. */
fun GcColors.secondaryEdge(enabled: Boolean): Color = if (enabled) edge else hair

/** The fill of an enabled Primary: `accent`; pressed in the light set it is [LightPressedFill]. Dark, dark IC and light IC only scale (done by the button itself). */
fun GcColors.primaryFill(pressed: Boolean): Color = if (pressed && !isDark && !highContrast) LightPressedFill else accent
