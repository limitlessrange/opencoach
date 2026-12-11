package dev.garmincoach.mobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.ColourMode

// The ONE place for the look (ADR 0012 §6, design v2 system.md §11): colours, type, spacing, shapes, motion.

@Immutable
data class GcSpacing(
    val s4: Dp = 4.dp,
    val s8: Dp = 8.dp,
    val s12: Dp = 12.dp,
    val s16: Dp = 16.dp,
    val s20: Dp = 20.dp,
    val s24: Dp = 24.dp,
    val s32: Dp = 32.dp,
    /** v4 §4: 20 on iPhone, 40 on iPad. */
    val gutter: Dp = 20.dp,
    val section: Dp = 20.dp,
    val panel: Dp = 16.dp,
    val row: Dp = 48.dp,
    val target: Dp = 44.dp,
    /** Window width from which the app is "regular": sidebar, two columns (§2). */
    val regularFrom: Dp = 700.dp,
    /** v4 D20: 220 pt. */
    val sidebar: Dp = 220.dp,
    val rail: Dp = 76.dp,
    val list: Dp = 320.dp,
)

@Immutable
data class GcShapes(
    /** v4 §4 radii: panel 20, control 12, sheet 22, capsules full. */
    val panel: RoundedCornerShape = RoundedCornerShape(20.dp),
    val control: RoundedCornerShape = RoundedCornerShape(12.dp),
    val sheet: RoundedCornerShape = RoundedCornerShape(22.dp),
    val inner: RoundedCornerShape = RoundedCornerShape(7.dp),
    val capsule: RoundedCornerShape = RoundedCornerShape(percent = 50),
)

/** Durations in ms; all zero under Reduce Motion (crossfade only, no draw-in, §6). */
@Immutable
data class GcMotion(val state: Int = 180, val drawIn: Int = 300, val marker: Int = 200, val reduced: Boolean = false) {
    companion object {
        val Reduced = GcMotion(state = 0, drawIn = 0, marker = 0, reduced = true)
    }
}

val LocalGcColors = staticCompositionLocalOf { GcColors.Light }
val LocalGcType = staticCompositionLocalOf<GcType> { error("GcTheme missing") }
val LocalGcSpacing = staticCompositionLocalOf { GcSpacing() }
val LocalGcShapes = staticCompositionLocalOf { GcShapes() }
val LocalGcMotion = staticCompositionLocalOf { GcMotion() }
val LocalA11y = staticCompositionLocalOf { PlatformA11y() }

object Gc {
    val colors: GcColors @Composable get() = LocalGcColors.current
    val type: GcType @Composable get() = LocalGcType.current
    val spacing: GcSpacing @Composable get() = LocalGcSpacing.current
    val shapes: GcShapes @Composable get() = LocalGcShapes.current
    val motion: GcMotion @Composable get() = LocalGcMotion.current
    val a11y: PlatformA11y @Composable get() = LocalA11y.current
}

/**
 * The v2 theme. `regular` = a window of at least 700 pt (iPad). Font sizes are scaled per iOS text style by the
 * platform (UIFontMetrics), so Compose's own font scale is set to 1 here to avoid scaling twice.
 */
@Composable
fun GcTheme(
    regular: Boolean = false,
    darkOverride: Boolean? = null,
    a11yOverride: PlatformA11y? = null,
    /** ADR 0034 section 1.5 "Grote letters en veel contrast" (`GET /api/display`): at least AX1 type, the contrast colours, 56 pt targets. */
    largeText: Boolean = false,
    /** ADR 0034 section 17 "Licht of donker": SYSTEM follows the phone, DARK and LIGHT force it. [darkOverride] (snapshots) wins over it. */
    mode: ColourMode = ColourMode.SYSTEM,
    /** ADR 0034 section 17 "Kleur": swaps only the four accent tokens (design v5 §3). */
    accent: AccentTheme = AccentTheme.Volt,
    content: @Composable () -> Unit,
) {
    // The override is for the JVM snapshot harness (light/dark, AX3) and previews; the app passes none.
    val platform = rememberPlatformA11y()
    val a11y = (a11yOverride ?: platform).let { if (largeText) it.withLargeText() else it }
    val systemDark = isSystemInDarkTheme()
    val dark = darkOverride ?: resolveDark(mode, systemDark)
    // `GcColors.of(dark, highContrast = system || largeText)`: withLargeText() has set increaseContrast. Then the accent theme (four fields).
    val colors = GcColors.of(dark, a11y.increaseContrast).themed(accent)
    val text = gcTextFamily()
    val numerals = gcNumeralFamily()
    val display = gcDisplayFamilies()
    val type = remember(text, numerals, display, a11y, regular) { gcType(text, numerals, a11y, regular, display) }
    // v4 §4: phone gutter 20, wide gutter 40.
    val spacing = (if (regular) GcSpacing(gutter = 40.dp) else GcSpacing()).let { if (largeText) it.copy(row = 56.dp, target = 56.dp) else it }
    val density = LocalDensity.current
    // Material 3 is the engine of the standard components (R18): the scheme, type scale and shapes all come from the v4 tokens.
    val scheme = remember(colors) { gcColorScheme(colors) }
    val typography = remember(type) { gcMaterialTypography(type) }
    val selection = remember(colors) { TextSelectionColors(handleColor = colors.ink, backgroundColor = colors.accentTint) }
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, fontScale = 1f),
        LocalGcColors provides colors,
        LocalGcType provides type,
        LocalGcSpacing provides spacing,
        LocalGcShapes provides GcShapes(),
        LocalGcMotion provides if (a11y.reduceMotion) GcMotion.Reduced else GcMotion(),
        LocalA11y provides a11y,
        // No ripple (v2: the indication is the state change itself) and every control at least 44 pt (HIG), not Material's 48.
        LocalRippleConfiguration provides null,
        // ADR 0034 section 1.5: 56 pt targets with large text.
        LocalMinimumInteractiveComponentSize provides if (largeText) 56.dp else 44.dp,
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = gcMaterialShapes()) {
            // After MaterialTheme, which sets its own (primary at 40 % alpha): ink handles, the opaque `band-bg` highlight (ink on it 13:1).
            CompositionLocalProvider(LocalTextSelectionColors provides selection, content = content)
        }
    }
}
