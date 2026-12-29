package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.bodycoach.OpenSpot
import dev.opencoach.core.bodycoach.SuggestionMode
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.fitness.WeekVerdict
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.BusyInterval
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalTime
import kotlin.random.Random

/** ADR 0021 R26: one validator for proposals, at creation and at accept time, and the counterexamples of the re-reviews. */
class ProposalValidatorTest {

    private val monday = day(0)

    private fun reply(json: String) = ModelReply(json, emptyList(), ModelStop.END)

    private fun change(intensity: String? = null, start: String? = null, minutes: Int? = null, kind: String? = null, why: String = "Past beter.") = reply(
        """{"intensity":${intensity?.let { "\"$it\"" }},"kind":${kind?.let { "\"$it\"" }},"start":${start?.let { "\"$it\"" }},"minutes":$minutes,"rest":false,"why":"$why"}""",
    )

    /** [at] on Monday, an accepted plan with [items], the coach on when [answer] is given. */
    private fun world(vararg items: PlanWorkout, answer: ModelReply? = null, at: String = "08:00"): Pair<PlannerWorld, FakeLanguageModel> {
        val model = FakeLanguageModel { _, _ -> answer ?: error("no model call expected") }
        val w = PlannerWorld(clock = clockAt(monday, at), model = model)
        w.sig.current = signals(today = monday, callLevel = CallLevel.GO)
        if (answer != null) w.enable()
        val id = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, id, content(*items), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)
        return w to model
    }

    private fun open(w: PlannerWorld) = w.plans.plansOfWeek(TEST_USER, WEEK).single { it.status == PlanStatus.ACCEPTED }.let { w.plans.proposals(TEST_USER, it.id, ProposalStatus.OPEN) }

    private fun busy(w: PlannerWorld, date: java.time.LocalDate, from: String, to: String) {
        w.calendar.intervals += BusyInterval(instantAt(date, from), instantAt(date, to), false)
    }

    // ------------------------------------------------------------------------------------------------ P1

    @Test
    fun `a move that swaps one calendar violation for another (outside the allowed hours) is refused`() {
        for (start in listOf("04:00", "21:00")) {
            val (w, model) = world(workout(day(1), PlannedKind.RUN, start = "18:00"), answer = change(start = start))
            busy(w, day(1), "17:30", "19:00")

            w.adjust.evaluate(TEST_USER)

            assertThat(model.requests).hasSize(1)
            assertThat(open(w).single()).describedAs(start).matches { it.source == PlanSource.FALLBACK && it.change.start != LocalTime.parse(start) }
        }
    }

    @Test
    fun `a hidden second guardrail on the changed item is seen, each violated guardrail counts on its own`() {
        // HARD MOBILITY under a WATCH week (G2) and a REST spot: changing the kind to RUN adds G3 next to the old G2.
        val spot = OpenSpot("knee-left", BodyKind.PAIN, BodySeverity.MODERATE, SuggestionMode.REST)
        val g = guard(weekWatch = true, spots = listOf(spot))
        val violations = Guardrails.check(content(workout(day(1), PlannedKind.RUN, Intensity.HARD)), g).map { it.id }
        assertThat(violations).contains("G2", "G3")
    }

    // ------------------------------------------------------------------------------------------------ P3

    @Test
    fun `an item that has already started gets no trigger and no proposal`() {
        val (w, model) = world(workout(monday, PlannedKind.RUN, Intensity.HARD, start = "17:00", minutes = 60), answer = change(start = "07:00"), at = "17:20")
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)

        assertThat(w.adjust.evaluate(TEST_USER)).isZero()

        assertThat(model.requests).isEmpty()
        assertThat(open(w)).isEmpty()
    }

    @Test
    fun `no change can move an item into the past or lengthen it beyond the rules, whatever hides behind older violations`() {
        val (w, _) = world(workout(monday, PlannedKind.RUN, Intensity.HARD, start = "17:00", minutes = 60), at = "17:20")
        val g = w.contexts.guardrails(TEST_USER, WEEK, CoachProfile(), signals(today = monday, callLevel = CallLevel.EASY))
        val week = w.plans.workouts(TEST_USER, w.plans.plansOfWeek(TEST_USER, WEEK).single().id)
        val input = AdjustInput(g, null)
        val id = week.single().id

        assertThat(ProposalValidator.isValid(week, id, ProposalChange(start = LocalTime.of(7, 0)), "ok", input)).isFalse()
        assertThat(ProposalValidator.isValid(week, id, ProposalChange(intensity = Intensity.EASY, minutes = 200), "ok", input)).isFalse()
        assertThat(ProposalValidator.isValid(week, id, ProposalChange(minutes = 10), "ok", input)).describedAs("ends before now, intensity untouched").isFalse()
        assertThat(ProposalValidator.isValid(week, id, ProposalChange(rest = true), "ok", input)).describedAs("a rest day for it is fine").isTrue()
    }

    // ------------------------------------------------------------------------------------------------ P2

    @Test
    fun `two proposals made against the same week cannot both be accepted, the first accept expires the other of that day`() {
        val (w, _) = world(workout(day(1), PlannedKind.RUN, Intensity.NORMAL, start = "17:00", minutes = 60), workout(day(1), PlannedKind.MOBILITY, Intensity.EASY, start = "18:00", minutes = 30))
        busy(w, day(1), "16:00", "18:00")

        assertThat(w.adjust.evaluate(TEST_USER)).isEqualTo(2)
        val (first, second) = open(w)
        assertThat(first.change.start).describedAs("both fallbacks pick the same free time").isEqualTo(second.change.start)

        w.proposalService.accept(TEST_USER, first.id)

        assertThat(w.plans.proposal(TEST_USER, second.id)?.status).isEqualTo(ProposalStatus.EXPIRED)
        assertThatThrownBy { w.proposalService.accept(TEST_USER, second.id) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_CLOSED }
        val week = w.plans.workouts(TEST_USER, first.planId)
        assertThat(week.filter { it.date == day(1) }.map { it.start }.distinct()).hasSize(2)
        // The next evaluation proposes again, against the new week.
        w.adjust.evaluate(TEST_USER)
        assertThat(open(w).size).isLessThanOrEqualTo(1)
    }

    @Test
    fun `a stale move whose slot has passed when it is accepted is refused with 409 and expired`() {
        val (w, _) = world(workout(monday, PlannedKind.RUN, Intensity.NORMAL, start = "18:00"), answer = change(start = "12:00"))
        busy(w, monday, "17:30", "19:00")
        w.adjust.evaluate(TEST_USER)
        val proposal = open(w).single()
        assertThat(proposal).matches { it.source == PlanSource.MODEL && it.change.start == LocalTime.of(12, 0) }

        w.clock.now = instantAt(monday, "13:00") // the slot is over by the time the user answers

        assertThatThrownBy { w.proposalService.accept(TEST_USER, proposal.id) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_CLOSED }
        assertThat(w.plans.proposal(TEST_USER, proposal.id)?.status).isEqualTo(ProposalStatus.EXPIRED)
        assertThat(w.plans.workouts(TEST_USER, proposal.planId).single().start).isEqualTo(LocalTime.of(18, 0))
    }

    @Test
    fun `accepting a move marks MOVED only when this proposal changes the start`() {
        val (w, _) = world(workout(day(1), PlannedKind.RUN, Intensity.HARD, start = "18:00", status = WorkoutStatus.PLANNED).copy(moved = true))
        w.sig.current = signals(today = day(1), callLevel = CallLevel.EASY)
        w.clock.now = instantAt(day(1), "08:00")
        w.adjust.evaluate(TEST_USER)
        val proposal = open(w).single()
        assertThat(proposal.change).isEqualTo(ProposalChange(intensity = Intensity.EASY))

        w.proposalService.accept(TEST_USER, proposal.id)

        assertThat(w.plans.workouts(TEST_USER, proposal.planId).single()).matches { it.intensity == Intensity.EASY && it.status == WorkoutStatus.PLANNED }
    }

    // ------------------------------------------------------------------------------------------------ R27

    @Test
    fun `in an overloaded week a lowering that still leaves too many HARD days is a valid T1 proposal, and so is a rest day`() {
        val (w, _) = world(
            workout(monday, PlannedKind.RUN, Intensity.HARD, start = "18:00"), workout(day(2), PlannedKind.RUN, Intensity.HARD), workout(day(4), PlannedKind.RUN, Intensity.HARD),
        )
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY, loadRatio = 2.0) // at most one HARD day, the week has three

        assertThat(w.adjust.evaluate(TEST_USER)).isEqualTo(1)

        assertThat(open(w).single()).matches { it.trigger == ProposalTrigger.T1 && it.change == ProposalChange(intensity = Intensity.EASY) }
        val week = w.plans.workouts(TEST_USER, open(w).single().planId)
        val g = w.contexts.guardrails(TEST_USER, WEEK, CoachProfile(), w.sig.current, listOf(monday, day(1)))
        assertThat(ProposalValidator.isValid(week, week.first().id, ProposalChange(rest = true), "ok", AdjustInput(g, null))).isTrue()
    }

    @Test
    fun `a consecutive-HARD violation that moves to another item when one is lowered is not a new violation`() {
        val (w, _) = world(
            workout(monday, PlannedKind.RUN, Intensity.HARD, start = "18:00"),
            workout(day(1), PlannedKind.RUN, Intensity.HARD, start = "07:00"), workout(day(1), PlannedKind.CYCLING, Intensity.HARD, start = "18:00"),
        )
        val g = w.contexts.guardrails(TEST_USER, WEEK, CoachProfile(), signals(today = monday, callLevel = CallLevel.GO), listOf(monday, day(1)))
        val week = w.plans.workouts(TEST_USER, w.plans.plansOfWeek(TEST_USER, WEEK).single().id)
        val input = AdjustInput(g, null)
        val (_, first, second) = week

        assertThat(ProposalValidator.isValid(week, first.id, ProposalChange(intensity = Intensity.NORMAL), "ok", input)).describedAs("the flagged item").isTrue()
        assertThat(ProposalValidator.isValid(week, second.id, ProposalChange(intensity = Intensity.NORMAL), "ok", input)).describedAs("the other one").isTrue()
        assertThat(ProposalValidator.isValid(week, second.id, ProposalChange(intensity = Intensity.NORMAL, start = LocalTime.of(5, 0)), "ok", input)).describedAs("outside the hours").isFalse()
    }

    // ------------------------------------------------------------------------------------------------ P6

    @Test
    fun `an item that both does not fit and overlaps has both violations, nothing hides behind the first`() {
        val g = guard()
        val violations = Guardrails.check(content(workout(day(1), PlannedKind.WALK, Intensity.EASY, start = "20:15", minutes = 30), workout(day(1), PlannedKind.STRENGTH, start = "20:30", minutes = 90)), g)
            .filter { it.id == "G7" }.map { it.message }

        assertThat(violations).hasSize(2)
        assertThat(violations.count { "does not fit" in it }).isEqualTo(1)
        assertThat(violations.count { "overlaps" in it }).isEqualTo(1)
    }

    @Test
    fun `a move onto an item that already does not fit is refused by the validator and at accept`() {
        // B ends after the allowed hours (G7 "does not fit" already). Moving A onto its time must not hide behind that.
        val (w, _) = world(workout(day(1), PlannedKind.WALK, Intensity.EASY, start = "17:00", minutes = 30), workout(day(1), PlannedKind.STRENGTH, Intensity.NORMAL, start = "20:30", minutes = 90))
        val planId = w.plans.plansOfWeek(TEST_USER, WEEK).single().id
        val week = w.plans.workouts(TEST_USER, planId)
        val a = week.first { it.kind == PlannedKind.WALK }
        val g = w.contexts.guardrails(TEST_USER, WEEK, CoachProfile(), signals(today = monday, callLevel = CallLevel.GO), listOf(monday, day(1)))
        val move = ProposalChange(start = LocalTime.of(20, 15))

        assertThat(ProposalValidator.isValid(week, a.id, move, "ok", AdjustInput(g, null))).isFalse()

        val id = checkNotNull(w.plans.insertProposal(TEST_USER, Proposal(0, planId, a.id, ProposalTrigger.T2, ProposalStatus.OPEN, PlanSource.MODEL, move, "ok", w.clock.now)))
        assertThatThrownBy { w.proposalService.accept(TEST_USER, id) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_CLOSED }
        assertThat(w.plans.workouts(TEST_USER, planId).first { it.id == a.id }.start).isEqualTo(LocalTime.of(17, 0))
    }

    // ------------------------------------------------------------------------------------------------ ADR 0048 R8

    /** A HARD run on Monday 18:00 that a calendar item added after the plan makes not fit (G7, old and unrelated), on a day whose call is EASY (T1 hits). */
    private fun brokenWorld(answer: ModelReply? = null): Pair<PlannerWorld, FakeLanguageModel> {
        val (w, model) = world(workout(monday, PlannedKind.RUN, Intensity.HARD, start = "18:00"), answer = answer)
        busy(w, monday, "17:30", "19:00")
        w.sig.current = signals(today = monday, callLevel = CallLevel.EASY)
        return w to model
    }

    private fun planOf(w: PlannerWorld) = w.plans.plansOfWeek(TEST_USER, WEEK).single { it.status == PlanStatus.ACCEPTED }.id

    @Test
    fun `R8 the fallback lowers an item that has an old unrelated violation, so the person gets a proposal`() {
        val (w, model) = brokenWorld()

        assertThat(w.adjust.evaluate(TEST_USER)).isEqualTo(1)

        assertThat(model.requests).isEmpty()
        assertThat(open(w).single()).matches { it.source == PlanSource.FALLBACK && it.trigger == ProposalTrigger.T1 && it.change == ProposalChange(intensity = Intensity.EASY) }
    }

    @Test
    fun `R8 a change that adds a guardrail the item did not have is refused, relaxed or not, and the strict rule is the default`() {
        val (w, _) = brokenWorld()
        val week = w.plans.workouts(TEST_USER, planOf(w))
        val item = week.single()
        val g = w.contexts.guardrails(TEST_USER, WEEK, CoachProfile(), w.sig.current, listOf(monday, day(1)))
        val input = AdjustInput(g, null)
        val before = Guardrails.check(content(*week.toTypedArray()), g).filter { it.workout == 0 }.map { it.id }
        assertThat(before).describedAs("not vacuous: the item has the calendar violation before the change").contains("G7")

        val lowering = ProposalChange(intensity = Intensity.EASY)
        assertThat(ProposalValidator.isValid(week, item.id, lowering, "ok", input)).describedAs("strict is the default").isFalse()
        assertThat(ProposalValidator.isValid(week, item.id, lowering, "ok", input, relaxed = true)).isTrue()
        val tooLong = ProposalChange(intensity = Intensity.EASY, minutes = 400) // G9 is a guardrail the item did not break
        assertThat(ProposalValidator.isValid(week, item.id, tooLong, "ok", input, relaxed = true)).describedAs("a new guardrail id").isFalse()
        assertThat(ProposalValidator.isValid(week, item.id, lowering, "Meer gewicht op de stang.", input, relaxed = true)).describedAs("G4 still holds").isFalse()
    }

    @Test
    fun `R8 a model's change on such an item is refused as before, and only the fallback gets a proposal`() {
        val (w, model) = brokenWorld(answer = change(intensity = "EASY"))

        assertThat(w.adjust.evaluate(TEST_USER)).isEqualTo(1)

        assertThat(model.requests).describedAs("the model was asked").hasSize(1)
        assertThat(open(w).single().source).describedAs("the model's change was refused").isEqualTo(PlanSource.FALLBACK)
    }

    @Test
    fun `R8 the accept of a FALLBACK proposal on such an item works, and of a MODEL one does not`() {
        val lowering = ProposalChange(intensity = Intensity.EASY)
        for ((source, accepted) in listOf(PlanSource.FALLBACK to true, PlanSource.MODEL to false)) {
            val (w, _) = brokenWorld()
            val planId = planOf(w)
            val item = w.plans.workouts(TEST_USER, planId).single()
            val id = checkNotNull(w.plans.insertProposal(TEST_USER, Proposal(0, planId, item.id, ProposalTrigger.T1, ProposalStatus.OPEN, source, lowering, "ok", w.clock.now)))

            if (accepted) {
                assertThat(w.proposalService.accept(TEST_USER, id)).isEqualTo(WEEK)
                assertThat(w.plans.workouts(TEST_USER, planId).single().intensity).describedAs(source.name).isEqualTo(Intensity.EASY)
            } else {
                assertThatThrownBy { w.proposalService.accept(TEST_USER, id) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_CLOSED }
                assertThat(w.plans.workouts(TEST_USER, planId).single().intensity).describedAs(source.name).isEqualTo(Intensity.HARD)
                assertThat(w.plans.proposal(TEST_USER, id)?.status).isEqualTo(ProposalStatus.EXPIRED)
            }
        }
    }

    @Test
    fun `R8 a FALLBACK proposal whose change adds a new guardrail is refused at accept too`() {
        val (w, _) = brokenWorld()
        val planId = planOf(w)
        val item = w.plans.workouts(TEST_USER, planId).single()
        val tooLong = ProposalChange(intensity = Intensity.EASY, minutes = 400)
        val id = checkNotNull(w.plans.insertProposal(TEST_USER, Proposal(0, planId, item.id, ProposalTrigger.T1, ProposalStatus.OPEN, PlanSource.FALLBACK, tooLong, "ok", w.clock.now)))

        assertThatThrownBy { w.proposalService.accept(TEST_USER, id) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_CLOSED }
        assertThat(w.plans.workouts(TEST_USER, planId).single().minutes).isEqualTo(item.minutes)
    }

    /** The accept ends EXPIRED (PROPOSAL_CLOSED) and the item is as it was. */
    private fun assertRefusedAtAccept(w: PlannerWorld, proposalId: Long, itemBefore: PlanWorkout) {
        assertThatThrownBy { w.proposalService.accept(TEST_USER, proposalId) }.matches { (it as PlannerException).error == PlannerError.PROPOSAL_CLOSED }
        assertThat(w.plans.proposal(TEST_USER, proposalId)?.status).isEqualTo(ProposalStatus.EXPIRED)
        assertThat(w.plans.workouts(TEST_USER, planOf(w)).first { it.id == itemBefore.id }).isEqualTo(itemBefore)
    }

    @Test
    fun `R8 case a, the call dropped to REST after the card was made, so the card is expired and the next evaluation offers rest`() {
        val (w, _) = brokenWorld() // HARD run Monday 18:00, call EASY, an old G7
        w.adjust.evaluate(TEST_USER)
        val card = open(w).single()
        assertThat(card.change).describedAs("not vacuous: a lowering card").isEqualTo(ProposalChange(intensity = Intensity.EASY))
        val item = w.plans.workouts(TEST_USER, planOf(w)).single()
        w.sig.current = signals(today = monday, callLevel = CallLevel.REST)

        assertRefusedAtAccept(w, card.id, item)

        w.adjust.evaluate(TEST_USER)
        assertThat(open(w).single().change).describedAs("what today's call allows").isEqualTo(ProposalChange(rest = true))
    }

    @Test
    fun `R8 case a2, a spot that turned from GENTLE to REST after the card was made expires the card`() {
        val gentle = OpenSpot("knee-left", BodyKind.PAIN, BodySeverity.MODERATE, SuggestionMode.GENTLE)
        val (w, _) = world(workout(day(1), PlannedKind.RUN, Intensity.HARD, start = "21:30")) // an old G7: it ends after the allowed hours
        w.sig.current = signals(today = monday, callLevel = CallLevel.GO, spots = listOf(gentle))
        w.adjust.evaluate(TEST_USER)
        val card = open(w).single()
        assertThat(card.change).describedAs("not vacuous: lowered to NORMAL").isEqualTo(ProposalChange(intensity = Intensity.NORMAL))
        val item = w.plans.workouts(TEST_USER, planOf(w)).single()
        w.sig.current = signals(today = monday, callLevel = CallLevel.GO, spots = listOf(gentle.copy(mode = SuggestionMode.REST)))

        assertRefusedAtAccept(w, card.id, item)
    }

    @Test
    fun `R8 case b, the free slot of a move is taken by a new appointment, so the card is expired and the next evaluation offers a free slot or rest`() {
        val (w, _) = world(workout(day(1), PlannedKind.RUN, Intensity.NORMAL, start = "18:00"))
        busy(w, day(1), "17:30", "19:00")
        w.adjust.evaluate(TEST_USER)
        val card = open(w).single()
        val slot = checkNotNull(card.change.start) { "not vacuous: a move to a slot" }
        val item = w.plans.workouts(TEST_USER, planOf(w)).single()
        busy(w, day(1), "%02d:00".format(slot.hour), "%02d:00".format(minOf(slot.hour + 3, 23)))

        assertRefusedAtAccept(w, card.id, item)

        w.adjust.evaluate(TEST_USER)
        val next = open(w).single().change
        val g = w.contexts.guardrails(TEST_USER, WEEK, CoachProfile(), w.sig.current, listOf(monday, day(1)))
        val after = AdjustTriggers.apply(item, next)
        assertThat(next.rest || Guardrails.check(content(after), g).none { it.id == "G7" }).describedAs("rest or a free slot: $next").isTrue()
    }

    @Test
    fun `R8 case c, a session that has started is not lowered or moved at accept, but a pure rest still is`() {
        for (card in listOf(ProposalChange(intensity = Intensity.EASY), ProposalChange(start = LocalTime.of(12, 0)))) {
            val (w, _) = brokenWorld()
            val planId = planOf(w)
            val item = w.plans.workouts(TEST_USER, planId).single()
            val id = checkNotNull(w.plans.insertProposal(TEST_USER, Proposal(0, planId, item.id, ProposalTrigger.T1, ProposalStatus.OPEN, PlanSource.FALLBACK, card, "ok", w.clock.now)))
            w.clock.now = instantAt(monday, "19:00")

            assertRefusedAtAccept(w, id, item)
        }
        val (w, _) = brokenWorld()
        val planId = planOf(w)
        val item = w.plans.workouts(TEST_USER, planId).single()
        val id = checkNotNull(w.plans.insertProposal(TEST_USER, Proposal(0, planId, item.id, ProposalTrigger.T1, ProposalStatus.OPEN, PlanSource.FALLBACK, ProposalChange(rest = true), "ok", w.clock.now)))
        w.clock.now = instantAt(monday, "19:00")
        w.proposalService.accept(TEST_USER, id)
        assertThat(w.plans.workouts(TEST_USER, planId).single().intensity).isEqualTo(Intensity.REST)
    }

    @Test
    fun `R8 case e, a time shift of a session above a call that dropped to REST meanwhile is expired, and the next evaluation offers rest`() {
        val (w, _) = world(workout(monday, PlannedKind.RUN, Intensity.NORMAL, start = "18:00")) // call GO at the card
        busy(w, monday, "17:30", "19:00")
        w.adjust.evaluate(TEST_USER)
        val card = open(w).single()
        assertThat(card.change.start).describedAs("not vacuous: a T2 shift").isNotNull()
        assertThat(card).matches { it.source == PlanSource.FALLBACK && it.trigger == ProposalTrigger.T2 }
        val item = w.plans.workouts(TEST_USER, planOf(w)).single()
        w.sig.current = signals(today = monday, callLevel = CallLevel.REST)

        assertRefusedAtAccept(w, card.id, item)

        w.adjust.evaluate(TEST_USER)
        assertThat(open(w).single().change).isEqualTo(ProposalChange(rest = true))
    }

    @Test
    fun `R8 a session that has started (start up to now, the minute included) is not changed by a model's card, a chat card or the person's move`() {
        for ((source, trigger) in listOf(PlanSource.MODEL to ProposalTrigger.T2, PlanSource.MODEL to ProposalTrigger.CHAT, PlanSource.FALLBACK to ProposalTrigger.USER)) {
            val (w, _) = world(workout(monday, PlannedKind.RUN, Intensity.NORMAL, start = "18:00"))
            val planId = planOf(w)
            val item = w.plans.workouts(TEST_USER, planId).single()
            val change = if (trigger == ProposalTrigger.USER) ProposalChange(date = day(2)) else ProposalChange(start = LocalTime.of(20, 0))
            val id = if (trigger == ProposalTrigger.USER) {
                w.moveService.move(TEST_USER, item.id, day(2))
                open(w).single().id
            } else {
                checkNotNull(w.plans.insertProposal(TEST_USER, Proposal(0, planId, item.id, trigger, ProposalStatus.OPEN, source, change, "ok", w.clock.now)))
            }
            w.clock.now = instantAt(monday, "18:00") // the start minute itself

            assertRefusedAtAccept(w, id, item)
        }
    }

    @Test
    fun `R8 case d, the person's own move stays strict when the calendar blocks both days afterwards`() {
        val (w, _) = world(workout(day(1), PlannedKind.RUN, Intensity.NORMAL, start = "18:00"))
        w.moveService.move(TEST_USER, w.plans.workouts(TEST_USER, planOf(w)).single().id, day(3))
        val stored = open(w).single()
        assertThat(stored).describedAs("not vacuous: stored as FALLBACK by the person").matches { it.trigger == ProposalTrigger.USER && it.source == PlanSource.FALLBACK }
        val item = w.plans.workouts(TEST_USER, planOf(w)).single()
        busy(w, day(1), "17:30", "19:00")
        busy(w, day(3), "17:30", "19:00")

        assertRefusedAtAccept(w, stored.id, item)
    }

    @Test
    fun `R8 the same violation is judged by id and message, so a lowering to another intensity under the same rule is refused`() {
        val (w, _) = brokenWorld()
        val week = w.plans.workouts(TEST_USER, planOf(w))
        w.sig.current = signals(today = monday, callLevel = CallLevel.REST)
        val g = w.contexts.guardrails(TEST_USER, WEEK, CoachProfile(), w.sig.current, listOf(monday, day(1)))
        val input = AdjustInput(g, null)

        assertThat(ProposalValidator.isValid(week, week.single().id, ProposalChange(intensity = Intensity.EASY), "ok", input, relaxed = true)).isFalse()
        assertThat(ProposalValidator.isValid(week, week.single().id, ProposalChange(rest = true), "ok", input, relaxed = true)).isTrue()
    }

    // ------------------------------------------------------------------------------------------------ property

    private fun randomWeek(random: Random): List<PlanWorkout> {
        val kinds = listOf(PlannedKind.RUN, PlannedKind.STRENGTH, PlannedKind.WALK, PlannedKind.MOBILITY, PlannedKind.YOGA, PlannedKind.CYCLING)
        val perDay = IntArray(7)
        return (0 until random.nextInt(3, 7)).mapNotNull {
            val d = random.nextInt(0, 7)
            if (perDay[d] >= 2) return@mapNotNull null
            perDay[d]++
            val kind = kinds[random.nextInt(kinds.size)]
            workout(
                day(d), kind, Intensity.entries.filter { i -> i != Intensity.REST }[random.nextInt(3)],
                start = LocalTime.of(random.nextInt(6, 20), random.nextInt(0, 4) * 15).let { t -> if (t < LocalTime.of(6, 30)) LocalTime.of(6, 30) else t }.toString(),
                minutes = if (kind == PlannedKind.MOBILITY) random.nextInt(10, 31) else random.nextInt(20, 100),
            )
        }
    }

    private fun randomChange(random: Random): ModelReply {
        fun maybe(v: String?) = if (random.nextInt(3) == 0) v else null
        val rest = random.nextInt(8) == 0
        val intensity = maybe(listOf("EASY", "NORMAL", "HARD")[random.nextInt(3)])?.let { "\"$it\"" }
        val kind = maybe(PlannedKind.entries[random.nextInt(PlannedKind.entries.size)].name)?.let { "\"$it\"" }
        val start = if (random.nextBoolean()) "\"%02d:%02d\"".format(random.nextInt(0, 24), random.nextInt(0, 4) * 15) else null
        val minutes = if (random.nextInt(3) == 0) random.nextInt(5, 150) else null
        return reply("""{"intensity":$intensity,"kind":$kind,"start":$start,"minutes":$minutes,"rest":$rest,"why":"Past beter."}""")
    }

    /** Week-level counts by guardrail, everything else by guardrail and message (ADR 0021 R27). */
    private fun key(v: Violation) = if (v.workout == null && (v.id == "G5" || v.id == "G6")) v.id else v.id + ":" + v.message

    /** What an accepted change must leave: the changed item clean, and nothing new anywhere else. */
    private fun assertSound(
        before: List<PlanWorkout>, after: List<PlanWorkout>, workoutId: Long, g: GuardrailInput, what: String, relaxed: Boolean = false, judgeItem: Boolean = true,
    ) {
        val now = Guardrails.check(PlanContent(PlanSource.MODEL, null, "", after, emptyList()), g)
        val oldViolations = Guardrails.check(PlanContent(PlanSource.MODEL, null, "", before, emptyList()), g)
        val old = oldViolations.map(::key).groupingBy { it }.eachCount()
        val index = after.indexOfFirst { it.id == workoutId }
        if (!judgeItem) {
            // The accept's item is judged by checks written in the test, see [assertAcceptedItem].
        } else if (relaxed) {
            // ADR 0048 R8: a FALLBACK proposal may leave what the item already had, the same violation (id and message), never another.
            val beforeKeys = oldViolations.filter { it.workout == index }.map(::key).toSet()
            assertThat(now.filter { it.workout == index }.map(::key).filter { it !in beforeKeys }).describedAs("$what: the changed item gains no new violation").isEmpty()
        } else {
            assertThat(now.filter { it.workout == index }).describedAs("$what: the changed item has no violation").isEmpty()
        }
        val others = now.filter { it.workout != index }.map(::key).groupingBy { it }.eachCount()
        assertThat(others.filter { (k, n) -> n > (old[k] ?: 0) }.keys).describedAs("$what: no new violation anywhere").isEmpty()
    }

    /**
     * What an accepted change must be at the moment of the accept, written here and not by the validator (the oracle does not call the code
     * under test): a non-rest change was not started; a lowered item is not above today's cap; a moved item is in the future, in the allowed
     * hours and clear of every calendar interval with the buffer. A rest is only rest.
     */
    private fun assertAcceptedItem(w: PlannerWorld, p: Proposal, before: PlanWorkout, after: PlanWorkout, others: List<PlanWorkout>, profile: CoachProfile, what: String) {
        val at = w.clock.now.atZone(ZONE)
        fun past(date: java.time.LocalDate, start: LocalTime) = date < at.toLocalDate() || (date == at.toLocalDate() && start < at.toLocalTime())
        if (p.change.rest) {
            assertThat(after.intensity).describedAs("$what: rest").isEqualTo(Intensity.REST)
            return
        }
        // Started = start <= now (R26.2).
        assertThat(before.date < at.toLocalDate() || (before.date == at.toLocalDate() && before.start <= at.toLocalTime())).describedAs("$what: a session that has started is not changed").isFalse()
        val sig = w.sig.current
        // Today's call (G1) is never kept, whatever the source or the change; the week's verdict and the spots (G2, G3) only when the rule is strict or the intensity changed.
        val todaysCall = if (after.date != at.toLocalDate()) Intensity.HARD else when (sig.callLevel) {
            CallLevel.REST -> Intensity.REST
            CallLevel.EASY -> Intensity.EASY
            CallLevel.NORMAL -> Intensity.NORMAL
            CallLevel.GO, null -> Intensity.HARD
        }
        assertThat(after.intensity).describedAs("$what: never above today's call").isLessThanOrEqualTo(todaysCall)
        val relaxedSource = p.source == PlanSource.FALLBACK && p.trigger != ProposalTrigger.USER
        if (!relaxedSource || p.change.intensity != null) {
            var cap = todaysCall
            fun limit(to: Intensity) { if (to < cap) cap = to }
            if (sig.weekVerdict == WeekVerdict.WATCH) limit(Intensity.NORMAL)
            for (s in sig.spots) when (s.mode) {
                SuggestionMode.REST -> if (after.kind != PlannedKind.MOBILITY) limit(Intensity.EASY)
                SuggestionMode.GENTLE -> limit(Intensity.NORMAL)
                SuggestionMode.STRETCH -> Unit
            }
            assertThat(after.intensity).describedAs("$what: not above the cap").isLessThanOrEqualTo(cap)
        }
        // No overlap with another planned session of that day (written here, pairwise).
        for (o in others) {
            if (o.id == after.id || o.intensity == Intensity.REST || o.date != after.date) continue
            val sA = after.start.toSecondOfDay() / 60
            val sO = o.start.toSecondOfDay() / 60
            assertThat(sA < sO + o.minutes && sO < sA + after.minutes).describedAs("$what: overlaps ${o.kind} at ${o.start}").isFalse()
        }
        if (p.change.start != null || p.change.date != null) {
            assertThat(past(after.date, after.start)).describedAs("$what: a moved item is in the future").isFalse()
            assertThat(after.start).describedAs("$what: allowed hours").isAfterOrEqualTo(profile.earliest)
            assertThat(after.start.toSecondOfDay() / 60 + after.minutes).describedAs("$what: ends in the allowed hours").isLessThanOrEqualTo(profile.latestEnd.toSecondOfDay() / 60)
            val s = instantAt(after.date, after.start.toString())
            val e = s.plusSeconds(after.minutes * 60L)
            val buffer = java.time.Duration.ofMinutes(profile.bufferMinutes.toLong())
            val clash = w.calendar.intervals.any { s < it.end.plus(buffer) && e > it.start.minus(buffer) }
            assertThat(clash).describedAs("$what: a moved item is on a free slot").isFalse()
        }
    }

    // ------------------------------------------------------------------------------------------------ weeks that already break a rule

    private fun startMinute(w: PlanWorkout) = w.start.hour * 60 + w.start.minute

    private fun clash(a: PlanWorkout, b: PlanWorkout) =
        a.date == b.date && startMinute(a) < startMinute(b) + b.minutes && startMinute(b) < startMinute(a) + a.minutes

    /**
     * What an accepted change of [w] in [week] must be on overlap, the past and minutes, written here and not by the code under test
     * ([Guardrails] is not called). Empty: sound. Non-fixed sessions only, so 10 to 120 minutes.
     */
    private fun faults(week: List<PlanWorkout>, w: PlanWorkout, after: PlanWorkout, change: ProposalChange, today: java.time.LocalDate, now: LocalTime, relaxed: Boolean): List<String> {
        if (change.rest) return if (after == w.copy(intensity = Intensity.REST)) emptyList() else listOf("a rest changed more than the intensity")
        val out = mutableListOf<String>()
        if (w.date < today || (w.date == today && w.start <= now)) out += "a session that has started was changed"
        if (after.date < today || (after.date == today && after.start < now)) out += "the changed session is in the past"
        if (after.intensity != Intensity.REST && week.any { it.id != w.id && it.intensity != Intensity.REST && clash(it, after) }) out += "the changed session overlaps another"
        val inRange = after.minutes in 10..120
        // The rules' own fallback may leave minutes that were already out of range, as they were.
        if (!inRange && !(relaxed && after.minutes == w.minutes)) out += "minutes ${after.minutes} were accepted"
        return out
    }

    /** A random week that already breaks a rule: two sessions at once, one that is over, and one with impossible minutes. */
    private fun brokenRandomWeek(random: Random): List<PlanWorkout> {
        val base = randomWeek(random)
        val clashing = workout(day(2), PlannedKind.WALK, start = "17:00", minutes = 60)
        val over = workout(day(0), PlannedKind.RUN, Intensity.EASY, start = "08:00")
        val odd = workout(day(3), PlannedKind.CYCLING, start = "07:00", minutes = if (random.nextBoolean()) 400 else 5)
        return (base + clashing + clashing.copy(kind = PlannedKind.YOGA, start = LocalTime.of(17, 30)) + over + odd)
            .mapIndexed { i, w -> w.copy(id = i + 1L) }
    }

    @Test
    fun `property, over weeks that already break a rule an accepted change overlaps nothing, stays out of the past and keeps its minutes in range`() {
        val today = day(1)
        val now = LocalTime.of(12, 0)
        val g = GuardrailInput(
            weekStart = WEEK, today = today, nowLocal = now, callLevel = null, weekWatch = false, spots = emptyList(), loadRatio = null,
            profile = CoachProfile(), busy = emptyMap(), recipes = emptyMap(),
        )
        var accepted = 0
        var refused = 0
        val found = mutableListOf<String>()
        for (seed in 0 until 600) {
            val random = Random(seed)
            val week = brokenRandomWeek(random)
            for (w in week) {
                repeat(6) {
                    val change = if (random.nextInt(8) == 0) ProposalChange(rest = true) else ProposalChange(
                        start = if (random.nextBoolean()) LocalTime.of(random.nextInt(5, 23), random.nextInt(0, 4) * 15) else null,
                        minutes = if (random.nextInt(3) == 0) random.nextInt(5, 150) else null,
                        intensity = if (random.nextInt(3) == 0) Intensity.EASY else null,
                    )
                    for (relaxed in listOf(false, true)) {
                        if (!ProposalValidator.isValid(week, w.id, change, "ok", AdjustInput(g, null), relaxed = relaxed)) {
                            refused++
                            continue
                        }
                        accepted++
                        val faults = faults(week, w, AdjustTriggers.apply(w, change), change, today, now, relaxed)
                        if (faults.isNotEmpty()) found += "seed $seed, relaxed $relaxed, $w with $change: $faults"
                    }
                }
            }
        }
        assertThat(found.take(5)).isEmpty()
        assertThat(accepted).describedAs("not vacuous").isGreaterThan(1000)
        assertThat(refused).isGreaterThan(1000)
    }

    @Test
    fun `property, over random weeks and changes every stored proposal and every successful accept leaves a sound week`() {
        var stored = 0
        var accepted = 0
        var liveness = 0
        var expiredAfterChange = 0
        val acceptedByKind = mutableMapOf<String, Int>()
        for (seed in 0 until 1200) { // a model's accepted shift or lowering is rare (the random change must also be valid): 1200 seeds give each source its minimum
            val random = Random(seed)
            val week = randomWeek(random)
            val model = FakeLanguageModel { _, _ -> randomChange(random) }
            val w = PlannerWorld(clock = clockAt(monday, "%02d:%02d".format(random.nextInt(5, 21), random.nextInt(0, 4) * 15)), model = model)
            w.enable(CoachProfile(bufferMinutes = random.nextInt(0, 45)))
            val spots = if (random.nextInt(4) == 0) listOf(OpenSpot("knee-left", BodyKind.PAIN, BodySeverity.MODERATE, SuggestionMode.entries[random.nextInt(2) + 1])) else emptyList()
            w.sig.current = signals(
                today = monday, callLevel = listOf(null, CallLevel.REST, CallLevel.EASY, CallLevel.NORMAL, CallLevel.GO)[random.nextInt(5)],
                weekVerdict = if (random.nextInt(4) == 0) WeekVerdict.WATCH else null, energyToday = if (random.nextBoolean()) random.nextInt(1, 6) else null, spots = spots,
            )
            repeat(random.nextInt(0, 4)) {
                val d = day(random.nextInt(0, 2))
                val from = random.nextInt(8, 19)
                busy(w, d, "%02d:00".format(from), "%02d:30".format(from + random.nextInt(1, 3)))
            }
            val planId = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
            w.plans.complete(TEST_USER, planId, content(*week.toTypedArray()), w.clock.now)
            w.plans.accept(TEST_USER, planId, w.clock.now)

            w.adjust.evaluate(TEST_USER)

            val g = w.contexts.guardrails(TEST_USER, WEEK, w.profiles.rows.getValue(TEST_USER), w.sig.current, listOf(monday, day(1)))
            // Liveness: whatever the week looks like (overloaded or not), a pure rest day for a triggered item is always valid.
            val input = AdjustInput(g, w.sig.current.energyToday)
            val items = w.plans.workouts(TEST_USER, planId)
            for (item in items.filter { AdjustTriggers.hits(it, input).isNotEmpty() }) {
                liveness++
                assertThat(ProposalValidator.isValid(items, item.id, ProposalChange(rest = true), "ok", input)).describedAs("seed $seed: rest for ${item.date} ${item.kind}").isTrue()
            }
            // The person's own moves (trigger USER, stored as FALLBACK) on items that have no card.
            val withCard = w.plans.proposals(TEST_USER, planId, ProposalStatus.OPEN).map { it.workoutId }.toSet()
            for (item in items.filter { it.id !in withCard && it.intensity != Intensity.REST }) {
                if (random.nextBoolean()) {
                    try {
                        w.moveService.move(TEST_USER, item.id, day(random.nextInt(0, 7)))
                    } catch (e: PlannerException) {
                        assertThat(e.error).isIn(PlannerError.MOVE_NOT_VALID, PlannerError.PROPOSAL_OPEN)
                    }
                }
            }
            for (p in w.plans.proposals(TEST_USER, planId, ProposalStatus.OPEN)) {
                stored++
                val before = w.plans.workouts(TEST_USER, planId)
                val changed = AdjustTriggers.apply(before.first { it.id == p.workoutId }, p.change)
                assertSound(before, before.map { if (it.id == p.workoutId) changed else it }, p.workoutId, g, "seed $seed stored proposal ${p.change}", relaxed = p.source == PlanSource.FALLBACK && p.trigger != ProposalTrigger.USER)
            }

            // Between the card and the tap the world changes: the call, the spots, the calendar and the clock.
            val later = random.nextInt(0, 4) == 0
            val tapDay = if (later) day(1) else monday
            w.clock.now = instantAt(tapDay, "%02d:%02d".format(random.nextInt(5, 23), random.nextInt(0, 4) * 15))
            val newSpots = if (random.nextInt(3) == 0) listOf(OpenSpot("knee-left", BodyKind.PAIN, BodySeverity.MODERATE, SuggestionMode.entries[random.nextInt(2) + 1])) else emptyList()
            w.sig.current = signals(
                today = tapDay, callLevel = listOf(null, CallLevel.REST, CallLevel.EASY, CallLevel.NORMAL, CallLevel.GO)[random.nextInt(5)],
                weekVerdict = if (random.nextInt(4) == 0) WeekVerdict.WATCH else null, energyToday = w.sig.current.energyToday, spots = newSpots,
            )
            repeat(random.nextInt(0, 4)) {
                val from = random.nextInt(6, 20)
                busy(w, day(random.nextInt(0, 3)), "%02d:00".format(from), "%02d:30".format(from + random.nextInt(1, 3)))
            }
            val profile = w.profiles.rows.getValue(TEST_USER)
            for (p in w.plans.proposals(TEST_USER, planId, ProposalStatus.OPEN)) {
                val before = w.plans.workouts(TEST_USER, planId)
                try {
                    w.proposalService.accept(TEST_USER, p.id)
                } catch (e: PlannerException) {
                    assertThat(e.error).isEqualTo(PlannerError.PROPOSAL_CLOSED)
                    expiredAfterChange++
                    assertThat(w.plans.workouts(TEST_USER, planId)).describedAs("seed $seed: an expired card changes nothing").isEqualTo(before)
                    continue
                }
                accepted++
                val after = w.plans.workouts(TEST_USER, planId)
                val kind = when {
                    p.trigger == ProposalTrigger.USER -> "user move"
                    p.change.rest -> "rest"
                    p.change.start != null || p.change.date != null -> "shift ${p.source}"
                    else -> "lowered ${p.source}"
                }
                acceptedByKind.merge(kind, 1, Int::plus)
                assertAcceptedItem(w, p, before.first { it.id == p.workoutId }, after.first { it.id == p.workoutId }, after, profile, "seed $seed accepted $kind ${p.change}")
                val gNow = w.contexts.guardrails(TEST_USER, WEEK, profile, w.sig.current, listOf(tapDay, day(1)))
                // A strict accept (a model's, the chat's, the person's move) leaves the changed item clean; the rules' fallback is judged by the checks above.
                val relaxedSource = p.source == PlanSource.FALLBACK && p.trigger != ProposalTrigger.USER
                assertSound(before, after, p.workoutId, gNow, "seed $seed accepted proposal ${p.change}", judgeItem = !relaxedSource && !p.change.rest)
            }
        }
        assertThat(acceptedByKind.keys).describedAs("every kind of change was accepted, per source")
            .containsExactlyInAnyOrder("rest", "user move", "shift FALLBACK", "shift MODEL", "lowered FALLBACK", "lowered MODEL")
        assertThat(acceptedByKind.values.min()).describedAs("per kind: $acceptedByKind").isGreaterThanOrEqualTo(3)
        assertThat(expiredAfterChange).describedAs("the changes of the world expired some cards").isGreaterThan(5)
        assertThat(stored).describedAs("the property is not vacuous").isGreaterThan(60)
        assertThat(accepted).isGreaterThan(30)
        assertThat(liveness).describedAs("triggered items were checked").isGreaterThan(60)
    }
}
