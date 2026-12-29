package dev.opencoach.core.onboarding

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.port.FunctionsRepository
import dev.opencoach.core.shared.TransactionRunner
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/** ADR 0051 H1 to H5 and H7: the stored answer to "Hulp bij plannen", its one writer, and the `planning` key of the view. */
class PlanningFunctionsTest {
    // Friday 2027-01-08 12:00 UTC; the owner's setup was done long before.
    private val friday = Instant.parse("2027-01-08T12:00:00Z")
    private val world = OnboardingWorld(now = friday).also {
        it.mode(GarminMode.CONNECTED)
        it.onboardingRepo.rows[TEST_USER] = StoredOnboarding(OnboardingStep.COACH, null, Instant.parse("2026-12-01T10:00:00Z"), CompletedVia.DONE, Instant.parse("2026-12-01T10:00:00Z"))
    }
    private val service = world.functionsService

    private fun row() = checkNotNull(world.functions.rows[TEST_USER])

    @Test
    fun `everybody starts off and never answered, with no row written by a read`() {
        val view = service.view(TEST_USER).planning

        assertThat(view).isEqualTo(PlanningState(on = false, chosen = false, ask = true, nextOn = LocalDate.parse("2027-01-10")))
        assertThat(world.functions.rows).describedAs("a GET never writes (E15)").isEmpty()
        service.fix(TEST_USER)
        assertThat(row()).matches { !it.planningOn && it.planningChosenAt == null && it.planningAskedOn == null }
        service.fixExisting(UserId(9))
        assertThat(world.functions.rows.getValue(UserId(9))).describedAs("the bootstrap owner and the existing users too (H2)").matches { !it.planningOn && it.planningChosenAt == null }
    }

    @Test
    fun `setPlanning fixes the defaults, stores the answer and when, and renews the time for the same value`() {
        service.setPlanning(TEST_USER, true)
        assertThat(row()).matches { it.planningOn && it.planningChosenAt == friday }
        assertThat(service.view(TEST_USER).planning).matches { it.on && it.chosen && !it.ask }

        val later = Instant.parse("2027-01-08T15:00:00Z")
        val w2 = OnboardingWorld(now = later)
        w2.functions.rows[TEST_USER] = row()
        w2.functionsService.setPlanning(TEST_USER, true)
        assertThat(w2.functions.rows.getValue(TEST_USER).planningChosenAt).describedAs("the same value renews the time (H20 needs it)").isEqualTo(later)

        service.setPlanning(TEST_USER, false)
        assertThat(row()).matches { !it.planningOn && it.planningChosenAt == friday }
        assertThat(service.view(TEST_USER).planning).matches { !it.on && it.chosen }
    }

    @Test
    fun `a pause is shown while help is on, ends with weer sturen, and never beats a newer answer`() {
        val pausedAt = Instant.parse("2027-01-31T17:00:00Z")
        assertThat(service.pausePlanning(TEST_USER, friday, pausedAt)).describedAs("nobody without an answer").isFalse()
        service.setPlanning(TEST_USER, true)
        assertThat(service.view(TEST_USER).planning.paused).isFalse()
        assertThat(service.pausePlanning(TEST_USER, friday.minusSeconds(1), pausedAt)).describedAs("the job judged by an older answer").isFalse()
        assertThat(service.pausePlanning(TEST_USER, friday, pausedAt)).isTrue()
        assertThat(service.view(TEST_USER).planning).describedAs("the switch stays on").matches { it.on && it.paused }

        service.setPlanning(TEST_USER, false)
        assertThat(service.view(TEST_USER).planning).describedAs("off: nothing to resume").matches { !it.on && !it.paused }
        service.setPlanning(TEST_USER, true)
        assertThat(service.view(TEST_USER).planning).matches { it.on && !it.paused }
        assertThat(row().planningPausedAt).isNull()
    }

    @Test
    fun `yes while Weekplan is off turns Weekplan on and chosen, no changes nothing else`() {
        service.set(TEST_USER, FunctionName.WEEK, false)
        service.set(TEST_USER, FunctionName.FOOD, true)
        val before = row()
        assertThat(before.active.week).isFalse()

        service.setPlanning(TEST_USER, true)

        assertThat(row().active.week).isTrue()
        assertThat(row().weekChosen).isTrue()
        assertThat(row().active.copy(week = false)).describedAs("nothing else flips").isEqualTo(before.active)

        service.set(TEST_USER, FunctionName.WEEK, false)
        val weekOff = row()
        service.setPlanning(TEST_USER, false)
        assertThat(row().active).describedAs("no leaves the switches alone").isEqualTo(weekOff.active)
        assertThat(row().weekChosen).isEqualTo(weekOff.weekChosen)
    }

    @Test
    fun `the answer and the turning on of Weekplan are written in one transaction`() {
        val inside = mutableListOf<String>()
        var depth = 0
        val tx = object : TransactionRunner {
            override fun <T> run(block: () -> T): T { depth++; try { return block() } finally { depth-- } }
        }
        val spy = object : FunctionsRepository by world.functions {
            override fun set(userId: UserId, function: FunctionName, on: Boolean, at: Instant): Boolean {
                if (depth > 0) inside += "set"
                return world.functions.set(userId, function, on, at)
            }
            override fun setPlanning(userId: UserId, on: Boolean, at: Instant): Boolean {
                if (depth > 0) inside += "setPlanning"
                return world.functions.setPlanning(userId, on, at)
            }
        }
        val s = FunctionsService(spy, world.onboardingRepo, world.modes, world.profiles, world.energySettingsRepo, world.defaults, tx, world.clock, world.zone, false)
        s.set(TEST_USER, FunctionName.WEEK, false)
        inside.clear()

        s.setPlanning(TEST_USER, true)

        assertThat(inside).containsExactly("set", "setPlanning")
    }

    @Test
    fun `help is on only for a yes with Weekplan on, and Weekplan off hides it without losing it`() {
        service.setPlanning(TEST_USER, true)
        assertThat(PlanningHelp.isOn(row())).isTrue()

        service.set(TEST_USER, FunctionName.WEEK, false)
        assertThat(PlanningHelp.isOn(row())).describedAs("Weekplan off: not on").isFalse()
        assertThat(service.view(TEST_USER).planning).describedAs("the stored answer stays and is shown as stored (H5)").matches { it.on && it.chosen }
        assertThat(row().planningOn).isTrue()

        service.set(TEST_USER, FunctionName.WEEK, true)
        assertThat(PlanningHelp.isOn(row())).describedAs("Weekplan on again: on as it was").isTrue()
        assertThat(PlanningHelp.isOn(null)).describedAs("no row").isFalse()
        assertThat(PlanningHelp.isOn(row().copy(planningOn = false))).isFalse()
        assertThat(PlanningHelp.isOn(row().copy(planningChosenAt = null))).describedAs("never answered").isFalse()
        assertThat(PlanningHelp.isOn(StoredFunctions(ActiveFunctions.ALL_ON, false, false, false, DefaultsFrom.EXISTING, friday, friday))).describedAs("an all-on row never turns help on (H3)").isFalse()
    }

    @Test
    fun `help is no function in the counts, the coach list or the model's view`() {
        val before = service.view(TEST_USER)
        val activeBefore = world.reader.read(TEST_USER)
        service.setPlanning(TEST_USER, true)
        val after = service.view(TEST_USER)

        assertThat(after.onCount).isEqualTo(before.onCount)
        assertThat(after.onCountAll).isEqualTo(before.onCountAll)
        assertThat(after.coachSends).isEqualTo(before.coachSends)
        assertThat(after.coachOff).isEqualTo(before.coachOff)
        assertThat(world.reader.read(TEST_USER)).describedAs("what the server applies and tells the model").isEqualTo(activeBefore)
        assertThat(FunctionName.entries.map { it.name }).describedAs("no fifth function").containsExactly("WEEK", "FOOD", "WEIGHT", "ENERGY")
        assertThat(ActiveFunctions.ALL_ON.isOn(FunctionName.WEEK)).isTrue()
    }

    @Test
    fun `the question is read live and goes with an answer, with Weekplan off and in demo mode`() {
        assertThat(service.view(TEST_USER).planning.ask).isTrue()
        service.set(TEST_USER, FunctionName.WEEK, false)
        assertThat(service.view(TEST_USER).planning.ask).describedAs("Weekplan off").isFalse()
        service.set(TEST_USER, FunctionName.WEEK, true)
        assertThat(service.view(TEST_USER).planning.ask).isTrue()
        service.setPlanning(TEST_USER, false)
        assertThat(service.view(TEST_USER).planning.ask).describedAs("answered no").isFalse()

        val demo = OnboardingWorld(now = friday, demo = true).also {
            it.mode(GarminMode.CONNECTED)
            it.onboardingRepo.rows[TEST_USER] = world.onboardingRepo.rows.getValue(TEST_USER)
        }
        assertThat(demo.functionsService.view(TEST_USER).planning.ask).describedAs("demo mode").isFalse()
    }

    @Test
    fun `a report of the Friday is stored once, for the same weekend it keeps the question, and later it ends it`() {
        service.reportAsked(TEST_USER, LocalDate.parse("2027-01-08"))
        assertThat(row().planningAskedOn).isEqualTo(LocalDate.parse("2027-01-08"))
        assertThat(service.view(TEST_USER).planning.ask).describedAs("same weekend: still shown").isTrue()

        service.reportAsked(TEST_USER, LocalDate.parse("2027-01-01"))
        assertThat(row().planningAskedOn).describedAs("the first report wins").isEqualTo(LocalDate.parse("2027-01-08"))

        val monday = OnboardingWorld(now = Instant.parse("2027-01-11T09:00:00Z")).also { it.functions.rows[TEST_USER] = row() }
        monday.onboardingRepo.rows[TEST_USER] = world.onboardingRepo.rows.getValue(TEST_USER)
        assertThat(monday.functionsService.view(TEST_USER).planning.ask).isFalse()
        val nextFriday = OnboardingWorld(now = Instant.parse("2027-01-15T09:00:00Z")).also { it.functions.rows[TEST_USER] = row() }
        nextFriday.onboardingRepo.rows[TEST_USER] = world.onboardingRepo.rows.getValue(TEST_USER)
        assertThat(nextFriday.functionsService.view(TEST_USER).planning.ask).describedAs("never in a second weekend").isFalse()
    }

    @Test
    fun `a report that changes nothing makes no user_functions row either, for a future Friday or an unfinished setup`() {
        service.reportAsked(TEST_USER, LocalDate.parse("2027-01-15"))
        assertThat(world.functions.rows).describedAs("a future Friday, no row before").isEmpty()

        val unfinished = OnboardingWorld(now = friday).also { it.mode(GarminMode.CONNECTED) }
        unfinished.functionsService.reportAsked(TEST_USER, LocalDate.parse("2027-01-08"))
        assertThat(unfinished.functions.rows).describedAs("no onboarding row at all").isEmpty()
        unfinished.onboardingRepo.rows[TEST_USER] = StoredOnboarding(OnboardingStep.COACH, null, null, null, Instant.parse("2026-12-01T10:00:00Z"))
        unfinished.functionsService.reportAsked(TEST_USER, LocalDate.parse("2027-01-08"))
        assertThat(unfinished.functions.rows).describedAs("setup not completed").isEmpty()
    }

    @Test
    fun `a report for a future Friday, after an answer, or a second one changes nothing`() {
        service.reportAsked(TEST_USER, LocalDate.parse("2027-01-15"))
        assertThat(world.functions.rows[TEST_USER]?.planningAskedOn).describedAs("a future Friday").isNull()

        service.setPlanning(TEST_USER, true)
        service.reportAsked(TEST_USER, LocalDate.parse("2027-01-08"))
        assertThat(row().planningAskedOn).describedAs("after an answer").isNull()
    }

    @Test
    fun `an answer on a second device ends the question and the last answer wins`() {
        service.reportAsked(TEST_USER, LocalDate.parse("2027-01-08")) // device one reported
        service.setPlanning(TEST_USER, true) // device two answered yes
        assertThat(service.view(TEST_USER).planning).matches { it.on && it.chosen && !it.ask }
        service.setPlanning(TEST_USER, false) // device one answered no a moment later
        assertThat(service.view(TEST_USER).planning).matches { !it.on && it.chosen && !it.ask }
    }
}
