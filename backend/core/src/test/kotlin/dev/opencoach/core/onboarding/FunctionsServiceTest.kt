package dev.opencoach.core.onboarding

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.energy.AccentTheme
import dev.opencoach.core.energy.ColourMode
import dev.opencoach.core.energy.EnergyConsent
import dev.opencoach.core.energy.EnergyConsentRequiredException
import dev.opencoach.core.energy.StartScreen
import dev.opencoach.core.garmin.GarminConnectedException
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.profile.CoachProfile
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.random.Random

/** ADR 0033 sections 3.1, 3.2, 3.6 and ruling E16; invariant I3 (a switch never changes without a `set`). */
class FunctionsServiceTest {
    private val world = OnboardingWorld()
    private val service = world.functionsService

    private fun connected(foodDays: Int, foodKnown: Boolean = true, weighIns: Int, weightKnown: Boolean = true) {
        world.mode(GarminMode.CONNECTED)
        world.evidence(foodDays, foodKnown, weighIns, weightKnown)
    }

    // ------------------------------------------------------------------------------------------------ defaults (section 3.2)

    @Test
    fun `fix stores the evidence defaults for a connected user, at the thresholds 7 food days and 1 weigh-in`() {
        connected(foodDays = 7, weighIns = 1)
        assertThat(service.fix(TEST_USER)).isTrue()
        assertThat(world.functions.rows.getValue(TEST_USER).active).isEqualTo(ActiveFunctions(true, true, true))
        assertThat(world.functions.rows.getValue(TEST_USER).defaultsFrom).isEqualTo(DefaultsFrom.EVIDENCE)

        world.functions.rows.clear()
        connected(foodDays = 6, weighIns = 0)
        service.fix(TEST_USER)
        assertThat(world.functions.rows.getValue(TEST_USER).active).isEqualTo(ActiveFunctions(true, false, false))
    }

    @Test
    fun `fix stores Eten and Gewicht off, PLAIN, for pending and none whatever the evidence says`() {
        for (mode in listOf(GarminMode.PENDING, GarminMode.NONE)) {
            world.functions.rows.clear()
            world.mode(mode)
            world.evidence(foodDays = 28, foodKnown = true, weighIns = 40, weightKnown = true)

            service.fix(TEST_USER)

            val row = world.functions.rows.getValue(TEST_USER)
            assertThat(row.active).describedAs("$mode").isEqualTo(ActiveFunctions(true, false, false))
            assertThat(row.defaultsFrom).isEqualTo(DefaultsFrom.PLAIN)
        }
    }

    @Test
    fun `fix is once only, later evidence and a later key do not change the stored row`() {
        world.mode(GarminMode.PENDING)
        service.fix(TEST_USER)
        val first = world.functions.rows.getValue(TEST_USER)

        connected(foodDays = 28, weighIns = 40)

        assertThat(service.fix(TEST_USER)).isFalse()
        assertThat(world.functions.rows.getValue(TEST_USER)).isEqualTo(first)
        assertThat(service.active(TEST_USER)).isEqualTo(ActiveFunctions(true, false, false))
    }

    @Test
    fun `fixExisting stores everything on as EXISTING and leaves an existing row alone`() {
        assertThat(service.fixExisting(TEST_USER)).isTrue()
        assertThat(world.functions.rows.getValue(TEST_USER).active).isEqualTo(ActiveFunctions.ALL_ON)
        assertThat(world.functions.rows.getValue(TEST_USER).defaultsFrom).isEqualTo(DefaultsFrom.EXISTING)
        service.set(TEST_USER, FunctionName.FOOD, false)

        assertThat(service.fixExisting(TEST_USER)).isFalse()
        assertThat(world.functions.rows.getValue(TEST_USER).active.food).isFalse()
    }

    // ------------------------------------------------------------------------------------------------ set (E16)

    @Test
    fun `set fixes the defaults first, then changes only the named switch and marks it chosen`() {
        connected(foodDays = 10, weighIns = 2)

        service.set(TEST_USER, FunctionName.WEIGHT, false)

        val row = world.functions.rows.getValue(TEST_USER)
        assertThat(row.active).isEqualTo(ActiveFunctions(week = true, food = true, weight = false))
        assertThat(row.weightChosen).isTrue()
        assertThat(row.foodChosen).isFalse()
        assertThat(row.weekChosen).isFalse()
        assertThat(row.defaultsFrom).isEqualTo(DefaultsFrom.EVIDENCE)
        assertThat(row.fixedAt).isEqualTo(world.clock.instant())
    }

    @Test
    fun `set on an already fixed user does not fix again`() {
        world.mode(GarminMode.PENDING)
        service.fix(TEST_USER)
        connected(foodDays = 28, weighIns = 40)

        service.set(TEST_USER, FunctionName.WEEK, false)

        assertThat(world.functions.rows.getValue(TEST_USER).active).isEqualTo(ActiveFunctions(week = false, food = false, weight = false))
        assertThat(world.functions.rows.getValue(TEST_USER).defaultsFrom).isEqualTo(DefaultsFrom.PLAIN)
    }

    // ------------------------------------------------------------------------------------------------ the answer

    @Test
    fun `the Garmin answer is stored while no key is stored, and refused with GarminConnectedException once one is`() {
        world.mode(GarminMode.PENDING)
        service.setGarminAnswer(TEST_USER, GarminAnswer.NO)
        assertThat(world.onboardingRepo.find(TEST_USER)?.garminAnswer).isEqualTo(GarminAnswer.NO)

        world.mode(GarminMode.CONNECTED)
        assertThatThrownBy { service.setGarminAnswer(TEST_USER, GarminAnswer.YES) }.isInstanceOf(GarminConnectedException::class.java)
        assertThat(world.onboardingRepo.find(TEST_USER)?.garminAnswer).describedAs("unchanged").isEqualTo(GarminAnswer.NO)
    }

    // ------------------------------------------------------------------------------------------------ view and why (section 3.6)

    @Test
    fun `view of an unfixed user shows fixed false and the live defaults, and writes nothing`() {
        connected(foodDays = 19, weighIns = 0)

        val view = service.view(TEST_USER)

        assertThat(view.fixed).isFalse()
        assertThat(view.food).isEqualTo(FunctionState(true, Why(WhyCode.FOOD_DAYS, 19)))
        assertThat(view.weight).isEqualTo(FunctionState(false, Why(WhyCode.WEIGHT_NONE, null)))
        assertThat(world.functions.rows).isEmpty()
        assertThat(world.onboardingRepo.rows).isEmpty()
    }

    @Test
    fun `why of an off switch is WAITING until the evidence is known, then NONE, and FOUND once there is evidence`() {
        connected(foodDays = 0, foodKnown = false, weighIns = 0, weightKnown = false)
        service.fix(TEST_USER)
        assertThat(service.view(TEST_USER).food.why).isEqualTo(Why(WhyCode.WAITING, null))
        assertThat(service.view(TEST_USER).weight.why).isEqualTo(Why(WhyCode.WAITING, null))

        world.evidence(foodDays = 0, foodKnown = true, weighIns = 0, weightKnown = true)
        assertThat(service.view(TEST_USER).food.why).isEqualTo(Why(WhyCode.FOOD_NONE, null))
        assertThat(service.view(TEST_USER).weight.why).isEqualTo(Why(WhyCode.WEIGHT_NONE, null))

        world.evidence(foodDays = 12, foodKnown = true, weighIns = 3, weightKnown = true)
        val view = service.view(TEST_USER)
        assertThat(view.food).describedAs("evidence arrives later: only the reason changes").isEqualTo(FunctionState(false, Why(WhyCode.FOUND, 12)))
        assertThat(view.weight).isEqualTo(FunctionState(false, Why(WhyCode.FOUND, 3)))
    }

    @Test
    fun `why compares the days with the threshold before it looks at known`() {
        connected(foodDays = 0, foodKnown = false, weighIns = 0, weightKnown = false)
        service.fix(TEST_USER)

        world.evidence(foodDays = 7, foodKnown = false, weighIns = 1, weightKnown = false)

        assertThat(service.view(TEST_USER).food.why).isEqualTo(Why(WhyCode.FOUND, 7))
        assertThat(service.view(TEST_USER).weight.why).isEqualTo(Why(WhyCode.FOUND, 1))
        world.evidence(foodDays = 6, foodKnown = false, weighIns = 0, weightKnown = false)
        assertThat(service.view(TEST_USER).food.why).describedAs("6 is under the threshold of 7").isEqualTo(Why(WhyCode.WAITING, null))
    }

    @Test
    fun `why is null for a switch the person changed, and for Weekplan`() {
        connected(foodDays = 19, weighIns = 4)
        service.set(TEST_USER, FunctionName.FOOD, false)

        val view = service.view(TEST_USER)

        assertThat(view.food).isEqualTo(FunctionState(false, null))
        assertThat(view.weight.why).isEqualTo(Why(WhyCode.WEIGH_INS, 4))
        assertThat(view.week.why).isNull()
    }

    @Test
    fun `why is NO_KEY for pending, whatever the switch, and null for none`() {
        world.mode(GarminMode.PENDING)
        service.fix(TEST_USER)
        service.set(TEST_USER, FunctionName.FOOD, true)
        // the food switch was set by the person (chosen: no reason); weight is untouched and, with no key, says NO_KEY
        assertThat(service.view(TEST_USER).food.why).isNull()
        assertThat(service.view(TEST_USER).weight.why).isEqualTo(Why(WhyCode.NO_KEY, null))

        world.mode(GarminMode.NONE)
        assertThat(service.view(TEST_USER).weight.why).isNull()
        assertThat(service.view(TEST_USER).garmin).isEqualTo(GarminMode.NONE)
    }

    @Test
    fun `why of an EXISTING row that is on carries no reason, evidence or not`() {
        connected(foodDays = 20, weighIns = 5)
        service.fixExisting(TEST_USER)

        val view = service.view(TEST_USER)

        assertThat(view.food).isEqualTo(FunctionState(true, null))
        assertThat(view.weight).isEqualTo(FunctionState(true, null))
    }

    @Test
    fun `view counts the coach in onCount and composes the consent list from the switches and the mode`() {
        connected(foodDays = 0, weighIns = 0)
        world.profiles.rows[TEST_USER] = CoachProfile(enabled = true)
        service.fix(TEST_USER)
        service.set(TEST_USER, FunctionName.WEIGHT, true)

        val view = service.view(TEST_USER)

        assertThat(view.coachOn).isTrue()
        assertThat(view.onCount).describedAs("week, weight and the coach").isEqualTo(3)
        assertThat(view.coachOff).containsExactly(FunctionName.FOOD)
        assertThat(view.coachSends).doesNotContain(ConsentPart.RECIPES, ConsentPart.FOOD, ConsentPart.ESTIMATES).contains(ConsentPart.WEIGHT, ConsentPart.RECOVERY)
    }

    @Test
    fun `view carries the garmin answer from the onboarding row`() {
        world.mode(GarminMode.PENDING)
        assertThat(service.view(TEST_USER).garminAnswer).isNull()
        world.onboardingRepo.saveGarminAnswer(TEST_USER, GarminAnswer.YES, Instant.parse("2026-12-05T09:00:00Z"))

        assertThat(service.view(TEST_USER).garminAnswer).isEqualTo(GarminAnswer.YES)
    }

    // ------------------------------------------------------------------------------------------------ I3

    /**
     * Invariant I3: after any sequence of fix, set, finish, key changes and evidence changes, each stored switch equals its value after
     * the last `set` naming it, else its fixed default; what the server applies is the stored row (fixed) or the live defaults (not
     * fixed, E17) and a read never writes. The oracle (a table of mode x evidence) is written here, it does not call the code under test.
     */
    @Test
    fun `I3 a switch never changes without a set, over seeded sequences of moves and evidence changes`() {
        var setsAfterFix = 0
        var evidenceMovedPastAFixedDefault = 0
        var modeMovedAfterFix = 0
        var worldsFixedBySet = 0
        var worldsFixedByStep = 0
        var worldsFixedByFinish = 0
        var energyRefusals = 0
        var energySwitchedOn = 0
        var consentsAccepted = 0

        for (seed in 1..300) {
            val w = OnboardingWorld()
            val r = Random(seed)
            var consented = false
            // ADR 0034 E2 extension: display settings are not touched by any `set`; a set of one switch moves no other switch and deletes nothing.
            w.displayRepo.save(TEST_USER, true, StartScreen.ENERGY, ColourMode.DARK, AccentTheme.FLARE, Instant.parse("2026-12-05T09:00:00Z"))
            val displaySeeded = w.displayRepo.find(TEST_USER)
            var mode = GarminMode.PENDING
            var food = 0
            var weigh = 0
            var expected: ActiveFunctions? = null // the oracle: null = not fixed
            fun oracleDefaults() = ActiveFunctions(true, mode == GarminMode.CONNECTED && food >= 7, mode == GarminMode.CONNECTED && weigh >= 1)

            repeat(80) {
                when (r.nextInt(9)) {
                    0 -> {
                        mode = GarminMode.entries[r.nextInt(3)]
                        w.mode(mode)
                        if (expected != null) modeMovedAfterFix++
                    }
                    1, 2 -> {
                        food = r.nextInt(0, 29)
                        weigh = r.nextInt(0, 4)
                        w.evidence(food, r.nextBoolean(), weigh, r.nextBoolean())
                        if (expected != null && oracleDefaults() != expected) evidenceMovedPastAFixedDefault++
                    }
                    3, 4 -> {
                        val fn = FunctionName.entries[r.nextInt(FunctionName.entries.size)]
                        val on = r.nextBoolean()
                        if (fn == FunctionName.ENERGY && on && !consented) {
                            // Refused before anything is written: no row is fixed by it either.
                            energyRefusals++
                            assertThatThrownBy { w.functionsService.set(TEST_USER, fn, on) }.isInstanceOf(EnergyConsentRequiredException::class.java)
                        } else {
                            if (expected == null) {
                                expected = oracleDefaults()
                                worldsFixedBySet++
                            } else {
                                setsAfterFix++
                            }
                            if (fn == FunctionName.ENERGY && on) energySwitchedOn++
                            w.functionsService.set(TEST_USER, fn, on)
                            expected = when (fn) {
                                FunctionName.WEEK -> expected.copy(week = on)
                                FunctionName.FOOD -> expected.copy(food = on)
                                FunctionName.WEIGHT -> expected.copy(weight = on)
                                FunctionName.ENERGY -> expected.copy(energy = on)
                            }
                        }
                    }
                    8 -> {
                        w.energySettings.acceptConsent(TEST_USER, EnergyConsent.CURRENT_VERSION)
                        consented = true
                        consentsAccepted++
                    }
                    5 -> {
                        if (expected == null) {
                            expected = oracleDefaults()
                            worldsFixedByStep++
                        }
                        w.onboarding.saveStep(TEST_USER, OnboardingStep.FUNCTIONS)
                    }
                    6 -> {
                        if (expected == null) {
                            expected = oracleDefaults()
                            worldsFixedByFinish++
                        }
                        w.onboarding.finish(TEST_USER, CompletedVia.DONE)
                    }
                    else -> w.functionsService.view(TEST_USER) // a read
                }
                val row = w.functions.find(TEST_USER)
                val want = expected
                assertThat(w.displayRepo.find(TEST_USER)).describedAs("seed $seed: no set touches the display settings").isEqualTo(displaySeeded)
                assertThat(w.energySettingsRepo.find(TEST_USER)?.consentVersion).describedAs("seed $seed: no set touches the consent")
                    .isEqualTo(if (consented) EnergyConsent.CURRENT_VERSION else null)
                if (want == null) {
                    assertThat(row).describedAs("seed $seed: a read or an evidence change never fixes").isNull()
                    assertThat(w.reader.read(TEST_USER)).describedAs("seed $seed: unfixed reads the live defaults").isEqualTo(oracleDefaults())
                } else {
                    assertThat(row?.active).describedAs("seed $seed: stored switches").isEqualTo(want)
                    assertThat(w.reader.read(TEST_USER)).describedAs("seed $seed: applied switches").isEqualTo(want)
                    val view = w.functionsService.view(TEST_USER)
                    assertThat(listOf(view.week.on, view.food.on, view.weight.on, view.energy.on)).describedAs("seed $seed: shown switches")
                        .containsExactly(want.week, want.food, want.weight, want.energy)
                }
            }
        }

        // Non-vacuity: the sequences did exercise the moves that would break the invariant.
        assertThat(setsAfterFix).isGreaterThan(100)
        assertThat(evidenceMovedPastAFixedDefault).describedAs("evidence moved so the live default differs from the fixed row").isGreaterThan(100)
        assertThat(modeMovedAfterFix).isGreaterThan(100)
        assertThat(worldsFixedBySet).isGreaterThan(0)
        assertThat(worldsFixedByStep).isGreaterThan(0)
        assertThat(worldsFixedByFinish).isGreaterThan(0)
        assertThat(energyRefusals).describedAs("Energie ON was asked for without the consent").isGreaterThan(50)
        assertThat(energySwitchedOn).describedAs("Energie was switched on with the consent").isGreaterThan(50)
        assertThat(consentsAccepted).isGreaterThan(100)
    }
}
