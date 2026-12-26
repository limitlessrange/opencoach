package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.BusyInterval
import dev.opencoach.core.profile.CoachProfile
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0021 R44: the person's own move is a USER proposal; the validator, the accept and the expiry. */
class MoveServiceTest {
    private val monday = day(0)

    /** An accepted plan of [items] on [at] of [today]; returns the world and the stored ids in item order. */
    private fun world(vararg items: PlanWorkout, today: LocalDate = monday, at: String = "08:00", accept: Boolean = true): Pair<PlannerWorld, List<Long>> {
        val w = PlannerWorld(clock = clockAt(today, at))
        w.sig.current = signals(today = today, callLevel = CallLevel.GO)
        val id = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, id, content(*items), w.clock.now)
        if (accept) w.plans.accept(TEST_USER, id, w.clock.now)
        return w to w.plans.workouts(TEST_USER, id).map { it.id }
    }

    private fun refused(error: PlannerError, block: () -> Unit) {
        assertThatThrownBy(block).isInstanceOf(PlannerException::class.java).matches { (it as PlannerException).error == error }
    }

    private fun proposalsOf(w: PlannerWorld, workoutId: Long) = w.plans.proposalsOfWorkout(TEST_USER, workoutId)

    @Test
    fun `a move stores a USER proposal with only the date and applies nothing`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN, start = "18:00"))

        val weekStart = w.moveService.move(TEST_USER, ids[0], day(3))

        assertThat(weekStart).isEqualTo(WEEK)
        val p = proposalsOf(w, ids[0]).single()
        assertThat(p.trigger).isEqualTo(ProposalTrigger.USER)
        assertThat(p.status).isEqualTo(ProposalStatus.OPEN)
        assertThat(p.source).isEqualTo(PlanSource.FALLBACK)
        assertThat(p.why).isEmpty()
        assertThat(p.change).isEqualTo(ProposalChange(date = day(3)))
        assertThat(p.createdAt).isEqualTo(w.clock.now)
        val item = w.plans.workout(TEST_USER, ids[0])!!.workout
        assertThat(item.date).isEqualTo(day(1))
        assertThat(item.status).isEqualTo(WorkoutStatus.PLANNED)
    }

    @Test
    fun `a move outside the plan week is refused`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN))
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, ids[0], day(7)) }
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, ids[0], day(-1)) }
        assertThat(proposalsOf(w, ids[0])).isEmpty()
    }

    @Test
    fun `a move to a past day or today after the start is refused`() {
        // Wednesday 12:00: Tuesday is past; today's 11:00 start is passed, the 18:00 one is not.
        val (w, ids) = world(
            workout(day(3), PlannedKind.RUN, start = "18:00"),
            workout(day(4), PlannedKind.RUN, start = "11:00"),
            workout(day(5), PlannedKind.YOGA, Intensity.EASY, start = "18:00"),
            today = day(2), at = "12:00",
        )
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, ids[0], day(1)) }
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, ids[1], day(2)) } // today 11:00 is before now
        w.moveService.move(TEST_USER, ids[2], day(2)) // today 18:00 is still ahead
        assertThat(proposalsOf(w, ids[2]).single().change.date).isEqualTo(day(2))
    }

    @Test
    fun `an item that has started cannot be moved`() {
        val (w, ids) = world(workout(day(2), PlannedKind.RUN, start = "11:00"), today = day(2), at = "12:00")
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, ids[0], day(3)) }
    }

    @Test
    fun `a moved-to day equal to the item's day is refused`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN))
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, ids[0], day(1)) }
    }

    @Test
    fun `a rest item or a done item cannot be moved`() {
        val (w, ids) = world(
            workout(day(1), PlannedKind.MOBILITY, Intensity.REST, start = "18:00"),
            workout(day(2), PlannedKind.RUN, start = "18:00"),
            workout(day(3), PlannedKind.RUN, start = "18:00"),
        )
        w.plans.setWorkoutStatus(TEST_USER, ids[1], WorkoutStatus.DONE)
        w.plans.setWorkoutStatus(TEST_USER, ids[2], WorkoutStatus.SKIPPED)
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, ids[0], day(4)) }
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, ids[1], day(4)) }
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, ids[2], day(4)) }
    }

    @Test
    fun `a fixed session cannot be moved`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN, start = "18:00", fixed = true))
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, ids[0], day(3)) }
        assertThat(proposalsOf(w, ids[0])).isEmpty()
    }

    @Test
    fun `a second open proposal on the item is refused`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN))
        w.moveService.move(TEST_USER, ids[0], day(3))
        refused(PlannerError.PROPOSAL_OPEN) { w.moveService.move(TEST_USER, ids[0], day(4)) }
        assertThat(proposalsOf(w, ids[0])).hasSize(1)
    }

    @Test
    fun `an open proposal answers before the validity of the move`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN))
        w.moveService.move(TEST_USER, ids[0], day(3))
        refused(PlannerError.PROPOSAL_OPEN) { w.moveService.move(TEST_USER, ids[0], day(1)) } // would be MOVE_NOT_VALID alone
    }

    @Test
    fun `an unknown item, an occurrence and a plan that is not accepted are refused as the ADR orders`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN), accept = false)
        refused(PlannerError.NOT_ACCEPTED) { w.moveService.move(TEST_USER, ids[0], day(3)) } // a draft
        refused(PlannerError.NOT_ACCEPTED) { w.moveService.move(TEST_USER, -5, day(3)) } // an occurrence id
        refused(PlannerError.PLANNED_WORKOUT_NOT_FOUND) { w.moveService.move(TEST_USER, 9999, day(3)) }
        refused(PlannerError.PLANNED_WORKOUT_NOT_FOUND) { w.moveService.move(dev.opencoach.core.model.UserId(TEST_USER.value + 1), ids[0], day(3)) }
    }

    @Test
    fun `a move onto a busy time is refused`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN, start = "18:00"))
        w.calendar.intervals += BusyInterval(instantAt(day(3), "17:30"), instantAt(day(3), "19:00"), false)
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, ids[0], day(3)) }
        assertThat(proposalsOf(w, ids[0])).isEmpty()
    }

    // --------------------------------------------------------------------------------------- the validator

    private fun input(w: PlannerWorld) = w.contexts.adjustInput(TEST_USER, WEEK, CoachProfile(), w.sig.current)

    @Test
    fun `a USER move to a free day is valid`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN))
        val week = w.plans.workouts(TEST_USER, w.plans.plansOfWeek(TEST_USER, WEEK).single().id)
        assertThat(ProposalValidator.isValid(week, ids[0], ProposalChange(date = day(3)), "", input(w), allowDate = true)).isTrue()
    }

    @Test
    fun `a move is refused without allowDate`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN))
        val week = w.plans.workouts(TEST_USER, w.plans.plansOfWeek(TEST_USER, WEEK).single().id)
        assertThat(ProposalValidator.isValid(week, ids[0], ProposalChange(date = day(3)), "", input(w))).isFalse()
    }

    @Test
    fun `a move onto a busy time is refused by the validator`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN, start = "18:00"))
        w.calendar.intervals += BusyInterval(instantAt(day(3), "17:30"), instantAt(day(3), "19:00"), false)
        val week = w.plans.workouts(TEST_USER, w.plans.plansOfWeek(TEST_USER, WEEK).single().id)
        assertThat(ProposalValidator.isValid(week, ids[0], ProposalChange(date = day(3)), "", input(w), allowDate = true)).isFalse()
    }

    private fun validMove(w: PlannerWorld, id: Long, to: Int): Boolean {
        val week = w.plans.workouts(TEST_USER, w.plans.plansOfWeek(TEST_USER, WEEK).single().id)
        return ProposalValidator.isValid(week, id, ProposalChange(date = day(to)), "", input(w), allowDate = true)
    }

    @Test
    fun `a move onto the day after a HARD day is refused`() {
        val (w, ids) = world(
            workout(day(1), PlannedKind.RUN, Intensity.HARD),
            workout(day(4), PlannedKind.RUN, Intensity.HARD),
        )
        assertThat(validMove(w, ids[1], 2)).describedAs("the day after the HARD Tuesday").isFalse()
        assertThat(validMove(w, ids[1], 5)).describedAs("a day clear of it").isTrue()
    }

    @Test
    fun `a move onto the last free day is refused`() {
        val (w, ids) = world(
            workout(day(0), PlannedKind.RUN, Intensity.EASY),
            workout(day(1), PlannedKind.RUN, Intensity.EASY),
            workout(day(2), PlannedKind.RUN, Intensity.EASY),
            workout(day(3), PlannedKind.RUN, Intensity.EASY),
            workout(day(4), PlannedKind.RUN, Intensity.EASY),
            workout(day(5), PlannedKind.RUN, Intensity.EASY),
            workout(day(5), PlannedKind.WALK, Intensity.EASY, start = "08:00"),
        )
        // Day 6 is the only free day; the second item of day 5 moves onto it and day 5 stays busy.
        assertThat(validMove(w, ids[6], 6)).isFalse()
    }

    @Test
    fun `a move onto another session's time is refused`() {
        val (w, ids) = world(
            workout(day(1), PlannedKind.RUN, Intensity.EASY, start = "18:00"),
            workout(day(3), PlannedKind.RUN, Intensity.EASY, start = "18:00"),
        )
        assertThat(validMove(w, ids[0], 3)).isFalse()
        assertThat(validMove(w, ids[0], 4)).isTrue()
    }

    /** R45: Tuesday a HARD run (07:00) and a HARD cycling (18:00), Friday a HARD run (18:00); returns the world and the three ids. */
    private fun hardWeek(loadRatio: Double? = null): Triple<PlannerWorld, Long, Long> {
        val (w, ids) = world(
            workout(day(1), PlannedKind.RUN, Intensity.HARD, start = "07:00"),
            workout(day(1), PlannedKind.CYCLING, Intensity.HARD, start = "18:00"),
            workout(day(4), PlannedKind.RUN, Intensity.HARD, start = "18:00"),
        )
        if (loadRatio != null) w.sig.current = signals(today = monday, callLevel = CallLevel.GO, loadRatio = loadRatio)
        val stored = w.plans.workouts(TEST_USER, w.plans.plansOfWeek(TEST_USER, WEEK).single().id)
        assertThat(stored.map { it.id }).containsExactlyElementsOf(ids)
        assertThat(stored.map { it.kind }).containsExactly(PlannedKind.RUN, PlannedKind.CYCLING, PlannedKind.RUN)
        return Triple(w, ids[1], ids[2])
    }

    @Test
    fun `a move that spreads HARD sessions over one more day is refused, also within the weekly limit`() {
        val (w, cycling, fridayRun) = hardWeek()

        assertThat(validMove(w, cycling, 6)).describedAs("cycling to Sunday: Tuesday, Friday, Sunday are three HARD days, two before").isFalse()
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, cycling, day(6)) }
        assertThat(proposalsOf(w, cycling)).isEmpty()

        assertThat(validMove(w, fridayRun, 6)).describedAs("control: Friday's run to Sunday keeps two HARD days").isTrue()
        w.moveService.move(TEST_USER, fridayRun, day(6))
        assertThat(proposalsOf(w, fridayRun).single().change).isEqualTo(ProposalChange(date = day(6)))
    }

    @Test
    fun `a move that adds a HARD day to a week already over its HARD limit is refused`() {
        val (w, cycling, fridayRun) = hardWeek(loadRatio = 2.0)

        assertThat(validMove(w, cycling, 6)).describedAs("cycling to Sunday in a week already over the limit").isFalse()
        refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(TEST_USER, cycling, day(6)) }
        assertThat(proposalsOf(w, cycling)).isEmpty()

        assertThat(validMove(w, fridayRun, 6)).describedAs("control: Friday's run to Sunday, two HARD days before and after").isTrue()
        w.moveService.move(TEST_USER, fridayRun, day(6))
        assertThat(proposalsOf(w, fridayRun).single().change).isEqualTo(ProposalChange(date = day(6)))
    }

    // ------------------------------------------------------------------------------------------ the card

    @Test
    fun `accepting a move sets the date and MOVED`() {
        val (w, ids) = world(workout(day(1), PlannedKind.RUN, start = "18:00"))
        w.moveService.move(TEST_USER, ids[0], day(3))
        val proposal = proposalsOf(w, ids[0]).single()

        val weekStart = w.proposalService.accept(TEST_USER, proposal.id)

        assertThat(weekStart).isEqualTo(WEEK)
        val item = w.plans.workout(TEST_USER, ids[0])!!.workout
        assertThat(item.date).isEqualTo(day(3))
        assertThat(item.start).isEqualTo(LocalTime.parse("18:00"))
        assertThat(item.status).isEqualTo(WorkoutStatus.MOVED)
        assertThat(item.moved).isTrue()
        assertThat(w.plans.proposal(TEST_USER, proposal.id)!!.status).isEqualTo(ProposalStatus.ACCEPTED)
    }

    @Test
    fun `a move made yesterday has expired`() {
        val (w, ids) = world(workout(day(3), PlannedKind.RUN, start = "18:00"))
        w.moveService.move(TEST_USER, ids[0], day(4))
        val proposal = proposalsOf(w, ids[0]).single()
        w.clock.now = instantAt(day(1), "09:00") // the next local day

        refused(PlannerError.PROPOSAL_CLOSED) { w.proposalService.accept(TEST_USER, proposal.id) }

        assertThat(w.plans.proposal(TEST_USER, proposal.id)!!.status).isEqualTo(ProposalStatus.EXPIRED)
        assertThat(w.plans.workout(TEST_USER, ids[0])!!.workout.date).isEqualTo(day(3))
    }

    @Test
    fun `a USER proposal is not expired because no trigger holds`() {
        // Friday's item matches no trigger today or tomorrow: a T-proposal would expire, a USER one lives its day.
        val (w, ids) = world(workout(day(4), PlannedKind.RUN, start = "18:00"))
        w.moveService.move(TEST_USER, ids[0], day(5))

        w.adjust.evaluate(TEST_USER)

        assertThat(proposalsOf(w, ids[0]).single().status).isEqualTo(ProposalStatus.OPEN)
    }

    @Test
    fun `a USER proposal shows in the week view on its day and is hidden the next day`() {
        val (w, ids) = world(workout(day(4), PlannedKind.RUN, start = "18:00"))
        w.moveService.move(TEST_USER, ids[0], day(5))
        assertThat(w.view.week(TEST_USER, WEEK).proposals.map { it.proposal.trigger }).containsExactly(ProposalTrigger.USER)

        w.clock.now = instantAt(day(1), "09:00")
        w.sig.current = signals(today = day(1), callLevel = CallLevel.GO)
        assertThat(w.view.week(TEST_USER, WEEK).proposals).isEmpty()
    }
}
