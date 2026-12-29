package dev.opencoach.core.energy

import java.time.Instant

/** ADR 0034 section 2.1: the consent text of Energie is versioned; a new version needs an ADR amendment. */
object EnergyConsent {
    const val CURRENT_VERSION = "energie-2"

    /** `NONE` = nothing stored, `CURRENT` = the stored version is [CURRENT_VERSION], `OUTDATED` = an older version. */
    fun state(storedVersion: String?): ConsentState = when (storedVersion) {
        null -> ConsentState.NONE
        CURRENT_VERSION -> ConsentState.CURRENT
        else -> ConsentState.OUTDATED
    }
}

enum class ConsentState { NONE, CURRENT, OUTDATED }

/** What `GET /api/energy/consent` shows: the current [version] and what the person accepted (both null before the first consent). */
data class ConsentView(val version: String, val acceptedVersion: String?, val acceptedAt: Instant?)

/** Defaults of the person's Energie settings (ADR 0034 section 9: no row = these). */
object EnergyDefaults {
    const val THRESHOLD = 25
    const val THRESHOLD_MIN = 5
    const val THRESHOLD_MAX = 60
    const val THRESHOLD_STEP = 5

    fun validThreshold(value: Int): Boolean = value in THRESHOLD_MIN..THRESHOLD_MAX && value % THRESHOLD_STEP == 0
}

/**
 * One `energy_settings` row (ADR 0034 section 9). The medication answer and the threshold are health data (section 2.4): [toString] says
 * nothing about them, so no log line or exception message can carry them.
 */
class StoredEnergySettings(
    val consentVersion: String?,
    val consentAt: Instant?,
    val heartRateMedication: Boolean?,
    val threshold: Int,
    val updatedAt: Instant,
    /** ADR 0034 section 20.9: whether the app may ask about a moment that stands out; on unless the person switched it off. */
    val questions: Boolean = true,
    /** ADR 0035 section 12.7: whether something small may be offered at a very low score; on unless the person switched it off. */
    val exercises: Boolean = true,
) {
    val consent: ConsentState get() = EnergyConsent.state(consentVersion)

    override fun toString(): String = "StoredEnergySettings(redacted)"
}

/** What `GET/PUT /api/energy/settings` shows. [heartRateMedication] null = not answered (treated as no). Redacted in [toString]. */
data class EnergySettingsView(val heartRateMedication: Boolean?, val threshold: Int, val questions: Boolean = true, val exercises: Boolean = true) {
    override fun toString(): String = "EnergySettingsView(redacted)"
}

/** One field of a partial update: not sent (keep the stored value), sent with a value (null included where the field allows it), or sent with a wrong type. */
sealed interface Patch<out T> {
    data object Absent : Patch<Nothing>

    data object Malformed : Patch<Nothing>

    class Value<T>(val value: T) : Patch<T> {
        override fun toString(): String = "Patch.Value(redacted)"
    }
}

/** `PUT /api/energy/settings`: an absent key keeps the stored value; `heartRateMedication` null clears it. Redacted in [toString]. */
class EnergySettingsPatch(
    val heartRateMedication: Patch<Boolean?>,
    val threshold: Patch<Int>,
    val questions: Patch<Boolean> = Patch.Absent,
    val exercises: Patch<Boolean> = Patch.Absent,
) {
    override fun toString(): String = "EnergySettingsPatch(redacted)"
}

/** 409 ENERGY_CONSENT_REQUIRED: the current consent version is not stored (ADR 0034 sections 1.1, 2.1, 8 EB5). Fixed text. */
class EnergyConsentRequiredException : RuntimeException("Energie needs your consent first")

/** 400 CONSENT_VERSION_MISMATCH: a stale client sent another version than [EnergyConsent.CURRENT_VERSION]. Fixed text, the sent version is not echoed. */
class ConsentVersionMismatchException : RuntimeException("This is not the current consent version")

/** 400 ENERGY_SETTINGS_INVALID with the [field] (`heartRateMedication`, `threshold`, `questions` or `exercises`), never the value. */
class InvalidEnergySettingsException(val field: String) : RuntimeException("The Energie settings have a value that is out of range")

/** 400 DISPLAY_INVALID with the [field] (`largeText`, `startScreen`, `colourMode` or `accent`), never the value. */
class InvalidDisplayException(val field: String) : RuntimeException("The display settings have a value that is out of range")

/** 409 ENERGY_OFF: the start screen Energie needs Energie switched on. */
class EnergyOffException : RuntimeException("Energie is off")

/** Where the app opens (ADR 0034 section 1.3). */
enum class StartScreen { TODAY, ENERGY }

/** The colour mode of the apps (ADR 0034 section 17): SYSTEM follows the phone or browser. */
enum class ColourMode { SYSTEM, DARK, LIGHT }

/** The accent theme of the apps (ADR 0034 section 17). */
enum class AccentTheme { VOLT, FLARE, PULSE }

/** One `user_display` row. Not health data. */
data class StoredDisplay(
    val largeText: Boolean,
    val startScreen: StartScreen,
    val colourMode: ColourMode,
    val accent: AccentTheme,
    val updatedAt: Instant,
)

/** `GET/PUT /api/display`: [startScreen] is the effective one (TODAY while Energie is off), [storedStartScreen] the stored one. */
data class DisplayView(
    val largeText: Boolean,
    val startScreen: StartScreen,
    val storedStartScreen: StartScreen,
    val colourMode: ColourMode,
    val accent: AccentTheme,
)

/**
 * `PUT /api/display`: absent key = keep. [startScreen], [colourMode] and [accent] are the raw text so that the check order (409 before 400)
 * can be kept in core.
 */
data class DisplayPatch(
    val largeText: Patch<Boolean>,
    val startScreen: Patch<String>,
    val colourMode: Patch<String> = Patch.Absent,
    val accent: Patch<String> = Patch.Absent,
)
