package dev.garmincoach.core.planner

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.bodycoach.SuggestionMode
import dev.garmincoach.core.call.CallLevel
import dev.garmincoach.core.coach.FakeLanguageModel
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.fitness.WeekVerdict
import dev.garmincoach.core.port.BusyInterval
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
    private fun assertSound(before: List<PlanWorkout>, after: List<PlanWorkout>, workoutId: Long, g: GuardrailInput, what: String) {
        val now = Guardrails.check(PlanContent(PlanSource.MODEL, null, "", after, emptyList()), g)
        val old = Guardrails.check(PlanContent(PlanSource.MODEL, null, "", before, emptyList()), g).map(::key).groupingBy { it }.eachCount()
        val index = after.indexOfFirst { it.id == workoutId }
        assertThat(now.filter { it.workout == index }).describedAs("$what: the changed item has no violation").isEmpty()
        val others = now.filter { it.workout != index }.map(::key).groupingBy { it }.eachCount()
        assertThat(others.filter { (k, n) -> n > (old[k] ?: 0) }.keys).describedAs("$what: no new violation anywhere").isEmpty()
    }

    @Test
    fun `property, over random weeks and changes every stored proposal and every successful accept leaves a sound week`() {
        var stored = 0
        var accepted = 0
        var liveness = 0
        for (seed in 0 until 200) {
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
            for (p in w.plans.proposals(TEST_USER, planId, ProposalStatus.OPEN)) {
                stored++
                val before = w.plans.workouts(TEST_USER, planId)
                val changed = AdjustTriggers.apply(before.first { it.id == p.workoutId }, p.change)
                assertSound(before, before.map { if (it.id == p.workoutId) changed else it }, p.workoutId, g, "seed $seed stored proposal ${p.change}")
            }
            for (p in w.plans.proposals(TEST_USER, planId, ProposalStatus.OPEN)) {
                val before = w.plans.workouts(TEST_USER, planId)
                try {
                    w.proposalService.accept(TEST_USER, p.id)
                } catch (e: PlannerException) {
                    assertThat(e.error).isEqualTo(PlannerError.PROPOSAL_CLOSED)
                    continue
                }
                accepted++
                assertSound(before, w.plans.workouts(TEST_USER, planId), p.workoutId, g, "seed $seed accepted proposal ${p.change}")
            }
        }
        assertThat(stored).describedAs("the property is not vacuous").isGreaterThan(60)
        assertThat(accepted).isGreaterThan(30)
        assertThat(liveness).describedAs("triggered items were checked").isGreaterThan(60)
    }
}
