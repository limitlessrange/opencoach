package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.AccentChoice
import dev.garmincoach.mobile.api.ColourMode
import dev.garmincoach.mobile.api.DisplayView
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.AppearanceText
import kotlin.test.Test
import kotlin.test.assertEquals

/** The two colour rows of Weergave (ADR 0034 section 17): their options, words and chosen index. */
class AppearanceTextTest {
    @Test
    fun `the mode row offers automatic then dark then light in Dutch`() {
        assertEquals(listOf("Automatisch", "Donker", "Licht"), AppearanceText.modes.map { AppearanceText.modeLabel(it, Lang.NL) })
        assertEquals(listOf("Automatic", "Dark", "Light"), AppearanceText.modes.map { AppearanceText.modeLabel(it, Lang.EN) })
    }

    @Test
    fun `the accent row offers volt then flare then pulse`() {
        assertEquals(listOf("Volt", "Flare", "Pulse"), AppearanceText.accents.map { AppearanceText.accentLabel(it, Lang.NL) })
    }

    @Test
    fun `the chosen mode and accent are found by index`() {
        assertEquals(1, AppearanceText.modeIndex(DisplayView(colourMode = ColourMode.DARK)))
        assertEquals(2, AppearanceText.modeIndex(DisplayView(colourMode = ColourMode.LIGHT)))
        assertEquals(1, AppearanceText.accentIndex(DisplayView(accent = AccentChoice.FLARE)))
        assertEquals(2, AppearanceText.accentIndex(DisplayView(accent = AccentChoice.PULSE)))
    }

    @Test
    fun `the Weergave row on the settings root shows the mode and the colour`() {
        assertEquals("Automatisch · Volt", AppearanceText.rowValue(DisplayView(), Lang.NL))
        assertEquals("Donker · Flare", AppearanceText.rowValue(DisplayView(colourMode = ColourMode.DARK, accent = AccentChoice.FLARE), Lang.NL))
        assertEquals("Light · Pulse", AppearanceText.rowValue(DisplayView(colourMode = ColourMode.LIGHT, accent = AccentChoice.PULSE), Lang.EN))
        assertEquals("Automatisch · Volt", AppearanceText.rowValue(DisplayView(colourMode = ColourMode.UNKNOWN, accent = AccentChoice.UNKNOWN), Lang.NL))
    }

    @Test
    fun `an unknown value is shown as the default it reads as`() {
        assertEquals(0, AppearanceText.modeIndex(DisplayView(colourMode = ColourMode.UNKNOWN)))
        assertEquals(0, AppearanceText.accentIndex(DisplayView(accent = AccentChoice.UNKNOWN)))
        assertEquals("Automatisch", AppearanceText.modeLabel(ColourMode.UNKNOWN, Lang.NL))
        assertEquals("Volt", AppearanceText.accentLabel(AccentChoice.UNKNOWN, Lang.NL))
    }
}
