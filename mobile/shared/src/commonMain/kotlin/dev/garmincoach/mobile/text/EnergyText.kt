package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.DisplayView
import dev.garmincoach.mobile.api.EnergyConsentState
import dev.garmincoach.mobile.api.EnergyConsentView
import dev.garmincoach.mobile.api.EnergyLimit
import dev.garmincoach.mobile.format.dateTimeParts
import dev.garmincoach.mobile.format.formatDayMonth
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.batteries
import dev.garmincoach.mobile.i18n.energy
import dev.garmincoach.mobile.i18n.forms

/**
 * Words and rules of the Energie parts of the settings (ADR 0034 sections 1, 2 and 12): which word a state takes. The words are only
 * [dev.garmincoach.mobile.i18n.EnergyDict]'s; the backend sends codes.
 */
object EnergyText {
    /** The five consent paragraphs in reading order, each with its short label (`energy.consent.h.*`, design section 5.1): (label key, text key). */
    val consentParts: List<Pair<String, String>> = listOf(
        "energy.consent.h.medical" to "energy.consent.medical",
        "energy.consent.h.what" to "battery.consent.what",
        "energy.consent.h.where" to "energy.consent.where",
        "energy.consent.h.none" to "energy.consent.none",
        "energy.consent.h.stop" to "energy.consent.stop",
    )

    /**
     * The word of a key that lives in the Energie words or, since ADR 0035 (`energie-2`), in the batteries words: the consent's "what" text
     * (`battery.consent.what`), the wipe's (`battery.wipe.what`), `battery.noGarmin`. The energy words win; a key in neither is a bug the
     * parity tests and the snapshots catch.
     */
    fun wordOf(lang: Lang, key: String): String = if (lang.energy.has(key)) lang.energy[key] else lang.batteries[key]

    /** The line under a wipe that did not work: `energy.wipe.failed`, or a demo server's refusal (ADR 0044 D12). */
    fun wipeFailed(refused: Boolean, lang: Lang): String = if (refused) lang.forms["err.DEMO_READ_ONLY"] else lang.energy["energy.wipe.failed"]

    /** The wipe's "what goes" text (`battery.wipe.what`, ADR 0035 section 4.2). */
    fun wipeWhat(lang: Lang): String = lang.batteries["battery.wipe.what"]

    /** The Energie line when there is no Garmin: `battery.noGarmin` (the check works without one). */
    fun noGarmin(lang: Lang): String = lang.batteries["battery.noGarmin"]

    /**
     * B3 (ADR 0035 section 7.9): the sheet says the terms changed whenever the stored consent is an earlier one: the function says OUTDATED, or
     * the stored version is not the one this app was built for. Nothing accepted yet (NONE) is a first consent: no such line.
     */
    fun termsChanged(state: EnergyConsentState?, acceptedVersion: String?): Boolean =
        state == EnergyConsentState.OUTDATED || (acceptedVersion != null && acceptedVersion != CONSENT_VERSION)

    /** The consent version this app was built for (ADR 0035 section 4.1): posted by every agree, never the server's. */
    const val CONSENT_VERSION = "energie-2"

    /** The value of the Weergave row on the settings root: `display.value.large` / `display.value.normal`; null until the display is known. */
    fun displayValue(view: DisplayView, lang: Lang): String = lang.energy[if (view.largeText) "display.value.large" else "display.value.normal"]

    /**
     * The value of the Afspraken row: "akkoord op 7 december" (the date never breaks inside itself: no-break spaces); null while the consent is
     * not read or not accepted.
     */
    fun consentValue(consent: EnergyConsentView?, lang: Lang): String? {
        val at = consent?.acceptedAt ?: return null
        val date = dateTimeParts(at)?.first ?: return null
        return lang.energy.fill("energy.consent.row.value", "date" to formatDayMonth(date, lang).replace(' ', Char(0xA0)))
    }

    /** What the medication row's sub line says: `energy.med.none` while not answered, else `energy.med.settingsNote`. */
    fun medicationLine(answer: Boolean?, lang: Lang): String = lang.energy[if (answer == null) "energy.med.none" else "energy.med.settingsNote"]

    /** The limit's sub line: `energy.limit.edge` after a tap at the edge, else `energy.limit.sub`. */
    fun limitLine(edge: Boolean, lang: Lang): String = lang.energy[if (edge) "energy.limit.edge" else "energy.limit.sub"]

    /** True when the stepper's − (or +) has nothing left to do: the value is at 5 (or 60). The button stays focusable and says why on a tap. */
    fun atLowest(threshold: Int): Boolean = threshold <= EnergyLimit.MIN
    fun atHighest(threshold: Int): Boolean = threshold >= EnergyLimit.MAX

    /** What a screen reader says for the stepper's value: "Jouw grens 25". */
    fun limitSpoken(threshold: Int, lang: Lang): String = lang.energy.fill("energy.threshold.label", "n" to threshold.toString())
}
