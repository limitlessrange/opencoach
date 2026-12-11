package dev.garmincoach.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import dev.garmincoach.mobile.api.AccentChoice
import dev.garmincoach.mobile.api.ColourMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * V5-2 (docs/design/v5/system.md §11.4, §3, §12): the 40 changed hex values (read from tokens.py), the Flare and Pulse tables, how the person's
 * mode and accent become a theme, and what a light Primary looks like. The hex literals here are the transcription check against tokens.py.
 */
class V52ColorsTest {
    private fun c(rgb: Int) = Color(0xFF000000.toInt() or rgb)
    private val sets = listOf(GcColors.Dark, GcColors.Light, GcColors.DarkIc, GcColors.LightIc)

    // ---- §11.4: the 40 values ----

    // The V5-2 body battery and load values were replaced by the V5-3 data tones (V53DataColorsTest); the Primary stays here.
    @Test
    fun `light carries the V5-2 Primary values`() = GcColors.Light.run {
        assertEquals(c(0x0B0E14), accent)
        assertEquals(c(0xCBFF33), onAccent)
    }

    @Test
    fun `light IC carries the V5-2 Primary values`() = GcColors.LightIc.run {
        assertEquals(c(0x000000), accent)
        assertEquals(c(0xCBFF33), onAccent)
    }

    // ---- §3: the accent themes ----

    @Test
    fun `Volt is each sets own accent tokens`() {
        sets.forEach { assertEquals(it.accents, it.accentsFor(AccentTheme.Volt)) }
    }

    @Test
    fun `Flare and Pulse swap the accent in light and light IC as the table says`() {
        assertEquals(AccentColors(c(0x0B0E14), c(0xFF7A1A), c(0x91380E), c(0xFDE9D9)), GcColors.Light.accentsFor(AccentTheme.Flare))
        assertEquals(AccentColors(c(0x000000), c(0xF08944), c(0x5F2D16), c(0xFCE3CF)), GcColors.LightIc.accentsFor(AccentTheme.Flare))
        assertEquals(AccentColors(c(0x0B0E14), c(0xFD70A7), c(0xC2185F), c(0xFCE4EF)), GcColors.Light.accentsFor(AccentTheme.Pulse))
        assertEquals(AccentColors(c(0x000000), c(0xFF5C89), c(0x76183C), c(0xFADCE9)), GcColors.LightIc.accentsFor(AccentTheme.Pulse))
    }

    @Test
    fun `Flare and Pulse in dark and dark IC follow the table`() {
        assertEquals(AccentColors(c(0xFF7A1A), c(0x0B0E14), c(0xF08944), c(0x33200F)), GcColors.Dark.accentsFor(AccentTheme.Flare))
        assertEquals(AccentColors(c(0xF08944), c(0x000000), c(0xF2AF90), c(0x3A240F)), GcColors.DarkIc.accentsFor(AccentTheme.Flare))
        assertEquals(AccentColors(c(0xFD70A7), c(0x0B0E14), c(0xFD70A7), c(0x36142A)), GcColors.Dark.accentsFor(AccentTheme.Pulse))
        assertEquals(AccentColors(c(0xFF5C89), c(0x000000), c(0xFF9ACB), c(0x3D1630)), GcColors.DarkIc.accentsFor(AccentTheme.Pulse))
    }

    @Test
    fun `every theme in every set changes only the four accent fields`() {
        sets.forEach { base ->
            AccentTheme.entries.forEach { theme ->
                val themed = base.themed(theme)
                assertEquals(base, themed.copy(accent = base.accent, onAccent = base.onAccent, accentText = base.accentText, accentTint = base.accentTint), "$theme touched a field that is not an accent field")
                if (theme != AccentTheme.Volt) assertNotEquals(base.accents, themed.accents, "$theme changed nothing")
            }
        }
    }

    @Test
    fun `a themed set finds its own theme again`() {
        sets.forEach { base -> AccentTheme.entries.forEach { assertEquals(base.accentsFor(it), base.themed(AccentTheme.Pulse).accentsFor(it)) } }
    }

    // ---- the person's two settings as the theme reads them ----

    @Test
    fun `automatic follows the phone and dark and light force the mode`() {
        assertEquals(true, resolveDark(ColourMode.SYSTEM, systemDark = true))
        assertEquals(false, resolveDark(ColourMode.SYSTEM, systemDark = false))
        assertEquals(true, resolveDark(ColourMode.DARK, systemDark = false))
        assertEquals(false, resolveDark(ColourMode.LIGHT, systemDark = true))
        assertEquals(true, resolveDark(ColourMode.UNKNOWN, systemDark = true), "a value this build does not know follows the phone")
    }

    @Test
    fun `the accent setting maps to its theme and an unknown value is Volt`() {
        assertEquals(AccentTheme.Volt, AccentChoice.VOLT.theme())
        assertEquals(AccentTheme.Flare, AccentChoice.FLARE.theme())
        assertEquals(AccentTheme.Pulse, AccentChoice.PULSE.theme())
        assertEquals(AccentTheme.Volt, AccentChoice.UNKNOWN.theme())
    }

    @Test
    fun `the shell tint is the accent text of the theme for the appearance`() {
        assertEquals(0xFF3D5C00L, accentTextArgb(AccentTheme.Volt, dark = false, highContrast = false))
        assertEquals(0xFFD6FF5CL, accentTextArgb(AccentTheme.Volt, dark = true, highContrast = true))
        assertEquals(0xFFF08944L, accentTextArgb(AccentTheme.Flare, dark = true, highContrast = false))
        assertEquals(0xFF76183CL, accentTextArgb(AccentTheme.Pulse, dark = false, highContrast = true))
    }

    // ---- §12: what a Primary is made of ----

    @Test
    fun `the light Primary is the ink with the volt label and light IC is black with the volt label`() {
        assertEquals(GcColors.Light.ink, GcColors.Light.primaryFill(pressed = false))
        assertEquals(c(0xCBFF33), GcColors.Light.onAccent)
        assertEquals(GcColors.LightIc.ink, GcColors.LightIc.primaryFill(pressed = false))
        assertEquals(c(0xCBFF33), GcColors.LightIc.onAccent)
    }

    @Test
    fun `a pressed Primary is 2A303C in light and keeps its fill in the other three sets`() {
        assertEquals(c(0x2A303C), GcColors.Light.primaryFill(pressed = true))
        assertEquals(c(0x2A303C), LightPressedFill)
        assertEquals(GcColors.Light.accent, GcColors.Light.primaryFill(pressed = false))
        listOf(GcColors.LightIc, GcColors.Dark, GcColors.DarkIc).forEach {
            assertEquals(it.accent, it.primaryFill(pressed = true))
            assertEquals(it.accent, it.primaryFill(pressed = false))
        }
    }

    @Test
    fun `Flare and Pulse in light are ink with their hue label and press like Volt`() {
        listOf(AccentTheme.Flare to 0xFF7A1A, AccentTheme.Pulse to 0xFD70A7).forEach { (t, hue) ->
            val light = GcColors.Light.themed(t)
            assertEquals(GcColors.Light.ink, light.accent)
            assertEquals(c(hue), light.onAccent)
            assertEquals(c(0x2A303C), light.primaryFill(pressed = true))
        }
        listOf(AccentTheme.Flare to 0xF08944, AccentTheme.Pulse to 0xFF5C89).forEach { (t, hue) ->
            val ic = GcColors.LightIc.themed(t)
            assertEquals(GcColors.LightIc.ink, ic.accent)
            assertEquals(c(hue), ic.onAccent)
            assertEquals(ic.accent, ic.primaryFill(pressed = true))
        }
    }

    @Test
    fun `the light label is the themes dark accent in light and the IC hue is the dark IC accent`() {
        AccentTheme.entries.forEach { t ->
            assertEquals(GcColors.Dark.accentsFor(t).accent, GcColors.Light.accentsFor(t).onAccent, "$t light label is not its dark accent")
            assertEquals(GcColors.DarkIc.accentsFor(t).accent, GcColors.LightIc.accentsFor(t).onAccent, "$t light IC label is not its dark IC accent")
        }
    }
}
