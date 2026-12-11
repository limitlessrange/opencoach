package dev.garmincoach.mobile.settings

import dev.garmincoach.mobile.api.AccentChoice
import dev.garmincoach.mobile.api.ColourMode

/**
 * The last known colour mode and accent (ADR 0034 section 17), kept on the device next to the language so a cold start draws the right
 * theme before `GET /api/display` answers. Device-wide, not a secret. A missing, unknown or malformed value reads as the defaults
 * (SYSTEM, VOLT); the server's answer is the truth and overwrites it.
 *
 * Device-wide on purpose, like the language: it is NOT cleared on logout (the login screen should already draw the last theme), and the
 * first `GET /api/display` answer of the next login replaces it, so a second person on the phone sees the previous theme only until then.
 */
class ThemeCache(private val store: KeyValueStore) {
    fun mode(): ColourMode = when (store.get(MODE)) {
        ColourMode.DARK.name -> ColourMode.DARK
        ColourMode.LIGHT.name -> ColourMode.LIGHT
        else -> ColourMode.SYSTEM
    }

    fun accent(): AccentChoice = when (store.get(ACCENT)) {
        AccentChoice.FLARE.name -> AccentChoice.FLARE
        AccentChoice.PULSE.name -> AccentChoice.PULSE
        else -> AccentChoice.VOLT
    }

    /** Stores what the server confirmed (UNKNOWN is stored as the default it reads as). */
    fun remember(mode: ColourMode, accent: AccentChoice) {
        store.set(MODE, if (mode == ColourMode.UNKNOWN) ColourMode.SYSTEM.name else mode.name)
        store.set(ACCENT, if (accent == AccentChoice.UNKNOWN) AccentChoice.VOLT.name else accent.name)
    }

    companion object {
        const val MODE = "colourMode"
        const val ACCENT = "accent"
    }
}
