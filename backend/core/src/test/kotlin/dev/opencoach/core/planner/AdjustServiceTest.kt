package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.bodycoach.OpenSpot
import dev.opencoach.core.bodycoach.SuggestionMode
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FakeLanguageModels
import dev.opencoach.core.shared.ModelException
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.BusyInterval
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0021 sections 4.2 and 4.3: triggers T1-T4, one OPEN proposal per item, EXPIRED, accept and keep. */
class AdjustServiceTest {

    private val monday = day(0)

    /** A world on Monday 08:00 with an accepted plan holding [workouts]. */
    private fun world(vararg workouts: PlanWorkout, model: FakeLanguageModel? = null, enabled: Boolean = false): PlannerWorld {
        val w = PlannerWorld(model = model ?: FakeLanguageModel { _, _ -> error("no model call expected") })
        w.clock.now = instantAt(monday, "08:00")
        w.sig.current = signals(today = monday)
        if (enabled) w.enable()
        val id = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, id, content(*workouts), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)
        return w
    }

    private fun items(w: PlannerWorld) = w.plans.workouts(TEST_USER, w.plans.plansOfWeek(TEST_USER, WEEK).single { it.status == PlanStatus.ACCEPTED }.id)

    private fun open(w: PlannerWorld) = w.plans.plansOfWeek(TEST_USER, WEEK).single { it.status == PlanStatus.ACCEPTED }.let { w.plans.proposals(TEST_USER, it.id, ProposalStatus.OPEN) }

    @Test
    fun `T1 today's workout above today's call gets a proposal to lower it, the words say why`() {
        val w = world(workout(monday, intensity = Intensity.HARD, start = "18:00"))
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)

        assertThat(w.adjust.evaluate(TEST_USER)).isEqualTo(1)

        val p = open(w).single()
        assertThat(p).matches { it.trigger == ProposalTrigger.T1 && it.source == PlanSource.FALLBACK && it.change == ProposalChange(intensity = Intensity.EASY) }
        assertThat(p.why).isEqualTo("Je advies vandaag is rustiger dan wat er gepland stond.")
        assertThat(items(w).single().intensity).isEqualTo(Intensity.HARD) // never applied without the user
    }

    @Test
    fun `T1 with a rest call proposes a rest day`() {
        val w = world(workout(monday))
        w.sig.current = signals(today = monday, callLevel = CallLevel.REST)
        w.adjust.evaluate(TEST_USER)
        assertThat(open(w).single().change).isEqualTo(ProposalChange(rest = true))
    }

    @Test
    fun `T2 a workout that now overlaps an appointment today or tomorrow gets a proposal to move it`() {
        val w = world(workout(monday, start = "18:00"), workout(day(1), start = "07:00"))
        w.calendar.intervals += BusyInterval(instantAt(monday, "17:30"), instantAt(monday, "19:00"), false)
        w.calendar.intervals += BusyInterval(instantAt(day(1), "07:00"), instantAt(day(1), "08:00"), false)

        assertThat(w.adjust.evaluate(TEST_USER)).isEqualTo(2)

        val byDate = open(w).associateBy { p -> items(w).first { it.id == p.workoutId }.date }
        assertThat(byDate.getValue(monday)).matches { it.trigger == ProposalTrigger.T2 && it.change.start == LocalTime.of(19, 30) && it.why == "Er staat nu iets in je agenda op dit tijdstip." }
        assertThat(byDate.getValue(day(1)).change.start).isNotNull().isNotEqualTo(LocalTime.of(7, 0))
    }

    @Test
    fun `T2 does not look beyond tomorrow`() {
        val w = world(workout(day(2), start = "18:00"))
        w.calendar.intervals += BusyInterval(instantAt(day(2), "17:30"), instantAt(day(2), "19:00"), false)
        assertThat(w.adjust.evaluate(TEST_USER)).isZero()
    }

    @Test
    fun `T3 a low check-in energy today and a NORMAL or HARD workout`() {
        val w = world(workout(monday, intensity = Intensity.HARD), workout(day(1), intensity = Intensity.NORMAL))
        w.sig.current = signals(today = monday, energyToday = 2)
        w.adjust.evaluate(TEST_USER)
        val p = open(w).single()
        assertThat(p).matches { it.trigger == ProposalTrigger.T3 && it.change == ProposalChange(intensity = Intensity.EASY) }

        val easy = world(workout(monday, intensity = Intensity.EASY))
        easy.sig.current = signals(today = monday, energyToday = 1)
        assertThat(easy.adjust.evaluate(TEST_USER)).isZero()
        val mid = world(workout(monday, intensity = Intensity.NORMAL))
        mid.sig.current = signals(today = monday, energyToday = 3)
        assertThat(mid.adjust.evaluate(TEST_USER)).isZero()
    }

    @Test
    fun `T4 an open REST or GENTLE spot that conflicts with the workout`() {
        val w = world(workout(day(1), intensity = Intensity.NORMAL))
        w.sig.current = signals(today = monday, spots = listOf(OpenSpot("knee-left", BodyKind.PAIN, BodySeverity.MODERATE, SuggestionMode.REST)))
        w.adjust.evaluate(TEST_USER)
        assertThat(open(w).single()).matches { it.trigger == ProposalTrigger.T4 && it.change == ProposalChange(intensity = Intensity.EASY) }

        val stretch = world(workout(day(1), intensity = Intensity.NORMAL))
        stretch.sig.current = signals(today = monday, spots = listOf(OpenSpot("neck", BodyKind.STIFF, BodySeverity.MILD, SuggestionMode.STRETCH)))
        assertThat(stretch.adjust.evaluate(TEST_USER)).isZero()
    }

    @Test
    fun `at most one OPEN proposal per item, however often it is evaluated`() {
        val w = world(workout(monday, intensity = Intensity.HARD))
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY, energyToday = 1)
        assertThat(w.adjust.evaluate(TEST_USER)).isEqualTo(1)
        assertThat(w.adjust.evaluate(TEST_USER)).isZero()
        assertThat(open(w)).hasSize(1)
    }

    @Test
    fun `a trigger that no longer holds marks its OPEN proposal EXPIRED`() {
        val w = world(workout(monday, intensity = Intensity.HARD))
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)
        w.adjust.evaluate(TEST_USER)
        val id = open(w).single().id

        w.sig.current = signals(today = monday, callLevel = CallLevel.GO)
        w.adjust.evaluate(TEST_USER)

        assertThat(w.plans.proposal(TEST_USER, id)?.status).isEqualTo(ProposalStatus.EXPIRED)
        assertThat(open(w)).isEmpty()
    }

    @Test
    fun `a workout that is already over, done or skipped gets no proposal`() {
        val w = world(workout(monday, start = "06:30", minutes = 45), workout(monday, PlannedKind.WALK, start = "18:00", intensity = Intensity.HARD, status = WorkoutStatus.DONE))
        w.sig.current = signals(today = monday, callLevel = CallLevel.REST)
        assertThat(w.adjust.evaluate(TEST_USER)).isZero()
    }

    @Test
    fun `a dismissed proposal is not made again on the day it was dismissed`() {
        val w = world(workout(monday, intensity = Intensity.HARD))
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)
        w.adjust.evaluate(TEST_USER)
        w.proposalService.dismiss(TEST_USER, open(w).single().id)
        assertThat(w.adjust.evaluate(TEST_USER)).isZero()
        assertThat(open(w)).isEmpty()
    }

    @Test
    fun `keeping the plan also silences the other triggers of that item for the rest of the day`() {
        val w = world(workout(monday, intensity = Intensity.HARD))
        w.sig.current = signals(today = monday, callLevel = CallLevel.NORMAL, energyToday = 2) // T1 and T3 both hold
        w.adjust.evaluate(TEST_USER)
        val first = open(w).single()
        assertThat(first.trigger).isEqualTo(ProposalTrigger.T1)
        w.proposalService.dismiss(TEST_USER, first.id)

        assertThat(w.adjust.evaluate(TEST_USER)).isZero()
        assertThat(open(w)).isEmpty()
    }

    @Test
    fun `accepting applies the change and MOVED when the time changed, a closed proposal cannot be accepted`() {
        val w = world(workout(monday, intensity = Intensity.NORMAL, start = "18:00"))
        w.calendar.intervals += BusyInterval(instantAt(monday, "17:30"), instantAt(monday, "19:00"), false)
        w.adjust.evaluate(TEST_USER)
        val p = open(w).single()

        assertThat(w.proposalService.accept(TEST_USER, p.id)).isEqualTo(WEEK)

        assertThat(items(w).single()).matches { it.status == WorkoutStatus.MOVED && it.start == LocalTime.of(19, 30) && it.intensity == Intensity.NORMAL }
        assertThat(w.plans.proposal(TEST_USER, p.id)?.status).isEqualTo(ProposalStatus.ACCEPTED)
        assertThatThrownBy { w.proposalService.accept(TEST_USER, p.id) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_CLOSED }
        assertThatThrownBy { w.proposalService.accept(TEST_USER, 31337) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_NOT_FOUND }
        assertThatThrownBy { w.proposalService.dismiss(TEST_USER, 31337) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_NOT_FOUND }
    }

    @Test
    fun `accepting a rest proposal makes the workout a rest day`() {
        val w = world(workout(monday, intensity = Intensity.NORMAL))
        w.sig.current = signals(today = monday, callLevel = CallLevel.REST)
        w.adjust.evaluate(TEST_USER)
        w.proposalService.accept(TEST_USER, open(w).single().id)
        assertThat(items(w).single().intensity).isEqualTo(Intensity.REST)
    }

    // ------------------------------------------------------------------------------------------- with a model

    private fun reply(json: String) = ModelReply(json, emptyList(), ModelStop.END)

    @Test
    fun `with the coach on and a model, the proposal comes from the model when it passes the guardrails`() {
        val model = FakeLanguageModel { _, _ -> reply("""{"intensity":"EASY","kind":"WALK","start":null,"minutes":30,"rest":false,"why":"Rustig wandelen past nu beter."}""") }
        val w = world(workout(monday, intensity = Intensity.HARD), model = model, enabled = true)
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)

        w.adjust.evaluate(TEST_USER)

        assertThat(model.requests.single().purpose).isEqualTo(ModelPurpose.ADJUST)
        assertThat(open(w).single()).matches {
            it.source == PlanSource.MODEL && it.why == "Rustig wandelen past nu beter." &&
                it.change == ProposalChange(intensity = Intensity.EASY, kind = PlannedKind.WALK, minutes = 30)
        }
    }

    @Test
    fun `a model proposal that breaks a guardrail, is unparseable or fails falls back to the deterministic fix`() {
        val broken = listOf<(Int) -> ModelReply>(
            { reply("""{"intensity":"HARD","kind":null,"start":null,"minutes":null,"rest":false,"why":"gewoon doen"}""") }, // still above the call
            { reply("this is not json") },
            { throw ModelException.Unavailable("down") },
            { reply("""{"intensity":"EASY","kind":null,"start":null,"minutes":5,"rest":false,"why":"x"}""") }, // G9: 5 minutes
        )
        for (script in broken) {
            val w = world(workout(monday, intensity = Intensity.HARD), model = FakeLanguageModel { _, n -> script(n) }, enabled = true)
            w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)
            w.adjust.evaluate(TEST_USER)
            assertThat(open(w).single()).matches { it.source == PlanSource.FALLBACK && it.change == ProposalChange(intensity = Intensity.EASY) }
        }
    }

    @Test
    fun `without the opt-in the model is never asked`() {
        val model = FakeLanguageModel { _, _ -> error("the model must not be called") }
        val w = world(workout(monday, intensity = Intensity.HARD), model = model, enabled = false)
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)
        w.models = FakeLanguageModels(model)
        w.adjust.evaluate(TEST_USER)
        assertThat(model.requests).isEmpty()
        assertThat(open(w)).hasSize(1)
    }

    @Test
    fun `an evaluation that breaks inside never throws`() {
        val w = world(workout(monday, intensity = Intensity.HARD))
        val failing = AdjustService(w.plans, w.profiles, w.contexts, { error("boom") }, w.models, w.clock, ZONE)
        assertThat(failing.evaluate(TEST_USER)).isZero()
    }

    @Test
    fun `evaluating a week without an accepted plan does nothing`() {
        val w = PlannerWorld()
        w.clock.now = instantAt(LocalDate.parse("2026-12-01"), "08:00")
        assertThat(w.adjust.evaluate(TEST_USER)).isZero()
    }
}
