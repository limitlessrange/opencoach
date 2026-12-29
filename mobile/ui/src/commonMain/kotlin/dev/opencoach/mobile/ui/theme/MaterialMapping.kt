package dev.opencoach.mobile.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Material 3 is the engine of the standard components (redesign R18); the v4 tokens are the only source. Nothing here
// is a new design: every slot is read from [GcColors], [GcType] or the v4 radii, and no metric hue ever enters the scheme.

/**
 * The full M3 `ColorScheme` of one v5 palette (docs/design/v5/system.md §2.7). The accent fills only the one primary and the selected
 * tab, drawn by GcButton and the tab bar from [GcColors.accent] (V5-3 §2.5), never through M3: M3's `primary` is `ink` with a `surface` label,
 * so a stock M3 control reads as an ink chip and never as a Primary; links and focus use `accentText`; no valence; errors are words and a heavier ink border (never red);
 * `outline` = [GcColors.edge] (3:1 on the
 * grounds it is drawn on, WCAG 1.4.11; the hairline is 1.4:1 and stays `outlineVariant`, decorative only), and
 * `surfaceTint` is transparent so no component takes a tonal tint.
 */
fun gcColorScheme(c: GcColors): ColorScheme {
    // Every role is set, so the light/dark base of the factory only matters for the Fixed roles, which nothing reads.
    val base = if (c.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c.ink, onPrimary = c.surface, primaryContainer = c.surface2, onPrimaryContainer = c.ink, inversePrimary = c.surface,
        secondary = c.ink2, onSecondary = c.surface,
        // Selected SegmentedButton / FilterChip = ink fill (v4: selected is ink, never a tint).
        secondaryContainer = c.ink, onSecondaryContainer = c.surface,
        tertiary = c.ink, onTertiary = c.surface, tertiaryContainer = c.surface2, onTertiaryContainer = c.ink,
        background = c.bg, onBackground = c.ink,
        surface = c.surface, onSurface = c.ink, surfaceVariant = c.surface2, onSurfaceVariant = c.ink2,
        surfaceTint = Color.Transparent,
        inverseSurface = c.ink, inverseOnSurface = c.surface,
        error = c.ink, onError = c.surface, errorContainer = c.surface2, onErrorContainer = c.ink,
        outline = c.edge, outlineVariant = c.hair, scrim = Color.Black,
        surfaceBright = c.surface, surfaceDim = c.bg,
        surfaceContainerLowest = c.surface, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
        surfaceContainerHigh = c.surface2, surfaceContainerHighest = c.surface2,
    )
}

/** The v4 radii on the M3 shape slots: 7 selected switch segment, 12 fields and controls, 20 grouped sections, 22 sheets (unused). */
fun gcMaterialShapes(): Shapes = Shapes(
    extraSmall = RoundedCornerShape(7.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(22.dp),
)

/** A capsule for what stays one line (R18); a control whose label can wrap takes [lineCapsule]. */
val GcCapsule = CircleShape

/**
 * Buttons and chips are capsules (R18), with a corner of at most half the height of the control with ONE line: [style]'s line with
 * [padding] above and below it, at least [minHeight]. A label that wraps then gets a rounded rectangle whose corners do not run over
 * its letters; a one-line control is the full capsule.
 */
@Composable
fun lineCapsuleRadius(style: TextStyle, padding: Dp, minHeight: Dp = 0.dp): Dp {
    // Measured, not read from [style]: a line can be drawn lower than its lineHeight.
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val line = remember(measurer, style, density) { with(density) { measurer.measure("A", style).size.height.toDp() } }
    return maxOf(minHeight, line + padding * 2) / 2
}

/** The shape with [lineCapsuleRadius]. */
@Composable
fun lineCapsule(style: TextStyle, padding: Dp, minHeight: Dp = 0.dp): RoundedCornerShape = RoundedCornerShape(lineCapsuleRadius(style, padding, minHeight))

/**
 * Material's 15 type slots, every one taken from the already scaled [GcType] roles, so Dynamic Type reaches every Material
 * component. (`GcTheme` forces `fontScale = 1`: a slot copied from Material's own sizes would stay at 1× and ignore the
 * text size setting.) display* = the verdict, headline* = the lede, titleLarge/Medium = the title, titleSmall = subheadline
 * strong, body* = body / subheadline / footnote, labelLarge = button, labelMedium = footnote strong, labelSmall = caption.
 * Only labelLarge (`button`) and labelSmall (`caption`) stop growing at AX3 (the named exceptions of #327); the display and
 * headline slots (heads) grow on past AX3 to the size of `body` and stop there (#82: a head is never smaller than the text under it);
 * title*, body* and the labelMedium slot keep growing to AX5, a bold slot as far as its plain twin.
 */
fun gcMaterialTypography(t: GcType): Typography = Typography(
    displayLarge = t.verdict, displayMedium = t.verdict, displaySmall = t.verdict,
    headlineLarge = t.lede, headlineMedium = t.lede, headlineSmall = t.lede,
    titleLarge = t.takeaway, titleMedium = t.takeaway, titleSmall = t.subhead,
    bodyLarge = t.body, bodyMedium = t.subheadRegular, bodySmall = t.footnote,
    labelLarge = t.button, labelMedium = t.footnoteStrong, labelSmall = t.caption,
)
