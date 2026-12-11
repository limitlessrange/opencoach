package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.AccentChoice
import dev.garmincoach.mobile.api.ColourMode
import dev.garmincoach.mobile.api.DisplayView
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.appearance

/**
 * The two colour rows of Instellingen › Weergave (ADR 0034 section 17): their options in order, their words and which one is chosen.
 * Pure, so the page only draws what this says. An unknown server value is drawn as the default it reads as (Automatisch, Volt).
 */
object AppearanceText {
    /** The three choices of "Licht of donker", in the order they are shown (the web's order). */
    val modes: List<ColourMode> = listOf(ColourMode.SYSTEM, ColourMode.DARK, ColourMode.LIGHT)

    /** The three choices of "Kleur", in the order they are shown. */
    val accents: List<AccentChoice> = listOf(AccentChoice.VOLT, AccentChoice.FLARE, AccentChoice.PULSE)

    fun modeLabel(mode: ColourMode, lang: Lang): String = lang.appearance[
        when (mode) {
            ColourMode.DARK -> "display.mode.dark"
            ColourMode.LIGHT -> "display.mode.light"
            ColourMode.SYSTEM, ColourMode.UNKNOWN -> "display.mode.system"
        },
    ]

    fun accentLabel(accent: AccentChoice, lang: Lang): String = lang.appearance[
        when (accent) {
            AccentChoice.FLARE -> "display.accent.flare"
            AccentChoice.PULSE -> "display.accent.pulse"
            AccentChoice.VOLT, AccentChoice.UNKNOWN -> "display.accent.volt"
        },
    ]

    /** The value of the Weergave row on the settings root: the chosen mode and colour, "Automatisch · Volt". */
    fun rowValue(view: DisplayView, lang: Lang): String =
        "${modeLabel(modes[modeIndex(view).coerceAtLeast(0)], lang)} · ${accentLabel(accents[accentIndex(view).coerceAtLeast(0)], lang)}"

    /** The chosen option of "Licht of donker" as an index into [modes]. */
    fun modeIndex(view: DisplayView): Int = modes.indexOf(view.effectiveMode)

    /** The chosen option of "Kleur" as an index into [accents]. */
    fun accentIndex(view: DisplayView): Int = accents.indexOf(view.effectiveAccent)
}
