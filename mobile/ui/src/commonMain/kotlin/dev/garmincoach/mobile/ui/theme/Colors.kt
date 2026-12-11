package dev.garmincoach.mobile.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import dev.garmincoach.mobile.text.Domain

// Design v5 "Floodlight & Cobalt" colour tokens (V5-3, docs/design/v5/v5-3-floodlight-cobalt.md; values from tools/palette/check.py --kotlin):
// 42 tokens per mode, four modes (dark, light, dark IC, light IC). The ONLY file with hex values: every other file reads a token (a test
// scans for `Color(0x`). Volt is the base accent; Flare and Pulse are themes; [GcColors.withAccent] is the one seam that swaps the four accent tokens.

private fun hex(rgb: Int): Color = Color(0xFF000000.toInt() or rgb)

/** V5-3 §2.5: the fill of a pressed Primary in light (a lighter ink, "the light dims"); every other set keeps its fill and only scales (R1). */
val LightPressedFill: Color = hex(0x2A303C)

/** The four tokens a theme swaps (§2.2, §3). Nothing else may differ between themes. */
@Immutable
data class AccentColors(val accent: Color, val onAccent: Color, val accentText: Color, val accentTint: Color)

/** One day state of the Today hero (V5-3 §4.3): panel, verdict ink, "Gereedheid" ink, day word and stair. */
@Immutable
data class DayTone(val fill: Color, val ink: Color, val ink2: Color, val sig: Color)

/** The four ordered day states (V5-3 §4.3). */
@Immutable
data class DayColors(val rust: DayTone, val rustig: DayTone, val gewoon: DayTone, val goed: DayTone)

@Immutable
data class GcColors(
    val bg: Color,
    val surface: Color,
    /** Pressed, segmented track, neutral bands (skeleton, gap boxes, the "geen verschil" zone). */
    val surface2: Color,
    val hair: Color,
    /** Control outlines and neutral band edges (3:1 on `bg` in every mode). */
    val edge: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    /** The fill of the one primary per view and of the selected tab (§2.7). Never in a plot. */
    val accent: Color,
    val onAccent: Color,
    /** Links, focus ring, selected-segment ring, back chevron. */
    val accentText: Color,
    val accentTint: Color,
    /** The Today hero only (V5-3 §4.3). */
    val day: DayColors,
    val sleep: Color,
    val hrv: Color,
    val rhr: Color,
    val bb: Color,
    val load: Color,
    val food: Color,
    val weight: Color,
    val sleepTint: Color,
    val hrvTint: Color,
    val rhrTint: Color,
    val bbTint: Color,
    val loadTint: Color,
    val foodTint: Color,
    val weightTint: Color,
    val isDark: Boolean,
    /** Increase Contrast: the IC columns of §2, band edges solid. */
    val highContrast: Boolean,
) {
    /** The four tokens a theme swaps, as one value. */
    val accents: AccentColors get() = AccentColors(accent, onAccent, accentText, accentTint)

    /** THE seam for the accent theme (V5-2): a copy with only the four accent tokens replaced. */
    fun withAccent(a: AccentColors): GcColors = copy(accent = a.accent, onAccent = a.onAccent, accentText = a.accentText, accentTint = a.accentTint)

    companion object {
        val Dark = GcColors(
            bg = hex(0x0B0E14), surface = hex(0x131822), surface2 = hex(0x1C2230), hair = hex(0x252C3B), edge = hex(0x6E7A90),
            ink = hex(0xF2F5FA), ink2 = hex(0xB8C1D1), ink3 = hex(0x929CAE),
            accent = hex(0xCBFF33), onAccent = hex(0x0B0E14), accentText = hex(0xCBFF33), accentTint = hex(0x262E0E),
            day = DayColors(
                rust = DayTone(hex(0x161B26), hex(0xF2F5FA), hex(0xADB1B9), hex(0x7E8BAE)),
                rustig = DayTone(hex(0x112238), hex(0xF2F5FA), hex(0xACB4C0), hex(0x5CB8FF)),
                gewoon = DayTone(hex(0x0E2930), hex(0xF2F5FA), hex(0xACB7BC), hex(0xA6E6EE)),
                goed = DayTone(hex(0x1D2E08), hex(0xF2F5FA), hex(0xB0B9B0), hex(0xCBFF33)),
            ),
            sleep = hex(0x7099FF), hrv = hex(0x23D4D4), rhr = hex(0x96DC2C), bb = hex(0x7099FF), load = hex(0x96DC2C), food = hex(0x96DC2C), weight = hex(0x7099FF),
            sleepTint = hex(0x1D263B), hrvTint = hex(0x172F35), rhrTint = hex(0x223121), bbTint = hex(0x1D263B), loadTint = hex(0x223121),
            foodTint = hex(0x223121), weightTint = hex(0x1D263B),
            isDark = true, highContrast = false,
        )
        val Light = GcColors(
            bg = hex(0xF2F5F8), surface = hex(0xFFFFFF), surface2 = hex(0xE6EBF1), hair = hex(0xD5DCE5), edge = hex(0x74808F),
            ink = hex(0x0B0E14), ink2 = hex(0x444C5C), ink3 = hex(0x5A6374),
            // V5-3 §2.5 Ink & volt: an ink fill with the theme's hue as label, no edge.
            accent = hex(0x0B0E14), onAccent = hex(0xCBFF33), accentText = hex(0x3D5C00), accentTint = hex(0xEEF8D2),
            day = DayColors(
                rust = DayTone(hex(0xE6EAF2), hex(0x0B0E14), hex(0x3F424A), hex(0x4C6294)),
                rustig = DayTone(hex(0xDCEBFA), hex(0x0B0E14), hex(0x3D434B), hex(0x175D9B)),
                gewoon = DayTone(hex(0xD6F3F5), hex(0x0B0E14), hex(0x3B444A), hex(0x0E5C63)),
                goed = DayTone(hex(0xE4FAAD), hex(0x0B0E14), hex(0x3E463B), hex(0x355202)),
            ),
            sleep = hex(0x194BCE), hrv = hex(0x077A87), rhr = hex(0x4C7C00), bb = hex(0x194BCE), load = hex(0x4C7C00), food = hex(0x4C7C00), weight = hex(0x194BCE),
            sleepTint = hex(0xEEF3FD), hrvTint = hex(0xF0F5F6), rhrTint = hex(0xF2F6EF), bbTint = hex(0xEEF3FD), loadTint = hex(0xF2F6EF),
            foodTint = hex(0xF2F6EF), weightTint = hex(0xEEF3FD),
            isDark = false, highContrast = false,
        )
        val DarkIc = GcColors(
            bg = hex(0x000000), surface = hex(0x0E1219), surface2 = hex(0x181E29), hair = hex(0x66718A), edge = hex(0xBFC8D6),
            ink = hex(0xFFFFFF), ink2 = hex(0xDCE2EC), ink3 = hex(0xC5CCD8),
            accent = hex(0xCBFF33), onAccent = hex(0x000000), accentText = hex(0xD6FF5C), accentTint = hex(0x2B350C),
            day = DayColors(
                rust = DayTone(hex(0x10151F), hex(0xFFFFFF), hex(0xC9CACD), hex(0xAFBEDF)),
                rustig = DayTone(hex(0x0B1B2F), hex(0xFFFFFF), hex(0xC8CCD2), hex(0x9CD4FC)),
                gewoon = DayTone(hex(0x07222A), hex(0xFFFFFF), hex(0xC8CED0), hex(0xABE6ED)),
                goed = DayTone(hex(0x182806), hex(0xFFFFFF), hex(0xCBD0C8), hex(0xCBFF33)),
            ),
            sleep = hex(0x87B1FD), hrv = hex(0x2AC3BB), rhr = hex(0x96DC2C), bb = hex(0x87B1FD), load = hex(0x96DC2C), food = hex(0x96DC2C), weight = hex(0x87B1FD),
            sleepTint = hex(0x1C2533), hrvTint = hex(0x16272C), rhrTint = hex(0x1E2A22), bbTint = hex(0x1C2533), loadTint = hex(0x1E2A22),
            foodTint = hex(0x1E2A22), weightTint = hex(0x1C2533),
            isDark = true, highContrast = true,
        )
        val LightIc = GcColors(
            bg = hex(0xEBEFF4), surface = hex(0xFFFFFF), surface2 = hex(0xE0E6EE), hair = hex(0x8A94A3), edge = hex(0x454E5D),
            ink = hex(0x000000), ink2 = hex(0x2A303C), ink3 = hex(0x3A4250),
            accent = hex(0x000000), onAccent = hex(0xCBFF33), accentText = hex(0x273A00), accentTint = hex(0xE6F3C2),
            day = DayColors(
                rust = DayTone(hex(0xE6EAF2), hex(0x000000), hex(0x131314), hex(0x384A75)),
                rustig = DayTone(hex(0xDCEBFA), hex(0x000000), hex(0x111315), hex(0x07447C)),
                gewoon = DayTone(hex(0xD6F3F5), hex(0x000000), hex(0x101415), hex(0x16434B)),
                goed = DayTone(hex(0xE4FAAD), hex(0x000000), hex(0x12150B), hex(0x273D03)),
            ),
            sleep = hex(0x0D37AB), hrv = hex(0x005E66), rhr = hex(0x2C5C0A), bb = hex(0x0D37AB), load = hex(0x2C5C0A), food = hex(0x2C5C0A), weight = hex(0x0D37AB),
            sleepTint = hex(0xF4F7FC), hrvTint = hex(0xF5F8F8), rhrTint = hex(0xF6F8F5), bbTint = hex(0xF4F7FC), loadTint = hex(0xF6F8F5),
            foodTint = hex(0xF6F8F5), weightTint = hex(0xF4F7FC),
            isDark = false, highContrast = true,
        )

        fun of(dark: Boolean, highContrast: Boolean): GcColors = when {
            dark && highContrast -> DarkIc
            dark -> Dark
            highContrast -> LightIc
            else -> Light
        }
    }
}

/** The accent themes (§3): Volt is the base set of [GcColors]; Flare and Pulse swap only the four accent tokens. */
enum class AccentTheme { Volt, Flare, Pulse }

private object ThemeTable {
    // docs/design/v5/v5-3-tokens.json / tools/palette/check.py --kotlin (V5-3): accent, on-accent, accent-text, accent-tint per mode.
    val flare = mapOf(
        GcColors.Dark to AccentColors(hex(0xFF7A1A), hex(0x0B0E14), hex(0xF08944), hex(0x33200F)),
        GcColors.Light to AccentColors(hex(0x0B0E14), hex(0xFF7A1A), hex(0x91380E), hex(0xFDE9D9)),
        GcColors.DarkIc to AccentColors(hex(0xF08944), hex(0x000000), hex(0xF2AF90), hex(0x3A240F)),
        GcColors.LightIc to AccentColors(hex(0x000000), hex(0xF08944), hex(0x5F2D16), hex(0xFCE3CF)),
    )
    val pulse = mapOf(
        GcColors.Dark to AccentColors(hex(0xFD70A7), hex(0x0B0E14), hex(0xFD70A7), hex(0x36142A)),
        GcColors.Light to AccentColors(hex(0x0B0E14), hex(0xFD70A7), hex(0xC2185F), hex(0xFCE4EF)),
        GcColors.DarkIc to AccentColors(hex(0xFF5C89), hex(0x000000), hex(0xFF9ACB), hex(0x3D1630)),
        GcColors.LightIc to AccentColors(hex(0x000000), hex(0xFF5C89), hex(0x76183C), hex(0xFADCE9)),
    )
}

/** The four accent tokens of [theme] for this (mode x contrast) set; Volt is the set's own. */
fun GcColors.accentsFor(theme: AccentTheme): AccentColors {
    val base = GcColors.of(isDark, highContrast)
    return when (theme) {
        AccentTheme.Volt -> base.accents
        AccentTheme.Flare -> ThemeTable.flare.getValue(base)
        AccentTheme.Pulse -> ThemeTable.pulse.getValue(base)
    }
}

/** This colour set in [theme]: only the four accent fields differ (§3). */
fun GcColors.themed(theme: AccentTheme): GcColors = withAccent(accentsFor(theme))

/** The identity hue of an answer's domain (v5 §5): Presteren `load`, Herstel `hrv`, Slaap & stress `sleep`. */
fun GcColors.domainHue(d: Domain): Color = when (d) {
    Domain.PERFORMING -> load
    Domain.RECOVERY -> hrv
    Domain.SLEEP -> sleep
}

/**
 * The day colour of the Today hero (V5-3 §4.3), from the stair step of the readiness call: 1 Rustdag (REST), 2 Rustige dag (EASY), 3 Gewone dag
 * (NORMAL), 4 Goed om te gaan (GO). Step 0 (pending night, learning without a call, no data) and anything else: null = a neutral hero.
 * The call is `status.verdict.call.level` (read by `StatusText.level`, shared/.../text/StatusText.kt:181, only when the call is OK); `StatusText.stepOf`
 * (:216) turns it into the stair step and `StatusText.stair` (:225) into `VerdictModel.stair.step`, which `VerdictHeader` (TodayScreen.kt) passes here.
 */
fun GcColors.dayTone(step: Int): DayTone? = when (step) {
    1 -> day.rust
    2 -> day.rustig
    3 -> day.gewoon
    4 -> day.goed
    else -> null
}
