package dev.opencoach.core.onboarding

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.energy.AccentTheme
import dev.opencoach.core.energy.ColourMode
import dev.opencoach.core.energy.ConsentState
import dev.opencoach.core.energy.ConsentVersionMismatchException
import dev.opencoach.core.energy.DisplayPatch
import dev.opencoach.core.energy.EnergyConsent
import dev.opencoach.core.energy.EnergyConsentRequiredException
import dev.opencoach.core.energy.EnergyOffException
import dev.opencoach.core.energy.EnergySettingsPatch
import dev.opencoach.core.energy.EnergySettingsView
import dev.opencoach.core.energy.InvalidDisplayException
import dev.opencoach.core.energy.InvalidEnergySettingsException
import dev.opencoach.core.energy.Patch
import dev.opencoach.core.energy.StartScreen
import dev.opencoach.core.energy.StoredEnergySettings
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** ADR 0034 sections 1, 2 and 9 (batch E2): the Energie switch, its consent, the settings, the display settings and the wipe, over the fakes. */
class EnergyFunctionTest {
    private val t0 = Instant.parse("2026-12-05T09:14:03Z")
    private val world = OnboardingWorld(t0)
    private val functions = world.functionsService

    private fun consent() = world.energySettings.acceptConsent(TEST_USER, EnergyConsent.CURRENT_VERSION)

    private fun energyOn() {
        consent()
        functions.set(TEST_USER, FunctionName.ENERGY, true)
    }

    private fun displayPatch(
        large: Patch<Boolean> = Patch.Absent,
        start: Patch<String> = Patch.Absent,
        mode: Patch<String> = Patch.Absent,
        accent: Patch<String> = Patch.Absent,
    ) = DisplayPatch(large, start, mode, accent)

    // ------------------------------------------------------------------------------------------------ the switch

    @Test
    fun `Energie is off by default for every mode`() {
        for (mode in GarminMode.entries) {
            val w = OnboardingWorld()
            w.mode(mode)
            w.evidence(foodDays = 28, foodKnown = true, weighIns = 3, weightKnown = true)
            assertThat(w.reader.read(TEST_USER).energy).describedAs("$mode live defaults").isFalse()
            w.functionsService.fix(TEST_USER)
            assertThat(w.functions.rows.getValue(TEST_USER).active.energy).describedAs("$mode fixed").isFalse()
            assertThat(w.functions.rows.getValue(TEST_USER).energyChosen).isFalse()
            val view = w.functionsService.view(TEST_USER)
            assertThat(view.energy.on).isFalse()
            assertThat(view.energy.why).isNull()
            assertThat(view.energyConsent).isEqualTo(ConsentState.NONE)
        }
        val existing = OnboardingWorld()
        existing.functionsService.fixExisting(TEST_USER)
        assertThat(existing.functions.rows.getValue(TEST_USER).active.energy).describedAs("an existing user starts with Energie off too").isFalse()
    }

    @Test
    fun `switching Energie on without the current consent is refused and writes nothing`() {
        assertThatThrownBy { functions.set(TEST_USER, FunctionName.ENERGY, true) }.isInstanceOf(EnergyConsentRequiredException::class.java)
        assertThat(world.functions.rows).describedAs("not even the defaults are fixed by a refused switch").isEmpty()

        // An older consent version is no consent either.
        world.energySettingsRepo.rows[TEST_USER] = StoredEnergySettings("energie-0", t0, null, 25, t0)
        assertThat(functions.view(TEST_USER).energyConsent).isEqualTo(ConsentState.OUTDATED)
        assertThatThrownBy { functions.set(TEST_USER, FunctionName.ENERGY, true) }.isInstanceOf(EnergyConsentRequiredException::class.java)
        assertThat(world.functions.rows).isEmpty()

        consent()
        functions.set(TEST_USER, FunctionName.ENERGY, true)
        assertThat(functions.active(TEST_USER).energy).isTrue()
        assertThat(world.functions.rows.getValue(TEST_USER).energyChosen).isTrue()
    }

    @Test
    fun `switching Energie off never needs consent`() {
        functions.set(TEST_USER, FunctionName.ENERGY, false)

        assertThat(functions.active(TEST_USER).energy).isFalse()
        assertThat(world.functions.rows.getValue(TEST_USER).energyChosen).describedAs("off is also a choice").isTrue()
    }

    @Test
    fun `the view counts Energie in onCountAll only and the coach lists never name Energie`() {
        energyOn()

        val view = functions.view(TEST_USER)

        assertThat(view.energy.on).isTrue()
        assertThat(view.energyConsent).isEqualTo(ConsentState.CURRENT)
        assertThat(view.onCountAll).isEqualTo(view.onCount + 1)
        assertThat(view.coachOff).doesNotContain(FunctionName.ENERGY)
        assertThat(CoachConsent.off(ActiveFunctions(week = false, food = false, weight = false, energy = false))).doesNotContain(FunctionName.ENERGY)
        assertThat(CoachConsent.sends(ActiveFunctions(true, true, true, energy = true), GarminMode.CONNECTED))
            .describedAs("Energie changes nothing the coach is told")
            .isEqualTo(CoachConsent.sends(ActiveFunctions(true, true, true, energy = false), GarminMode.CONNECTED))
    }

    // ------------------------------------------------------------------------------------------------ consent

    @Test
    fun `a consent for another version is a mismatch and stores nothing`() {
        assertThatThrownBy { world.energySettings.acceptConsent(TEST_USER, "energie-1") }.isInstanceOf(ConsentVersionMismatchException::class.java)
        assertThatThrownBy { world.energySettings.acceptConsent(TEST_USER, "") }.isInstanceOf(ConsentVersionMismatchException::class.java)

        assertThat(world.energySettingsRepo.rows).isEmpty()
        assertThat(world.energySettings.consent(TEST_USER).acceptedVersion).isNull()
    }

    @Test
    fun `a second consent keeps the first acceptedAt`() {
        val first = world.energySettings.acceptConsent(TEST_USER, EnergyConsent.CURRENT_VERSION)
        assertThat(first.acceptedAt).isEqualTo(t0)
        val later = OnboardingWorld(t0.plus(Duration.ofDays(3)))
        later.energySettingsRepo.rows.putAll(world.energySettingsRepo.rows)

        val second = later.energySettings.acceptConsent(TEST_USER, EnergyConsent.CURRENT_VERSION)

        assertThat(second.acceptedAt).isEqualTo(t0)
        assertThat(second.acceptedVersion).isEqualTo(EnergyConsent.CURRENT_VERSION)
        assertThat(second.version).isEqualTo(EnergyConsent.CURRENT_VERSION)
    }

    @Test
    fun `a consent keeps the medication answer and the threshold already stored`() {
        consent()
        world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Value(true), Patch.Value(35)))

        consent()

        assertThat(world.energySettings.settings(TEST_USER)).isEqualTo(EnergySettingsView(true, 35))
    }

    // ------------------------------------------------------------------------------------------------ settings

    @Test
    fun `settings default to no answer and 25`() {
        assertThat(world.energySettings.settings(TEST_USER)).isEqualTo(EnergySettingsView(null, 25))
    }

    @Test
    fun `an Energie settings write without the consent is refused before its fields are looked at`() {
        // A bad threshold without consent is still the consent 409 (check order: consent 409, field 400).
        assertThatThrownBy { world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Absent, Patch.Value(7))) }
            .isInstanceOf(EnergyConsentRequiredException::class.java)
        assertThatThrownBy { world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Malformed, Patch.Absent)) }
            .isInstanceOf(EnergyConsentRequiredException::class.java)
        assertThat(world.energySettingsRepo.rows).isEmpty()
    }

    @Test
    fun `an absent key keeps the stored value and an explicit null clears the medication answer`() {
        consent()
        world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Value(true), Patch.Value(40)))

        assertThat(world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Absent, Patch.Value(30)))).isEqualTo(EnergySettingsView(true, 30))
        assertThat(world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Value(false), Patch.Absent))).isEqualTo(EnergySettingsView(false, 30))
        assertThat(world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Value(null), Patch.Absent))).isEqualTo(EnergySettingsView(null, 30))
        assertThat(world.energySettings.settings(TEST_USER)).isEqualTo(EnergySettingsView(null, 30))
    }

    @Test
    fun `the threshold is 5 to 60 in steps of 5 and a bad value changes nothing`() {
        consent()
        world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Value(true), Patch.Value(45)))

        for (bad in listOf(0, 4, 7, 26, 61, 65, -5, 100)) {
            assertThatThrownBy { world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Value(false), Patch.Value(bad))) }
                .describedAs("threshold $bad")
                .isInstanceOfSatisfying(InvalidEnergySettingsException::class.java) { assertThat(it.field).isEqualTo("threshold") }
        }
        assertThatThrownBy { world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Absent, Patch.Malformed)) }
            .isInstanceOfSatisfying(InvalidEnergySettingsException::class.java) { assertThat(it.field).isEqualTo("threshold") }
        assertThatThrownBy { world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Malformed, Patch.Value(30))) }
            .isInstanceOfSatisfying(InvalidEnergySettingsException::class.java) { assertThat(it.field).isEqualTo("heartRateMedication") }

        assertThat(world.energySettings.settings(TEST_USER)).describedAs("nothing was half-written").isEqualTo(EnergySettingsView(true, 45))
        for (good in listOf(5, 25, 60)) {
            assertThat(world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Absent, Patch.Value(good))).threshold).isEqualTo(good)
        }
    }

    @Test
    fun `the request and domain classes of the Energie settings do not print the medication answer or the threshold`() {
        val patch = EnergySettingsPatch(Patch.Value(true), Patch.Value(35))
        val view = EnergySettingsView(true, 35)
        val stored = StoredEnergySettings(EnergyConsent.CURRENT_VERSION, t0, true, 35, t0)

        for (text in listOf(patch.toString(), view.toString(), stored.toString(), Patch.Value(35).toString(), Patch.Value(true).toString())) {
            assertThat(text).doesNotContain("35", "true", "35,")
        }
        assertThat(InvalidEnergySettingsException("threshold").message).doesNotContain("35")
    }

    // ------------------------------------------------------------------------------------------------ display

    @Test
    fun `the start screen is Vandaag while Energie is off and comes back when it is on`() {
        energyOn()
        val saved = world.display.save(TEST_USER, displayPatch(start = Patch.Value("ENERGY")))
        assertThat(saved.startScreen).isEqualTo(StartScreen.ENERGY)

        functions.set(TEST_USER, FunctionName.ENERGY, false)
        val off = world.display.view(TEST_USER)
        assertThat(off.startScreen).describedAs("effective").isEqualTo(StartScreen.TODAY)
        assertThat(off.storedStartScreen).describedAs("the stored value stays").isEqualTo(StartScreen.ENERGY)

        functions.set(TEST_USER, FunctionName.ENERGY, true)
        assertThat(world.display.view(TEST_USER).startScreen).isEqualTo(StartScreen.ENERGY)
    }

    @Test
    fun `display defaults to normal text and Vandaag`() {
        val view = world.display.view(TEST_USER)

        assertThat(view.largeText).isFalse()
        assertThat(view.startScreen).isEqualTo(StartScreen.TODAY)
        assertThat(view.storedStartScreen).isEqualTo(StartScreen.TODAY)
        assertThat(view.colourMode).isEqualTo(ColourMode.SYSTEM)
        assertThat(view.accent).isEqualTo(AccentTheme.VOLT)
    }

    @Test
    fun `colour mode and accent are stored, an absent key keeps them and each invalid value names its field and writes nothing`() {
        val set = world.display.save(TEST_USER, displayPatch(mode = Patch.Value("DARK"), accent = Patch.Value("FLARE")))
        assertThat(set.colourMode).isEqualTo(ColourMode.DARK)
        assertThat(set.accent).isEqualTo(AccentTheme.FLARE)

        val keep = world.display.save(TEST_USER, displayPatch(large = Patch.Value(true)))
        assertThat(keep.colourMode).describedAs("absent keeps").isEqualTo(ColourMode.DARK)
        assertThat(keep.accent).describedAs("absent keeps").isEqualTo(AccentTheme.FLARE)

        for ((patch, field) in listOf(
            displayPatch(large = Patch.Value(false), mode = Patch.Value("BLUE")) to "colourMode",
            displayPatch(large = Patch.Value(false), mode = Patch.Malformed) to "colourMode",
            displayPatch(large = Patch.Value(false), mode = Patch.Value("dark")) to "colourMode",
            displayPatch(large = Patch.Value(false), accent = Patch.Value("RED")) to "accent",
            displayPatch(large = Patch.Value(false), accent = Patch.Malformed) to "accent",
        )) {
            assertThatThrownBy { world.display.save(TEST_USER, patch) }
                .isInstanceOfSatisfying(InvalidDisplayException::class.java) { assertThat(it.field).isEqualTo(field) }
        }
        val after = world.display.view(TEST_USER)
        assertThat(after.largeText).describedAs("no partial write").isTrue()
        assertThat(after.colourMode).isEqualTo(ColourMode.DARK)
        assertThat(after.accent).isEqualTo(AccentTheme.FLARE)
    }

    @Test
    fun `a start screen Energie while Energie is off still wins over an invalid colour mode`() {
        assertThatThrownBy { world.display.save(TEST_USER, displayPatch(start = Patch.Value("ENERGY"), mode = Patch.Value("BLUE"))) }
            .isInstanceOf(EnergyOffException::class.java)
    }

    @Test
    fun `a start screen Energie while Energie is off is refused before any field check, and writes nothing`() {
        assertThatThrownBy { world.display.save(TEST_USER, displayPatch(large = Patch.Malformed, start = Patch.Value("ENERGY"))) }
            .isInstanceOf(EnergyOffException::class.java)
        assertThat(world.displayRepo.rows).isEmpty()
    }

    @Test
    fun `display fields are checked and a bad one changes nothing, an absent one keeps the stored value`() {
        energyOn()
        world.display.save(TEST_USER, displayPatch(large = Patch.Value(true), start = Patch.Value("ENERGY")))

        assertThatThrownBy { world.display.save(TEST_USER, displayPatch(large = Patch.Value(false), start = Patch.Value("NOPE"))) }
            .isInstanceOfSatisfying(InvalidDisplayException::class.java) { assertThat(it.field).isEqualTo("startScreen") }
        assertThatThrownBy { world.display.save(TEST_USER, displayPatch(large = Patch.Malformed)) }
            .isInstanceOfSatisfying(InvalidDisplayException::class.java) { assertThat(it.field).isEqualTo("largeText") }
        assertThatThrownBy { world.display.save(TEST_USER, displayPatch(start = Patch.Malformed)) }
            .isInstanceOfSatisfying(InvalidDisplayException::class.java) { assertThat(it.field).isEqualTo("startScreen") }
        assertThat(world.display.view(TEST_USER).largeText).describedAs("not half-written").isTrue()

        val keep = world.display.save(TEST_USER, displayPatch(large = Patch.Value(false)))
        assertThat(keep.largeText).isFalse()
        assertThat(keep.startScreen).describedAs("an absent startScreen is kept").isEqualTo(StartScreen.ENERGY)
        assertThat(world.display.save(TEST_USER, displayPatch(start = Patch.Value("TODAY"))).startScreen).isEqualTo(StartScreen.TODAY)
    }

    // ------------------------------------------------------------------------------------------------ the wipe

    @Test
    fun `the wipe turns Energie off and chosen, resets an Energie start screen, keeps large text and is idempotent`() {
        energyOn()
        world.energySettings.save(TEST_USER, EnergySettingsPatch(Patch.Value(true), Patch.Value(40)))
        world.display.save(TEST_USER, displayPatch(large = Patch.Value(true), start = Patch.Value("ENERGY")))
        val other = UserId(2)
        world.energySettingsRepo.acceptConsent(other, EnergyConsent.CURRENT_VERSION, t0)

        world.energyWipe.wipe(TEST_USER)

        assertThat(world.energyWipeRepo.wiped).containsExactly(TEST_USER)
        assertThat(world.energySettingsRepo.find(TEST_USER)).describedAs("consent, flag and threshold are gone").isNull()
        assertThat(world.energySettingsRepo.find(other)).describedAs("another user's rows stay").isNotNull()
        val row = world.functions.rows.getValue(TEST_USER)
        assertThat(row.active.energy).isFalse()
        assertThat(row.energyChosen).isTrue()
        assertThat(world.display.view(TEST_USER).storedStartScreen).isEqualTo(StartScreen.TODAY)
        assertThat(world.display.view(TEST_USER).largeText).describedAs("the large text is kept").isTrue()
        assertThat(functions.view(TEST_USER).energyConsent).isEqualTo(ConsentState.NONE)
        assertThatThrownBy { functions.set(TEST_USER, FunctionName.ENERGY, true) }.describedAs("Energie needs a fresh consent").isInstanceOf(EnergyConsentRequiredException::class.java)

        world.energyWipe.wipe(TEST_USER)
        assertThat(world.functions.rows.getValue(TEST_USER).active.energy).isFalse()
    }

    @Test
    fun `the wipe leaves a Vandaag start screen and the other switches as they were`() {
        energyOn()
        functions.set(TEST_USER, FunctionName.FOOD, true)
        world.display.save(TEST_USER, displayPatch(start = Patch.Value("TODAY")))
        val before = world.functions.rows.getValue(TEST_USER).active

        world.energyWipe.wipe(TEST_USER)

        assertThat(world.functions.rows.getValue(TEST_USER).active).isEqualTo(before.copy(energy = false))
        assertThat(world.displayRepo.find(TEST_USER)?.startScreen).isEqualTo(StartScreen.TODAY)
    }
}
