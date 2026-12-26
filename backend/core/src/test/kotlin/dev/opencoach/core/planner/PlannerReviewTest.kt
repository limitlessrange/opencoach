package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.bodycoach.OpenSpot
import dev.opencoach.core.bodycoach.SuggestionMode
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.FallbackReason
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.BusyInterval
import dev.opencoach.core.planner.port.WeekPlanRepository
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime

/** The A3 review (ADR 0021 R24): whole-week validation of proposals, G8 placement, review rulings on the lifecycle and on untrusted model text. */
class PlannerReviewTest {

    private val monday = day(0)

    private fun reply(json: String) = ModelReply(json, emptyList(), ModelStop.END)

    private fun change(intensity: String? = null, start: String? = null, minutes: Int? = null, why: String = "Past beter.") = reply(
        """{"intensity":${intensity?.let { "\"$it\"" }},"kind":null,"start":${start?.let { "\"$it\"" }},"minutes":$minutes,"rest":false,"why":"$why"}""",
    )

    /** Monday 08:00, accepted plan [items], an enabled coach whose model answers [answer]. */
    private fun world(vararg items: PlanWorkout, answer: ModelReply? = null, at: String = "08:00", planWeek: java.time.LocalDate = WEEK): Pair<PlannerWorld, FakeLanguageModel> {
        val model = FakeLanguageModel { _, _ -> answer ?: error("no model call expected") }
        val w = PlannerWorld(clock = clockAt(monday, at), model = model)
        w.sig.current = signals(today = monday, callLevel = CallLevel.GO)
        if (answer != null) w.enable()
        val id = w.plans.createGenerating(TEST_USER, planWeek, w.clock.now)!!
        w.plans.complete(TEST_USER, id, content(*items), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)
        return w to model
    }

    private fun open(w: PlannerWorld, week: java.time.LocalDate = WEEK) =
        w.plans.plansOfWeek(TEST_USER, week).single { it.status == PlanStatus.ACCEPTED }.let { w.plans.proposals(TEST_USER, it.id, ProposalStatus.OPEN) }

    private fun clash(w: PlannerWorld, date: java.time.LocalDate = monday) {
        w.calendar.intervals += BusyInterval(instantAt(date, "17:30"), instantAt(date, "19:00"), false)
    }

    // ------------------------------------------------------------------------------------------------ M1

    @Test
    fun `a model proposal that raises a workout to HARD next to a HARD day is refused, the deterministic fix is used`() {
        val (w, model) = world(
            workout(monday, intensity = Intensity.NORMAL), workout(day(1), intensity = Intensity.HARD), answer = change(intensity = "HARD", start = "19:30"),
        )
        clash(w)

        w.adjust.evaluate(TEST_USER)

        assertThat(model.requests).hasSize(1)
        assertThat(open(w).single()).matches { it.source == PlanSource.FALLBACK && it.change == ProposalChange(start = LocalTime.of(19, 30)) }
    }

    @Test
    fun `the same proposal without the raise is accepted from the model`() {
        val (w, _) = world(workout(monday, intensity = Intensity.NORMAL), workout(day(1), intensity = Intensity.HARD), answer = change(start = "19:30"))
        clash(w)
        w.adjust.evaluate(TEST_USER)
        assertThat(open(w).single()).matches { it.source == PlanSource.MODEL && it.change.start == LocalTime.of(19, 30) }
    }

    @Test
    fun `a proposal may not make a free day's short MOBILITY session long, G6 is checked over the whole week`() {
        val items = listOf(workout(monday, PlannedKind.MOBILITY, Intensity.EASY, minutes = 20, start = "18:00")) +
            (1..6).map { workout(day(it), PlannedKind.RUN, Intensity.NORMAL) }
        val (w, _) = world(*items.toTypedArray(), answer = change(start = "19:30", minutes = 60))
        w.sig.current = signals(today = monday, callLevel = CallLevel.GO)
        clash(w)

        w.adjust.evaluate(TEST_USER)

        assertThat(open(w).single()).matches { it.source == PlanSource.FALLBACK && it.change.minutes == null }
    }

    @Test
    fun `a proposal whose reason talks about weights is refused (G4 on the text of the proposal)`() {
        val (w, _) = world(workout(monday), answer = change(start = "19:30", why = "Voeg 5 kg toe aan je set."))
        clash(w)
        w.adjust.evaluate(TEST_USER)
        assertThat(open(w).single().source).isEqualTo(PlanSource.FALLBACK)
    }

    // ------------------------------------------------------------------------------------------------ S2-S4

    @Test
    fun `a MOVED item is watched like a PLANNED one`() {
        val (w, _) = world(workout(monday, intensity = Intensity.HARD, status = WorkoutStatus.MOVED))
        w.sig.current = signals(today = monday, callLevel = CallLevel.REST)
        assertThat(w.adjust.evaluate(TEST_USER)).isEqualTo(1)
        assertThat(open(w).single().change).isEqualTo(ProposalChange(rest = true))
    }

    @Test
    fun `on a Sunday tomorrow's item of next week is judged with next week's calendar and context`() {
        val sunday = day(-1)
        val model = FakeLanguageModel { _, _ -> change(start = "19:30") }
        val w = PlannerWorld(clock = clockAt(sunday, "08:00"), model = model).apply { enable() }
        w.sig.current = signals(today = sunday, callLevel = CallLevel.GO)
        val id = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, id, content(workout(monday, intensity = Intensity.NORMAL)), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)
        clash(w, monday)

        w.adjust.evaluate(TEST_USER)

        assertThat(open(w).single()).matches { it.source == PlanSource.MODEL && it.change.start == LocalTime.of(19, 30) }
        assertThat((model.requests.single().messages.single() as dev.opencoach.core.shared.ModelMessage.User).text).contains("2026-W49")
    }

    @Test
    fun `keeping the plan blocks the item only on the day it was dismissed`() {
        val (w, _) = world(workout(day(1), intensity = Intensity.NORMAL))
        w.sig.current = signals(today = monday, spots = listOf(OpenSpot("knee-left", BodyKind.PAIN, BodySeverity.MODERATE, SuggestionMode.REST)))
        w.adjust.evaluate(TEST_USER)
        w.proposalService.dismiss(TEST_USER, open(w).single().id)
        assertThat(w.adjust.evaluate(TEST_USER)).describedAs("same day").isZero()

        w.clock.now = instantAt(day(1), "08:00") // the next day the item is today's, the spot is still there
        w.sig.current = signals(today = day(1), spots = w.sig.current.spots)
        assertThat(w.adjust.evaluate(TEST_USER)).describedAs("another day").isEqualTo(1)
    }

    // ------------------------------------------------------------------------------------------------ S6

    @Test
    fun `proposals of a plan that is replaced or discarded are EXPIRED and cannot be accepted`() {
        val (w, _) = world(workout(monday, intensity = Intensity.HARD))
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)
        w.adjust.evaluate(TEST_USER)
        val proposal = open(w).single()

        // A new plan for the week replaces the accepted one.
        val next = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, next, content(workout(day(2))), w.clock.now)
        w.plans.accept(TEST_USER, next, w.clock.now)

        assertThat(w.plans.proposal(TEST_USER, proposal.id)?.status).isEqualTo(ProposalStatus.EXPIRED)
        assertThatThrownBy { w.proposalService.accept(TEST_USER, proposal.id) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_CLOSED }
    }

    @Test
    fun `a proposal of an archived plan that is still OPEN cannot change that plan's workout`() {
        val (w, _) = world(workout(monday, intensity = Intensity.HARD))
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)
        w.adjust.evaluate(TEST_USER)
        val proposal = open(w).single()
        val oldPlan = w.plans.plansOfWeek(TEST_USER, WEEK).single()
        // An older adapter state: the plan was archived without expiring its proposals.
        val stale = object : WeekPlanRepository by w.plans {
            override fun plan(userId: UserId, id: Long) = w.plans.plan(userId, id)?.copy(status = PlanStatus.ARCHIVED)
        }

        assertThatThrownBy { ProposalService(stale, w.profiles, w.contexts, w.sig, w.clock, ZONE).accept(TEST_USER, proposal.id) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_CLOSED }
        assertThat(w.plans.workouts(TEST_USER, oldPlan.id).single().intensity).isEqualTo(Intensity.HARD)
    }

    @Test
    fun `discarding a plan expires its OPEN proposals`() {
        val (w, _) = world(workout(monday, intensity = Intensity.HARD))
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)
        w.adjust.evaluate(TEST_USER)
        val id = open(w).single().id
        w.planner.discard(TEST_USER, w.plans.plansOfWeek(TEST_USER, WEEK).single().id)
        assertThat(w.plans.proposal(TEST_USER, id)?.status).isEqualTo(ProposalStatus.EXPIRED)
    }

    // ------------------------------------------------------------------------------------------------ S1

    @Test
    fun `a plan whose generation started long ago and never finished becomes FAILED and no longer blocks a new draft`() {
        val w = PlannerWorld(model = FakeLanguageModel { _, _ -> error("no model") })
        val stuck = w.planner.startDraft(TEST_USER, WEEK, null)
        w.plans.markStarted(TEST_USER, stuck, w.clock.now)

        w.clock.now = w.clock.now.plus(Duration.ofMinutes(6)) // under 3 x 90 s + 2 min
        assertThatThrownBy { w.planner.startDraft(TEST_USER, WEEK, null) }.matches { (it as PlannerException).error == PlannerError.DRAFT_EXISTS }
        assertThat(w.plans.plan(TEST_USER, stuck)?.status).isEqualTo(PlanStatus.GENERATING)

        w.clock.now = w.clock.now.plus(Duration.ofMinutes(1))
        val next = w.planner.startDraft(TEST_USER, WEEK, null)
        assertThat(next).isNotEqualTo(stuck)
        // It was marked FAILED first, and the new draft then discards a FAILED plan of the week.
        assertThat(w.plans.plan(TEST_USER, stuck)?.status).isEqualTo(PlanStatus.DISCARDED)
    }

    @Test
    fun `reading the week marks a started and stale GENERATING plan FAILED, a queued one that never started is left`() {
        val w = PlannerWorld(model = FakeLanguageModel { _, _ -> error("no model") })
        val id = w.planner.startDraft(TEST_USER, WEEK, null)
        w.clock.now = w.clock.now.plus(Duration.ofMinutes(30)) // queued behind other coach work for half an hour
        assertThat(w.view.week(TEST_USER, WEEK).draft?.status).describedAs("not started: still waiting").isEqualTo(PlanStatus.GENERATING)

        w.plans.markStarted(TEST_USER, id, w.clock.now)
        w.clock.now = w.clock.now.plus(Duration.ofMinutes(5))
        assertThat(w.view.week(TEST_USER, WEEK).draft?.status).describedAs("started 5 min ago: the model may still answer").isEqualTo(PlanStatus.GENERATING)
        w.clock.now = w.clock.now.plus(Duration.ofMinutes(2))
        assertThat(w.view.week(TEST_USER, WEEK).draft?.status).isEqualTo(PlanStatus.FAILED)
    }

    @Test
    fun `a task that was queued for a plan that startup failed does not call the model and does not touch a fresh draft`() {
        val model = FakeLanguageModel { _, _ -> error("the model must not be called for the old plan") }
        val w = PlannerWorld(model = model).apply { enable() }
        val old = w.planner.startDraft(TEST_USER, WEEK, null)
        val bootedAt = w.clock.now
        w.clock.now = w.clock.now.plusSeconds(5)
        w.plans.failUnfinished(TEST_USER, bootedAt.plusSeconds(1), w.clock.now) // startup, for what existed at boot
        val fresh = w.planner.startDraft(TEST_USER, WEEK, null) // the user asks again after startup
        assertThat(w.plans.failUnfinished(TEST_USER, bootedAt.plusSeconds(1), w.clock.now)).describedAs("the late startup task skips the new plan").isZero()

        w.planner.generate(TEST_USER, old) // the queued task of the old plan finally runs

        assertThat(model.requests).isEmpty()
        assertThat(w.plans.plan(TEST_USER, old)?.status).isEqualTo(PlanStatus.DISCARDED) // the new draft discarded the FAILED one
        assertThat(w.plans.plan(TEST_USER, fresh)?.status).isEqualTo(PlanStatus.GENERATING)
    }

    @Test
    fun `a sync that finds its plan discarded stops, and the cleanup deletes what was created before that`() {
        val w = PlannerWorld(model = FakeLanguageModel { _, _ -> error("no model") })
        val id = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        val meals = listOf(day(1), day(2), day(3)).map { PlanMeal(date = it, slot = dev.opencoach.core.plan.MealSlot.DINNER, recipeId = "r-soup", recipeName = "Soep", kcalPerServing = null, servings = 2) }
        w.plans.complete(TEST_USER, id, content(workout(day(1)), meals = meals), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)
        w.writer.afterCreate = { n -> if (n == 1) w.plans.discard(TEST_USER, id, w.clock.now) } // the user discards while we write

        w.planner.syncMeals(TEST_USER, id)
        w.planner.deleteEntriesOf(TEST_USER, id) // the cleanup task, queued behind the sync

        assertThat(w.writer.created).hasSize(1)
        assertThat(w.writer.deleted).containsExactly("entry-1")
    }

    // ------------------------------------------------------------------------------------------------ R25 proposals

    @Test
    fun `a rest reply that carries a start, kind or minutes is a pure rest day, and accepting it changes only the intensity`() {
        val (w, _) = world(
            workout(monday, PlannedKind.RUN, Intensity.NORMAL, start = "18:00"),
            answer = reply("""{"rest":true,"intensity":null,"kind":"RUN","start":"05:00","minutes":120,"why":"Rust."}"""),
        )
        clash(w)

        w.adjust.evaluate(TEST_USER)

        val proposal = open(w).single()
        assertThat(proposal).matches { it.source == PlanSource.MODEL && it.change == ProposalChange(rest = true) }
        w.proposalService.accept(TEST_USER, proposal.id)
        assertThat(w.plans.workouts(TEST_USER, proposal.planId).single()).matches {
            it.intensity == Intensity.REST && it.start == LocalTime.of(18, 0) && it.minutes == 45 && it.status == WorkoutStatus.PLANNED && !it.moved
        }
    }

    @Test
    fun `an accepted move of a fixed session keeps the accepted week valid (G8 sees the G7 move), from the fallback and from the model`() {
        val profile = CoachProfile(fixedSessions = listOf(FixedSession(DayOfWeek.MONDAY, LocalTime.of(18, 0), 45, PlannedKind.BASKETBALL, Intensity.NORMAL, "Basketbal")))
        for (answer in listOf<ModelReply?>(null, change(start = "19:30"))) {
            val (w, model) = world(workout(monday, PlannedKind.BASKETBALL, Intensity.NORMAL, start = "18:00", fixed = true), answer = answer)
            if (answer != null) w.enable(profile) else w.profiles.rows[TEST_USER] = profile
            clash(w)

            w.adjust.evaluate(TEST_USER)

            val proposal = open(w).single()
            assertThat(proposal.source).isEqualTo(if (answer == null) PlanSource.FALLBACK else PlanSource.MODEL)
            assertThat(model.requests.size).isEqualTo(if (answer == null) 0 else 1)
            w.proposalService.accept(TEST_USER, proposal.id)

            val week = w.plans.workouts(TEST_USER, proposal.planId)
            assertThat(week.single()).matches { it.fixed && it.start == LocalTime.of(19, 30) && "G7" in it.adjustedBy && it.status == WorkoutStatus.MOVED && it.moved }
            val g = guard(today = monday, now = "08:00", profile = profile, busy = mapOf(busy(monday, "17:30", "19:00")))
            assertThat(Guardrails.check(PlanContent(PlanSource.MODEL, null, "", week, emptyList()), g)).isEmpty()
        }
    }

    @Test
    fun `on any day without a real workout a MOBILITY session may not grow or change kind, also when another day is free too`() {
        val items = listOf(workout(monday, PlannedKind.MOBILITY, Intensity.EASY, minutes = 20, start = "18:00"), workout(day(2), PlannedKind.RUN), workout(day(3), PlannedKind.RUN))
        for (answer in listOf(change(start = "19:30", minutes = 60), reply("""{"intensity":null,"kind":"RUN","start":"19:30","minutes":null,"rest":false,"why":"Hardlopen."}"""))) {
            val (w, _) = world(*items.toTypedArray(), answer = answer)
            clash(w)
            w.adjust.evaluate(TEST_USER)
            assertThat(open(w).single()).matches { it.source == PlanSource.FALLBACK && it.change == ProposalChange(start = LocalTime.of(16, 30)) }
        }
        val (ok, _) = world(*items.toTypedArray(), answer = change(start = "19:30"))
        clash(ok)
        ok.adjust.evaluate(TEST_USER)
        assertThat(open(ok).single().source).describedAs("a pure move of the short session is fine").isEqualTo(PlanSource.MODEL)
    }

    @Test
    fun `a proposal whose item is no longer planned is closed and EXPIRED, accepting changes nothing`() {
        val (w, _) = world(workout(monday, PlannedKind.RUN, Intensity.NORMAL, start = "18:00"))
        clash(w)
        w.adjust.evaluate(TEST_USER)
        val proposal = open(w).single()
        val itemId = w.plans.workouts(TEST_USER, proposal.planId).single().id

        // The user skipped the item; the suggestion would otherwise stay OPEN until the next evaluation.
        w.plans.setWorkoutStatus(TEST_USER, itemId, WorkoutStatus.SKIPPED)
        assertThatThrownBy { w.proposalService.accept(TEST_USER, proposal.id) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_CLOSED }

        assertThat(w.plans.proposal(TEST_USER, proposal.id)?.status).isEqualTo(ProposalStatus.EXPIRED)
        assertThat(w.plans.workouts(TEST_USER, proposal.planId).single()).matches { it.status == WorkoutStatus.SKIPPED && it.start == LocalTime.of(18, 0) }
    }

    @Test
    fun `a manual status change expires the OPEN proposal of that item`() {
        val (w, _) = world(workout(monday, PlannedKind.RUN, Intensity.NORMAL, start = "18:00"))
        clash(w)
        w.adjust.evaluate(TEST_USER)
        val proposal = open(w).single()

        w.planner.setWorkoutStatus(TEST_USER, w.plans.workouts(TEST_USER, proposal.planId).single().id, WorkoutStatus.DONE)

        assertThat(w.plans.proposal(TEST_USER, proposal.id)?.status).isEqualTo(ProposalStatus.EXPIRED)
    }

    @Test
    fun `a violation is new when its guardrail and item are new, not when its text changes`() {
        // The item already violates G1 (call EASY, NORMAL); lowering it to... still NORMAL while moving is not a fix: the trigger holds.
        val (w, _) = world(workout(monday, PlannedKind.RUN, Intensity.HARD, start = "18:00"), answer = change(intensity = "NORMAL"))
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)
        w.adjust.evaluate(TEST_USER)
        assertThat(open(w).single()).describedAs("NORMAL is still above EASY: the trigger holds, the model's answer does not count").matches { it.source == PlanSource.FALLBACK && it.change == ProposalChange(intensity = Intensity.EASY) }
    }


    // ------------------------------------------------------------------------------------------------ S5

    @Test
    fun `the tracker never overwrites an item the user set by hand in the meantime`() {
        val w = PlannerWorld(clock = clockAt(day(2), "20:00"), model = FakeLanguageModel { _, _ -> error("no model") })
        val planId = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, planId, content(workout(day(1), PlannedKind.RUN)), w.clock.now)
        w.plans.accept(TEST_USER, planId, w.clock.now)
        val itemId = w.plans.workouts(TEST_USER, planId).single().id
        w.workouts.activities += dev.opencoach.core.workout.workout(id = 5, start = "${day(1)}T18:30:00Z", typeKey = "running")
        // The user presses "skipped" after the tracker read the items and before it writes (R9).
        val racing = object : WeekPlanRepository by w.plans {
            override fun workouts(userId: UserId, planId: Long) = w.plans.workouts(userId, planId).also { w.plans.setWorkoutStatus(userId, itemId, WorkoutStatus.SKIPPED) }
        }

        PlanTracker(racing, w.workouts, dev.opencoach.core.journal.FakeJournalRepository(), w.clock, ZONE).syncDone(TEST_USER)

        assertThat(w.plans.workouts(TEST_USER, planId).single()).matches { it.status == WorkoutStatus.SKIPPED && it.statusManual && it.activityId == null }
    }

    @Test
    fun `a status the user set meanwhile closes the proposal and nothing of the item is overwritten`() {
        val (w, _) = world(workout(monday, intensity = Intensity.HARD))
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)
        w.adjust.evaluate(TEST_USER)
        val proposal = open(w).single()
        val itemId = w.plans.workouts(TEST_USER, proposal.planId).single().id

        w.planner.setWorkoutStatus(TEST_USER, itemId, WorkoutStatus.DONE)
        assertThatThrownBy { w.proposalService.accept(TEST_USER, proposal.id) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_CLOSED }

        assertThat(w.plans.workouts(TEST_USER, proposal.planId).single()).matches { it.intensity == Intensity.HARD && it.status == WorkoutStatus.DONE && it.statusManual }
    }

    // ------------------------------------------------------------------------------------------------ M3 and S9

    private val twoFixed = CoachProfile(
        fixedSessions = listOf(
            FixedSession(DayOfWeek.TUESDAY, LocalTime.of(19, 0), 60, PlannedKind.BASKETBALL, Intensity.NORMAL, "Basketbal"),
            FixedSession(DayOfWeek.TUESDAY, LocalTime.of(20, 0), 75, PlannedKind.STRENGTH, Intensity.NORMAL, "Kracht"),
        ),
    )

    @Test
    fun `two fixed sessions on one day that cannot both be placed leave a plan that passes every guardrail`() {
        // Busy until 19:00 (+30 min buffer): the basketball moves to 19:30, the 75 minutes of strength then fit nowhere before 21:30.
        val g = guard(profile = twoFixed, busy = mapOf(busy(day(1), "06:00", "19:00")))
        val ctx = CoachContext("UTC", signals(), g, emptyList(), emptyList(), WeightFacts(null, null, null, null), emptyList())

        val fallback = FallbackPlanner.plan(ctx, FallbackReason.OFF)
        val fixed = PlanFixer.fix(content(), g)

        for (plan in listOf(fallback, fixed)) {
            assertThat(Guardrails.check(plan, g)).isEmpty()
            assertThat(plan.workouts.filter { it.date == day(1) }.map { it.kind }).containsExactly(PlannedKind.BASKETBALL)
            assertThat(plan.workouts.single { it.date == day(1) }).matches { it.start == LocalTime.of(19, 30) && it.adjustedBy == listOf("G7") }
        }
    }

    @Test
    fun `two fixed sessions that both fit are both planned, also from a model draft that left them out`() {
        val model = FakeLanguageModel.replying("""{"focus":"f","workouts":[],"restDays":[],"meals":[]}""")
        val world = PlannerWorld(model = model).apply { enable(twoFixed) }

        val draft = world.planner.draft(TEST_USER, WEEK)

        assertThat(draft.source).isEqualTo(PlanSource.MODEL)
        assertThat(draft.workouts.filter { it.fixed }.map { it.kind }).containsExactly(PlannedKind.BASKETBALL, PlannedKind.STRENGTH)
        assertThat(Guardrails.check(draft, world.contexts.guardrails(TEST_USER, WEEK, twoFixed, signals()))).isEmpty()
    }

    @Test
    fun `when two days must give way for G5 the model's workout is lowered before the user's fixed session`() {
        val profile = CoachProfile(fixedSessions = listOf(FixedSession(DayOfWeek.TUESDAY, LocalTime.of(19, 0), 60, PlannedKind.BASKETBALL, Intensity.HARD, "Basketbal")))
        val g = guard(profile = profile)

        val out = PlanFixer.fix(content(workout(day(0), PlannedKind.RUN, Intensity.HARD)), g)

        assertThat(out.workouts.single { it.fixed }.intensity).isEqualTo(Intensity.HARD)
        assertThat(out.workouts.single { !it.fixed }).matches { it.intensity == Intensity.NORMAL && it.adjustedBy == listOf("G5") }
    }

    @Test
    fun `with more HARD days than allowed, the non-fixed ones give way first`() {
        val profile = CoachProfile(fixedSessions = listOf(FixedSession(DayOfWeek.SATURDAY, LocalTime.of(10, 0), 60, PlannedKind.BASKETBALL, Intensity.HARD, "Basketbal")))
        val g = guard(profile = profile, loadRatio = 1.5) // at most one HARD day
        val out = PlanFixer.fix(content(workout(day(0), intensity = Intensity.HARD), workout(day(2), intensity = Intensity.HARD)), g)
        assertThat(out.workouts.filter { it.intensity == Intensity.HARD }.map { it.fixed }).containsExactly(true)
    }

    // ------------------------------------------------------------------------------------------------ S7, S10, N1

    private fun planWith(workouts: Int, extra: String = "") =
        """{"focus":"foc\u0000us","workouts":[${(0 until workouts).joinToString(",") { """{"date":"${day(it % 7)}","kind":"WALK","title":"T\u0000$it","intensity":"EASY","start":"07:00","minutes":30,"why":"w\u0000\u0007hy"}""" }}],"meals":[$extra]}"""

    @Test
    fun `control characters in model text are replaced, so nothing unstorable reaches the database`() {
        val parsed = PlanParser.parse(planWith(1), guard())

        val plan = checkNotNull(parsed.plan)
        assertThat(plan.focus).isEqualTo("foc us")
        assertThat(plan.workouts.single()).matches { it.title == "T 0" && it.why == "w  hy" }
        assertThat((plan.focus + plan.workouts.single().title + plan.workouts.single().why).none { it.isISOControl() }).isTrue()
    }

    @Test
    fun `at most 14 workouts and 28 meals are read from one reply and the issues stay few`() {
        val meals = (0 until 40).joinToString(",") { """{"date":"${day(1)}","slot":"DINNER","recipeId":"r-soup","servings":2}""" }
        val parsed = PlanParser.parse(planWith(30, meals), guard())

        assertThat(parsed.plan?.workouts).hasSize(PlanParser.MAX_WORKOUTS)
        assertThat(parsed.plan?.meals).hasSize(PlanParser.MAX_MEALS)
        assertThat(parsed.issues).isNotEmpty().hasSizeLessThanOrEqualTo(PlanParser.MAX_ISSUES)

        val manyIssues = """{"workouts":[${(0..10).joinToString(",") { """{"date":"nope"}""" }}],"meals":[${(0..30).joinToString(",") { "7" }}]}"""
        assertThat(PlanParser.parse(manyIssues, guard()).issues).hasSizeLessThanOrEqualTo(PlanParser.MAX_ISSUES)
        val violations = (1..100).map { Violation("G9", "v$it") }
        assertThat(PlannerPrompts.repairUser(emptyList(), violations).lines().count { it.startsWith("- G9") }).isEqualTo(PlanParser.MAX_ISSUES)
    }

    @Test
    fun `a missing title becomes the kind word in the profile's language`() {
        val json = """{"workouts":[{"date":"${day(1)}","kind":"WALK","intensity":"EASY","start":"07:00","minutes":30}]}"""
        assertThat(checkNotNull(PlanParser.parse(json, guard(profile = CoachProfile(language = "en"))).plan).workouts.single().title).isEqualTo("Walk")
        assertThat(checkNotNull(PlanParser.parse(json, guard()).plan).workouts.single().title).isEqualTo("Wandelen")
    }

    @Test
    fun `the schemas sent with strict output refuse unknown properties and list the kinds`() {
        val adjust = MiniJson.parse(PlannerPrompts.ADJUST_SCHEMA) as Map<*, *>
        assertThat(adjust["additionalProperties"]).isEqualTo(false)
        val kind = (adjust["properties"] as Map<*, *>)["kind"] as Map<*, *>
        assertThat(kind["enum"] as List<*>).contains("STRENGTH", "RUN", null)
        val draft = MiniJson.parse(PlannerPrompts.DRAFT_SCHEMA) as Map<*, *>
        assertThat(draft["additionalProperties"]).isEqualTo(false)
    }

    @Test
    fun `the best reply of the repair rounds is kept, not the last one`() {
        // Round 1: valid but for one G2; round 2: unparseable; round 3: much worse.
        val first = """{"workouts":[{"date":"${day(1)}","kind":"RUN","title":"t","intensity":"HARD","start":"18:00","minutes":40}]}"""
        val bad = """{"workouts":[${(0..4).joinToString(",") { """{"date":"${day(it)}","kind":"RUN","title":"t","intensity":"HARD","start":"18:00","minutes":${200 + it}}""" }}]}"""
        val model = FakeLanguageModel { _, n -> reply(if (n == 1) first else bad) }
        val world = PlannerWorld(model = model).apply { enable() }
        world.sig.current = signals(weekVerdict = dev.opencoach.core.fitness.WeekVerdict.WATCH)

        val draft = world.planner.draft(TEST_USER, WEEK)

        assertThat(draft.workouts).hasSize(1)
        assertThat(draft.workouts.single()).matches { it.date == day(1) && it.intensity == Intensity.NORMAL }
    }

    @Test
    fun `the context uses our own names for the history, never Garmin's field names`() {
        val world = PlannerWorld(model = FakeLanguageModel { _, _ -> error("no model") }).apply {
            workouts.activities += dev.opencoach.core.workout.workout(id = 1, start = "2026-11-25T10:00:00Z", typeKey = "running", trainingLoad = 123.0)
        }
        val json = world.contexts.context(TEST_USER, WEEK, CoachProfile()).toJson()
        assertThat(json).contains("\"type\":\"running\"", "\"load\":123", "\"minutes\":60").doesNotContain("typeKey", "trainingLoad")
    }
}
