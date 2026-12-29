package dev.opencoach.mobile.api

import kotlinx.serialization.Serializable

// Mirrors of ADR 0034 section 9 "Functions and display" and "Consent, settings, wipe" (Energie, native parity E11a). Same rules as Dto.kt:
// unknown fields ignored, an unknown code decodes to UNKNOWN (read as the safe value named on each enum), nullable = the API may send
// null, a default = the field may be absent (an older server). The backend sends codes only; the words are in EnergyDict.

/** The state of the stored consent in `energy.consent` of `GET /api/functions`. UNKNOWN reads as NONE (the sheet opens; the server decides). */
@Serializable(with = EnergyConsentState.S::class)
enum class EnergyConsentState { NONE, CURRENT, OUTDATED, UNKNOWN; object S : LenientEnumSerializer<EnergyConsentState>("EnergyConsentState", entries, UNKNOWN) }

/** `energy` of `GET /api/functions`: the switch, no reason (`why` is null for Energie) and the consent state. Absent (an older server) = off. */
@Serializable
data class EnergyFunction(val on: Boolean = false, val why: FunctionWhy? = null, val consent: EnergyConsentState = EnergyConsentState.NONE) {
    /** True when switching on needs no sheet: the current consent version is stored. */
    val consentCurrent: Boolean get() = consent == EnergyConsentState.CURRENT
}

/** The start screen of `GET/PUT /api/display`. UNKNOWN reads as TODAY. */
@Serializable(with = StartScreen.S::class)
enum class StartScreen { TODAY, ENERGY, UNKNOWN; object S : LenientEnumSerializer<StartScreen>("StartScreen", entries, UNKNOWN) }

/** `colourMode` of `GET/PUT /api/display` (ADR 0034 section 17): SYSTEM follows the phone. UNKNOWN reads as SYSTEM. */
@Serializable(with = ColourMode.S::class)
enum class ColourMode { SYSTEM, DARK, LIGHT, UNKNOWN; object S : LenientEnumSerializer<ColourMode>("ColourMode", entries, UNKNOWN) }

/** `accent` of `GET/PUT /api/display` (ADR 0034 section 17). UNKNOWN reads as VOLT. */
@Serializable(with = AccentChoice.S::class)
enum class AccentChoice { VOLT, FLARE, PULSE, UNKNOWN; object S : LenientEnumSerializer<AccentChoice>("AccentChoice", entries, UNKNOWN) }

/**
 * `GET/PUT /api/display`: [startScreen] is the effective one (TODAY while Energie is off), [storedStartScreen] the stored one. The defaults
 * are the answer to anything that is not a 200 ("no Energie, normal text", section 9 compatibility). [colourMode] and [accent] are absent
 * from an older server: SYSTEM and VOLT (ADR 0034 section 17).
 */
@Serializable
data class DisplayView(
    val largeText: Boolean = false,
    val startScreen: StartScreen = StartScreen.TODAY,
    val storedStartScreen: StartScreen = StartScreen.TODAY,
    val colourMode: ColourMode = ColourMode.SYSTEM,
    val accent: AccentChoice = AccentChoice.VOLT,
) {
    /** The mode the app draws: UNKNOWN (a newer server's value) reads as SYSTEM. */
    val effectiveMode: ColourMode get() = if (colourMode == ColourMode.UNKNOWN) ColourMode.SYSTEM else colourMode

    /** The accent the app draws: UNKNOWN reads as VOLT. */
    val effectiveAccent: AccentChoice get() = if (accent == AccentChoice.UNKNOWN) AccentChoice.VOLT else accent

    /** True when the app opens on the Energie tab. */
    val startsOnEnergy: Boolean get() = startScreen == StartScreen.ENERGY
}

/** `GET/POST /api/energy/consent`: [version] is the current text's version; [acceptedVersion] and [acceptedAt] are null until accepted. */
@Serializable
data class EnergyConsentView(val version: String, val acceptedVersion: String? = null, val acceptedAt: String? = null)

/** `POST /api/energy/consent {"version"}`. */
@Serializable
data class EnergyConsentInput(val version: String)

/**
 * `GET/PUT /api/energy/settings`: `heartRateMedication` null = not answered (treated as no); `questions` null = an older server, which asks
 * nothing (ADR 0034 section 20.9). Health data: never logged.
 */
@Serializable
data class EnergySettingsView(val heartRateMedication: Boolean? = null, val threshold: Int = 25, val questions: Boolean? = null, val exercises: Boolean? = null) {
    override fun toString(): String = "EnergySettingsView(redacted)"
}

/** The limit's range and step (ADR 0034 section 2: 5 to 60 in steps of 5). */
object EnergyLimit {
    const val MIN = 5
    const val MAX = 60
    const val STEP = 5
}
