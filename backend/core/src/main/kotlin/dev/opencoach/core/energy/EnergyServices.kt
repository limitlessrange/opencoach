package dev.opencoach.core.energy

import dev.opencoach.core.energy.port.DisplayRepository
import dev.opencoach.core.energy.port.EnergyDataWipe
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.model.UserId
import dev.opencoach.core.shared.TransactionRunner
import java.time.Clock

/**
 * ADR 0034 section 2: the consent and the person's Energie settings (medication answer, threshold, the questions switch). Acts as the user it is given (RLS).
 * Check order of the writes (ADR 0034 section 9): consent 409, then field 400. Nothing here logs a value.
 */
class EnergySettingsService(
    private val settings: EnergySettingsRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) {
    fun consent(userId: UserId): ConsentView {
        val stored = settings.find(userId)
        return ConsentView(EnergyConsent.CURRENT_VERSION, stored?.consentVersion, stored?.consentAt)
    }

    /** Idempotent: a second acceptance of the same version keeps the first `acceptedAt`. [ConsentVersionMismatchException] for another version. */
    fun acceptConsent(userId: UserId, version: String): ConsentView {
        if (version != EnergyConsent.CURRENT_VERSION) throw ConsentVersionMismatchException()
        settings.acceptConsent(userId, version, clock.instant())
        return consent(userId)
    }

    fun settings(userId: UserId): EnergySettingsView {
        val stored = settings.find(userId)
        return EnergySettingsView(stored?.heartRateMedication, stored?.threshold ?: EnergyDefaults.THRESHOLD, stored?.questions ?: true, stored?.exercises ?: true)
    }

    /** The write gate of ADR 0034 section 8 EB5: the stored row, or [EnergyConsentRequiredException] unless the current consent is stored. */
    fun requireConsent(userId: UserId): StoredEnergySettings {
        val stored = settings.find(userId)
        if (stored == null || stored.consent != ConsentState.CURRENT) throw EnergyConsentRequiredException()
        return stored
    }

    /** An absent field keeps the stored value, `heartRateMedication` null clears it. Every field is checked before anything is written. */
    fun save(userId: UserId, patch: EnergySettingsPatch): EnergySettingsView = transactions.run {
        settings.lockWrites(userId) // the lock BEFORE the consent: a save queued behind a wipe re-reads the consent once the wipe has committed (409, not a 500)
        val stored = requireConsent(userId)
        val medication = when (val field = patch.heartRateMedication) {
            Patch.Absent -> stored.heartRateMedication
            Patch.Malformed -> throw InvalidEnergySettingsException("heartRateMedication")
            is Patch.Value -> field.value
        }
        val threshold = when (val field = patch.threshold) {
            Patch.Absent -> stored.threshold
            Patch.Malformed -> throw InvalidEnergySettingsException("threshold")
            is Patch.Value -> field.value.also { if (!EnergyDefaults.validThreshold(it)) throw InvalidEnergySettingsException("threshold") }
        }
        val questions = when (val field = patch.questions) {
            Patch.Absent -> stored.questions
            Patch.Malformed -> throw InvalidEnergySettingsException("questions")
            is Patch.Value -> field.value
        }
        val exercises = when (val field = patch.exercises) {
            Patch.Absent -> stored.exercises
            Patch.Malformed -> throw InvalidEnergySettingsException("exercises")
            is Patch.Value -> field.value
        }
        val now = clock.instant()
        check(settings.saveSettings(userId, medication, threshold, questions, now)) { "no energy_settings row after the consent check" }
        if (exercises != stored.exercises) check(settings.setExercises(userId, exercises, now)) { "no energy_settings row after the consent check" }
        EnergySettingsView(medication, threshold, questions, exercises)
    }
}

/** ADR 0034 sections 1.3 and 1.5: the large text and the start screen. The effective start screen is TODAY while Energie is off. */
class DisplayService(
    private val display: DisplayRepository,
    private val energy: EnergyActive,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) {
    fun view(userId: UserId): DisplayView {
        val stored = display.find(userId)
        return view(
            stored?.largeText ?: false,
            stored?.startScreen ?: StartScreen.TODAY,
            stored?.colourMode ?: ColourMode.SYSTEM,
            stored?.accent ?: AccentTheme.VOLT,
            energy.isOn(userId),
        )
    }

    /**
     * Absent = keep. Check order: `startScreen` ENERGY while Energie is off is [EnergyOffException] (409), then every field is checked
     * ([InvalidDisplayException], 400), then the write.
     */
    fun save(userId: UserId, patch: DisplayPatch): DisplayView = transactions.run {
        val energyOn = energy.isOn(userId)
        val requested = patch.startScreen
        if (requested is Patch.Value && requested.value == StartScreen.ENERGY.name && !energyOn) throw EnergyOffException()
        val stored = display.find(userId)
        val largeText = when (val field = patch.largeText) {
            Patch.Absent -> stored?.largeText ?: false
            Patch.Malformed -> throw InvalidDisplayException("largeText")
            is Patch.Value -> field.value
        }
        val startScreen = when (requested) {
            Patch.Absent -> stored?.startScreen ?: StartScreen.TODAY
            Patch.Malformed -> throw InvalidDisplayException("startScreen")
            is Patch.Value -> StartScreen.entries.firstOrNull { it.name == requested.value } ?: throw InvalidDisplayException("startScreen")
        }
        val colourMode = when (val field = patch.colourMode) {
            Patch.Absent -> stored?.colourMode ?: ColourMode.SYSTEM
            Patch.Malformed -> throw InvalidDisplayException("colourMode")
            is Patch.Value -> ColourMode.entries.firstOrNull { it.name == field.value } ?: throw InvalidDisplayException("colourMode")
        }
        val accent = when (val field = patch.accent) {
            Patch.Absent -> stored?.accent ?: AccentTheme.VOLT
            Patch.Malformed -> throw InvalidDisplayException("accent")
            is Patch.Value -> AccentTheme.entries.firstOrNull { it.name == field.value } ?: throw InvalidDisplayException("accent")
        }
        display.save(userId, largeText, startScreen, colourMode, accent, clock.instant())
        view(largeText, startScreen, colourMode, accent, energyOn)
    }

    /** The wipe's part: a stored ENERGY becomes TODAY, the large text stays. */
    fun resetEnergyStartScreen(userId: UserId) = display.resetEnergyStartScreen(userId, clock.instant())

    private fun view(largeText: Boolean, stored: StartScreen, colourMode: ColourMode, accent: AccentTheme, energyOn: Boolean) =
        DisplayView(largeText, if (energyOn) stored else StartScreen.TODAY, stored, colourMode, accent)
}

/**
 * ADR 0034 section 2.3 "Wis mijn energiegegevens", one transaction: deletes the Energie rows (the adapter's list), turns Energie off and chosen,
 * resets an Energie start screen. Keeps `large_text`, every Garmin table and `daily_progress`. Idempotent: also when nothing is stored.
 */
class EnergyWipeService(
    private val wipe: EnergyDataWipe,
    private val energy: EnergySwitchOff,
    private val display: DisplayService,
    private val transactions: TransactionRunner,
) {
    fun wipe(userId: UserId) {
        transactions.run {
            wipe.deleteAll(userId)
            energy.switchOff(userId)
            display.resetEnergyStartScreen(userId)
        }
    }
}
