package dev.opencoach.core.planner

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.chat.DailyNoteService
import dev.opencoach.core.chat.FakeCoachMessages
import dev.opencoach.core.chat.FakeDailyNotes
import dev.opencoach.core.chat.NoteState
import dev.opencoach.core.chat.QueuedWork
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.MealieSync
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.OverrideSession
import dev.opencoach.core.planner.port.ProposalAnswer
import dev.opencoach.core.planner.port.ProposalAnswer.SKIPPED
import dev.opencoach.core.planner.port.ProposalAnswer.TAKEN
import dev.opencoach.core.planner.port.WeekMessageKind
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0051 H16, H19, H21, H24 and H25: what is served, the evening note that stays away for it, and the person's three answers. */
class WeekMessageServiceTest {
    private val sundayNight = instantAt(SUNDAY, "18:00")
    private val basketball = FixedSession(DayOfWeek.TUESDAY, LocalTime.of(19, 0), 60, PlannedKind.BASKETBALL, Intensity.HARD, "Basketbal")
    private val soup = PlanMeal(date = day(1), slot = MealSlot.DINNER, recipeId = "r-soup", recipeName = "Linzensoep", kcalPerServing = null, servings = 2)

    private fun world() = PlannerWorld(clock = clockAt(SUNDAY, "18:00")).apply { helpYes() }

    /** What the job leaves behind for [WEEK]: a draft with a row that counts. */
    private fun PlannerWorld.proposal(vararg meals: PlanMeal): Long {
        val id = checkNotNull(plans.createGenerating(user, WEEK, clock.now))
        rows.save(user, WEEK, WeekMessageKind.PROPOSAL, id, clock.now)
        plans.complete(user, id, content(workout(day(1)), workout(day(3), PlannedKind.STRENGTH), meals = meals.toList()), clock.now)
        return id
    }

    private fun PlannerWorld.served() = view.week(user, WEEK).message
    private fun PlannerWorld.status(id: Long) = plans.plan(user, id)?.status

    /** An answer: the line it leaves on the card, which its undo names, and the [tap] itself. */
    private class Answer(val name: String, val line: ProposalAnswer, val tap: PlannerWorld.(Long) -> Unit)

    private val answers = listOf(
        Answer("taken", TAKEN) { planner.accept(user, it) },
        Answer("skipped", SKIPPED) { messages.skip(user, it) },
        Answer("thrown away in Week", SKIPPED) { planner.discard(user, it) },
    )

    private fun error(expected: PlannerError, call: () -> Unit) {
        assertThatThrownBy(call).isInstanceOf(PlannerException::class.java).matches { (it as PlannerException).error == expected }
    }

    // ------------------------------------------------------------------------------------------------ served

    @Test
    fun `a proposal is served on Sunday for next week and on Monday until midnight, on no other day and for no other week`() {
        val w = world()
        val id = w.proposal()
        assertThat(w.served()).isEqualTo(WeekMessage(WeekMessageKind.PROPOSAL, WeekMessageState.OPEN, id, null, sundayNight))
        assertThat(w.view.week(TEST_USER, WEEK.minusDays(7)).message).describedAs("this week, on Sunday").isNull()
        w.clock.now = instantAt(WEEK, "23:59")
        assertThat(w.served()?.state).describedAs("Monday 23:59").isEqualTo(WeekMessageState.OPEN)
        assertThat(w.view.week(TEST_USER, WEEK.plusDays(7)).message).describedAs("next week, on Monday").isNull()
        w.clock.now = instantAt(day(1), "00:00")
        assertThat(w.served()).describedAs("Tuesday 00:00").isNull()
        assertThat(w.view.week(TEST_USER, WEEK).sundayPlanId).describedAs("the draft stays the Sunday one").isEqualTo(id)
        w.clock.now = instantAt(SUNDAY.minusDays(1), "18:00")
        assertThat(w.served()).describedAs("Saturday").isNull()
    }

    /** The service skips its reads on the other days; the rule itself says no as well, for whoever asks it without that shortcut. */
    @Test
    fun `the rule itself knows the week and the two days, whatever else it is given`() {
        val w = world()
        w.proposal()
        fun servedOn(today: LocalDate, weekStart: LocalDate = WEEK) = WeekMessage.served(
            MessageFacts(weekStart, today, ZONE, w.help.state(TEST_USER), w.rows.find(TEST_USER, WEEK), w.plans.plansOfWeek(TEST_USER, WEEK), { 0 }, { emptyList() }),
        )
        assertThat((-7..7).filter { servedOn(day(it)) != null }).describedAs("days from the week's Monday").containsExactly(-1, 0)
        assertThat(servedOn(SUNDAY, weekStart = WEEK.minusDays(7))).isNull()
        assertThat(servedOn(WEEK, weekStart = WEEK.plusDays(7))).isNull()
    }

    @Test
    fun `help off or Weekplan off takes the message away and leaves the proposal`() {
        val w = world()
        val id = w.proposal()
        val row = w.functions.rows.getValue(TEST_USER)
        w.functions.rows[TEST_USER] = row.copy(planningOn = false)
        assertThat(w.served()).isNull()
        assertThat(w.status(id)).isEqualTo(PlanStatus.DRAFT)
        assertThat(w.view.week(TEST_USER, WEEK).sundayPlanId).describedAs("no door for it either").isEqualTo(id)
        w.functions.rows[TEST_USER] = row.copy(active = row.active.copy(week = false))
        assertThat(w.served()).isNull()
        w.functions.rows[TEST_USER] = row
        assertThat(w.served()).describedAs("put back").isNotNull()
    }

    @Test
    fun `TAKEN and SKIPPED are said on the day of the answer only`() {
        val taken = world()
        val a = taken.proposal()
        taken.planner.accept(TEST_USER, a)
        assertThat(taken.served()).matches { it?.state == WeekMessageState.TAKEN && it.planId == a }
        val skipped = world()
        val b = skipped.proposal()
        assertThat(skipped.messages.skip(TEST_USER, b)).isTrue()
        assertThat(skipped.served()).matches { it?.state == WeekMessageState.SKIPPED && it.planId == b }

        for (w in listOf(taken, skipped)) {
            w.clock.now = instantAt(WEEK, "00:00")
            assertThat(w.served()).describedAs("the next day").isNull()
        }
    }

    @Test
    fun `a proposal that was skipped goes when the person makes a plan themself, a taken one says nothing about another plan`() {
        val w = world()
        w.messages.skip(TEST_USER, w.proposal())
        val own = w.planner.startDraft(TEST_USER, WEEK, null)
        assertThat(w.served()).describedAs("their own is being made").isNull()
        w.plans.fail(TEST_USER, own, w.clock.now)
        assertThat(w.served()?.state).describedAs("a failed plan is no plan").isEqualTo(WeekMessageState.SKIPPED)

        val replaced = world()
        replaced.planner.accept(TEST_USER, replaced.proposal())
        val second = replaced.planner.startDraft(TEST_USER, WEEK, null)
        replaced.plans.complete(TEST_USER, second, content(workout(day(2))), replaced.clock.now)
        replaced.planner.accept(TEST_USER, second)
        assertThat(replaced.served()).describedAs("the proposal is archived").isNull()
    }

    @Test
    fun `EMPTY goes with an own plan or a fixed session, FIXED with an own plan or when every session is skipped`() {
        val empty = world()
        empty.rows.save(TEST_USER, WEEK, WeekMessageKind.EMPTY, null, sundayNight)
        assertThat(empty.served()?.kind).isEqualTo(WeekMessageKind.EMPTY)
        empty.overrides.addExtra(TEST_USER, day(2), OverrideSession(PlannedKind.RUN, "Los", Intensity.EASY, LocalTime.of(18, 0), 30), null, sundayNight, SUNDAY)
        assertThat(empty.served()?.kind).describedAs("a one-off session is not a fixed one").isEqualTo(WeekMessageKind.EMPTY)
        empty.profiles.rows[TEST_USER] = CoachProfile(fixedSessions = listOf(basketball))
        assertThat(empty.served()).isNull()
        empty.profiles.rows.clear()
        empty.planner.startDraft(TEST_USER, WEEK, null)
        assertThat(empty.served()).isNull()

        val fixed = world()
        fixed.profiles.rows[TEST_USER] = CoachProfile(fixedSessions = listOf(basketball))
        fixed.rows.save(TEST_USER, WEEK, WeekMessageKind.FIXED, null, sundayNight)
        assertThat(fixed.served()?.fixedCount).isEqualTo(1)
        fixed.overrides.markFixed(TEST_USER, day(1), LocalTime.of(19, 0), WorkoutStatus.SKIPPED, sundayNight, SUNDAY)
        assertThat(fixed.served()).describedAs("the only one is skipped").isNull()
        assertThat(fixed.messages.replacesNote(TEST_USER)).isFalse()
    }

    @Test
    fun `the row of a plan that never became a draft counts for nothing`() {
        val w = world()
        val id = checkNotNull(w.plans.createGenerating(TEST_USER, WEEK, w.clock.now))
        w.rows.save(TEST_USER, WEEK, WeekMessageKind.PROPOSAL, id, w.clock.now)
        for (step in listOf("GENERATING" to { }, "FAILED" to { w.plans.fail(TEST_USER, id, w.clock.now) }, "DISCARDED" to { w.planner.discard(TEST_USER, id) })) {
            step.second()
            assertThat(w.served()).describedAs(step.first).isNull()
            error(PlannerError.PLAN_NOT_FOUND) { w.messages.skip(TEST_USER, id) }
            error(PlannerError.PLAN_NOT_FOUND) { w.messages.looked(TEST_USER, id) }
            error(PlannerError.PLAN_NOT_FOUND) { w.messages.reopen(TEST_USER, id, TAKEN) }
        }
    }

    // ------------------------------------------------------------------------------------------------ the evening note (H21)

    private inner class Note(val w: PlannerWorld) {
        val notes = FakeDailyNotes()
        val work = QueuedWork()
        val service = DailyNoteService(w.profiles, notes, FakeCoachMessages(), w.workouts, w.contexts, w.sig, w.models, work, w.clock, ZONE, weekMessages = w.messages)
    }

    private fun noteWorld(model: FakeLanguageModel) = PlannerWorld(clock = clockAt(SUNDAY, "18:00"), model = model).apply { enable(); helpYes() }

    @Test
    fun `on Sunday evening the note stays away while a message is served and comes back when there is none`() {
        val model = FakeLanguageModel.replying("Fijne avond.")
        val w = noteWorld(model)
        val note = Note(w)
        val id = w.proposal()
        assertThat(note.service.current(TEST_USER).state).isEqualTo(NoteState.NONE)
        assertThat(note.work.queue).describedAs("nothing is even queued").isEmpty()
        w.planner.accept(TEST_USER, id)
        assertThat(note.service.current(TEST_USER).state).describedAs("TAKEN is a message too").isEqualTo(NoteState.NONE)

        w.functions.rows[TEST_USER] = w.functions.rows.getValue(TEST_USER).copy(planningOn = false)
        assertThat(note.service.current(TEST_USER).state).isEqualTo(NoteState.WRITING)
        note.work.runAll()
        assertThat(note.service.current(TEST_USER).state).isEqualTo(NoteState.READY)

        w.functions.rows[TEST_USER] = w.functions.rows.getValue(TEST_USER).copy(planningOn = true)
        assertThat(note.service.current(TEST_USER).state).describedAs("also a stored note stays away").isEqualTo(NoteState.NONE)
    }

    @Test
    fun `on Monday the note and the message stand beside each other`() {
        val w = noteWorld(FakeLanguageModel.replying("Goedemorgen."))
        val note = Note(w)
        w.proposal()
        w.clock.now = instantAt(WEEK, "08:00")
        assertThat(w.served()).isNotNull()
        assertThat(note.service.current(TEST_USER).state).isEqualTo(NoteState.WRITING)
    }

    @Test
    fun `a note asked at 18 00 exactly is not written once the job was first in the queue, and is written when it was first`() {
        val model = FakeLanguageModel.replying("Fijne avond.")
        val late = noteWorld(model)
        val lateNote = Note(late)
        assertThat(lateNote.service.current(TEST_USER).state).isEqualTo(NoteState.WRITING)
        late.proposal() // the job ran before the note's turn
        lateNote.work.runAll()
        assertThat(lateNote.notes.rows).describedAs("nothing stored").isEmpty()
        assertThat(model.requests).describedAs("no model call").isEmpty()
        assertThat(lateNote.service.current(TEST_USER).state).isEqualTo(NoteState.NONE)

        val early = noteWorld(model)
        val earlyNote = Note(early)
        earlyNote.service.current(TEST_USER)
        earlyNote.work.runAll() // the note's turn came first
        assertThat(earlyNote.service.current(TEST_USER).state).isEqualTo(NoteState.READY)
        early.proposal()
        assertThat(earlyNote.service.current(TEST_USER).state).describedAs("seen until the message is served").isEqualTo(NoteState.NONE)
    }

    // ------------------------------------------------------------------------------------------------ skip and looked (H24)

    @Test
    fun `skip discards an open proposal, once, and never a plan that was taken on another device`() {
        val w = world()
        val id = w.proposal()
        assertThat(w.messages.skip(TEST_USER, id)).isTrue()
        assertThat(w.messages.skip(TEST_USER, id)).describedAs("a second tap changes nothing").isFalse()
        assertThat(w.status(id)).isEqualTo(PlanStatus.DISCARDED)

        val other = world()
        val taken = other.proposal()
        other.planner.accept(TEST_USER, taken)
        val item = other.plans.workouts(TEST_USER, taken).first().id
        other.planner.setWorkoutStatus(TEST_USER, item, WorkoutStatus.DONE)
        error(PlannerError.NOT_A_DRAFT) { other.messages.skip(TEST_USER, taken) }
        assertThat(other.status(taken)).isEqualTo(PlanStatus.ACCEPTED)
        assertThat(other.plans.workout(TEST_USER, item)?.workout?.status).describedAs("the mark stays").isEqualTo(WorkoutStatus.DONE)

        val meanwhile = world()
        val raced = meanwhile.proposal()
        meanwhile.plans.beforeDiscardDraft = { meanwhile.planner.accept(TEST_USER, raced) }
        error(PlannerError.NOT_A_DRAFT) { meanwhile.messages.skip(TEST_USER, raced) }
        assertThat(meanwhile.status(raced)).describedAs("the take at the same moment wins").isEqualTo(PlanStatus.ACCEPTED)
    }

    @Test
    fun `the three calls know only a proposal of the person themself`() {
        val w = world()
        val id = w.proposal()
        val own = checkNotNull(w.plans.createGenerating(TEST_USER, WEEK.plusDays(7), w.clock.now)).also { w.plans.complete(TEST_USER, it, content(workout(day(8))), w.clock.now) }
        for ((name, user, plan) in listOf(Triple("somebody else's", OTHER_USER, id), Triple("a plan the person made", TEST_USER, own), Triple("no plan", TEST_USER, 999L))) {
            error(PlannerError.PLAN_NOT_FOUND) { w.messages.skip(user, plan) }
            error(PlannerError.PLAN_NOT_FOUND) { w.messages.looked(user, plan) }
            for (answer in ProposalAnswer.entries) error(PlannerError.PLAN_NOT_FOUND) { w.messages.reopen(user, plan, answer) }
            assertThat(w.status(id)).describedAs(name).isEqualTo(PlanStatus.DRAFT)
            assertThat(w.status(own)).describedAs(name).isEqualTo(PlanStatus.DRAFT)
        }
    }

    @Test
    fun `looked stamps the first time only and changes nothing else`() {
        val w = world()
        val id = w.proposal()
        w.messages.looked(TEST_USER, id)
        w.clock.now = w.clock.now.plusSeconds(60)
        w.messages.looked(TEST_USER, id)
        assertThat(w.rows.find(TEST_USER, WEEK)?.tappedAt).isEqualTo(sundayNight)
        assertThat(w.served()?.state).isEqualTo(WeekMessageState.OPEN)
    }

    // ------------------------------------------------------------------------------------------------ undo (H25)

    @Test
    fun `reopen puts a taken and a skipped proposal back as the open one, and it can be taken again`() {
        for (answer in answers) {
            val name = answer.name
            val w = world()
            val id = w.proposal()
            answer.tap(w, id)
            w.clock.now = w.clock.now.plusSeconds(30)
            assertThat(w.messages.reopen(TEST_USER, id, answer.line)).describedAs(name).isEqualTo(WeekMessageService.Reopened(WEEK, changed = true))
            assertThat(w.plans.plan(TEST_USER, id)).describedAs(name).matches { it?.status == PlanStatus.DRAFT && it.acceptedAt == null && it.mealieSync == MealieSync.NONE && it.source == PlanSource.MODEL }
            assertThat(w.served()?.state).isEqualTo(WeekMessageState.OPEN)
            assertThat(w.rows.find(TEST_USER, WEEK)?.tappedAt).describedAs("an undone answer is not ignored").isEqualTo(w.clock.now)
            for (tapped in ProposalAnswer.entries) { // also on the old line of the other answer: what it asks for is already so
                assertThat(w.messages.reopen(TEST_USER, id, tapped)).describedAs("$name, a double tap on $tapped").isEqualTo(WeekMessageService.Reopened(WEEK, changed = false))
            }
            w.planner.accept(TEST_USER, id)
            assertThat(w.status(id)).isEqualTo(PlanStatus.ACCEPTED)
        }
    }

    @Test
    fun `an old line on another device never takes back a newer answer, and the plan's meals stay in Mealie`() {
        val w = world()
        val id = w.proposal(soup)
        w.messages.skip(TEST_USER, id) // both devices show "Toch bekijken"
        w.messages.reopen(TEST_USER, id, SKIPPED)
        w.planner.afterAccept(TEST_USER, id, w.planner.accept(TEST_USER, id).archivedPlanIds)
        val taken = w.plans.plan(TEST_USER, id)
        assertThat(taken?.mealieSync).isEqualTo(MealieSync.DONE)

        error(PlannerError.NOT_A_DRAFT) { w.messages.reopen(TEST_USER, id, SKIPPED) }

        assertThat(w.plans.plan(TEST_USER, id)).describedAs("taken last, so it stays taken").isEqualTo(taken)
        assertThat(w.served()?.state).isEqualTo(WeekMessageState.TAKEN)
        assertThat(w.plans.meals(TEST_USER, id).single().mealieEntryId).isEqualTo("entry-1")

        // The other way round: an old "Toch niet" on a plan that was skipped after it.
        w.messages.reopen(TEST_USER, id, TAKEN)
        w.messages.skip(TEST_USER, id)
        error(PlannerError.NOT_A_DRAFT) { w.messages.reopen(TEST_USER, id, TAKEN) }
        assertThat(w.served()?.state).isEqualTo(WeekMessageState.SKIPPED)
        w.clock.now = instantAt(WEEK, "00:00")
        error(PlannerError.NOT_A_DRAFT) { w.messages.reopen(TEST_USER, id, TAKEN) } // judged before the day
        error(PlannerError.UNDO_OVER) { w.messages.reopen(TEST_USER, id, SKIPPED) }
    }

    @Test
    fun `reopen is for the local day of the answer only`() {
        for (answer in answers) {
            val w = world()
            val id = w.proposal()
            answer.tap(w, id)
            val status = w.status(id)
            w.clock.now = instantAt(WEEK, "00:00")
            error(PlannerError.UNDO_OVER) { w.messages.reopen(TEST_USER, id, answer.line) }
            assertThat(w.status(id)).isEqualTo(status)
        }
        val archived = world()
        val id = archived.proposal()
        archived.planner.accept(TEST_USER, id)
        val own = archived.planner.startDraft(TEST_USER, WEEK, null)
        archived.plans.complete(TEST_USER, own, content(workout(day(2))), archived.clock.now)
        archived.planner.accept(TEST_USER, own)
        for (line in ProposalAnswer.entries) error(PlannerError.UNDO_OVER) { archived.messages.reopen(TEST_USER, id, line) }
    }

    @Test
    fun `reopen refuses beside another open or accepted plan and puts a FAILED one away`() {
        val w = world()
        val id = w.proposal()
        w.messages.skip(TEST_USER, id)
        val own = w.planner.startDraft(TEST_USER, WEEK, null)
        error(PlannerError.DRAFT_EXISTS) { w.messages.reopen(TEST_USER, id, SKIPPED) }
        w.plans.complete(TEST_USER, own, content(workout(day(2))), w.clock.now)
        error(PlannerError.DRAFT_EXISTS) { w.messages.reopen(TEST_USER, id, SKIPPED) }
        w.planner.accept(TEST_USER, own)
        error(PlannerError.DRAFT_EXISTS) { w.messages.reopen(TEST_USER, id, SKIPPED) }

        val beside = world()
        val second = beside.proposal()
        beside.messages.skip(TEST_USER, second)
        val failed = beside.planner.startDraft(TEST_USER, WEEK, null)
        beside.plans.fail(TEST_USER, failed, beside.clock.now)
        beside.messages.reopen(TEST_USER, second, SKIPPED)
        assertThat(beside.status(failed)).isEqualTo(PlanStatus.DISCARDED)
        assertThat(beside.view.week(TEST_USER, WEEK).draft?.id).describedAs("the week shows this one, not the failed one").isEqualTo(second)
    }

    @Test
    fun `reopen refuses once anything happened to the plan, and what happened stays`() {
        fun proposalOn(w: PlannerWorld, plan: Long, item: Long) = checkNotNull(
            w.plans.insertProposal(w.user, Proposal(0, plan, item, ProposalTrigger.USER, ProposalStatus.OPEN, PlanSource.FALLBACK, ProposalChange(intensity = Intensity.EASY), "", w.clock.now)),
        )
        for ((name, happen) in listOf<Pair<String, PlannerWorld.(Long, Long) -> Unit>>(
            "done" to { _, item -> planner.setWorkoutStatus(user, item, WorkoutStatus.DONE) },
            "skipped" to { _, item -> planner.setWorkoutStatus(user, item, WorkoutStatus.SKIPPED) },
            "an activity" to { _, item -> plans.linkActivity(user, item, 77) },
            "a change accepted" to { plan, item -> plans.acceptProposal(user, proposalOn(this, plan, item), checkNotNull(plans.workout(user, item)).workout.copy(intensity = Intensity.EASY), clock.now) },
            "moved" to { plan, item -> plans.acceptProposal(user, proposalOn(this, plan, item), checkNotNull(plans.workout(user, item)).workout.copy(date = day(4)), clock.now) },
        )) {
            val w = world()
            val id = w.proposal()
            w.planner.accept(TEST_USER, id)
            val item = w.plans.workouts(TEST_USER, id).first().id
            w.happen(id, item)
            val before = w.plans.workouts(TEST_USER, id)
            error(PlannerError.PLAN_IN_USE) { w.messages.reopen(TEST_USER, id, TAKEN) }
            assertThat(w.status(id)).describedAs(name).isEqualTo(PlanStatus.ACCEPTED)
            assertThat(w.plans.workouts(TEST_USER, id)).describedAs(name).isEqualTo(before)
            // thrown away in Week after that: the undo refuses for the same reason, whatever the status
            w.planner.discard(TEST_USER, id)
            error(PlannerError.PLAN_IN_USE) { w.messages.reopen(TEST_USER, id, SKIPPED) }
        }

        val open = world()
        val id = open.proposal()
        open.planner.accept(TEST_USER, id)
        val waiting = proposalOn(open, id, open.plans.workouts(TEST_USER, id).first().id)
        open.messages.reopen(TEST_USER, id, TAKEN)
        assertThat(open.plans.proposal(TEST_USER, waiting)?.status).describedAs("an open change goes with the plan").isEqualTo(ProposalStatus.EXPIRED)
    }

    @Test
    fun `a status that arrives while the plan is put back is refused, and a typed workout is kept without a mark`() {
        val w = world()
        val id = w.proposal()
        w.planner.accept(TEST_USER, id)
        val item = w.plans.workouts(TEST_USER, id).first()
        w.plans.beforeWorkoutWrite = { w.messages.reopen(TEST_USER, id, TAKEN) }
        error(PlannerError.NOT_ACCEPTED) { w.planner.setWorkoutStatus(TEST_USER, item.id, WorkoutStatus.DONE) }
        assertThat(w.plans.workouts(TEST_USER, id)).allMatch { it.status == WorkoutStatus.PLANNED }

        w.plans.beforeWorkoutWrite = {}
        w.planner.accept(TEST_USER, id)
        w.plans.beforeWorkoutWrite = { w.messages.reopen(TEST_USER, id, TAKEN) }
        assertThat(PlanItems(w.plans, w.planner, w.occurrences).markDone(TEST_USER, item.id, item.date)).isFalse()
        assertThat(w.plans.matchWorkout(TEST_USER, item.id, WorkoutStatus.DONE, 77)).describedAs("the automatic match too").isFalse()
    }

    // ------------------------------------------------------------------------------------------------ Mealie never gives a meal twice (H25)

    @Test
    fun `undo removes the meals from Mealie and taking the plan again writes them once more`() {
        val w = world()
        val id = w.proposal(soup, soup.copy(date = day(2)))
        w.planner.afterAccept(TEST_USER, id, w.planner.accept(TEST_USER, id).archivedPlanIds)
        assertThat(w.writer.created).hasSize(2)

        w.messages.reopen(TEST_USER, id, TAKEN)
        w.planner.deleteEntriesOf(TEST_USER, id)
        assertThat(w.writer.deleted).containsExactly("entry-1", "entry-2")
        assertThat(w.plans.meals(TEST_USER, id)).allMatch { it.mealieEntryId == null && it.mealieStatus == MealieSync.NONE }
        w.planner.afterAccept(TEST_USER, id, w.planner.accept(TEST_USER, id).archivedPlanIds)
        assertThat(w.writer.created).hasSize(4)
        assertThat(w.plans.plan(TEST_USER, id)?.mealieSync).isEqualTo(MealieSync.DONE)
    }

    @Test
    fun `with Mealie down during the undo the ids stay and taking the plan again gives no meal twice`() {
        val w = world()
        val id = w.proposal(soup)
        w.planner.afterAccept(TEST_USER, id, w.planner.accept(TEST_USER, id).archivedPlanIds)
        w.writer.deletesFail = true
        w.messages.reopen(TEST_USER, id, TAKEN)
        w.planner.deleteEntriesOf(TEST_USER, id)
        assertThat(w.plans.meals(TEST_USER, id).single().mealieEntryId).describedAs("Mealie still has it").isEqualTo("entry-1")

        w.writer.deletesFail = false
        w.planner.afterAccept(TEST_USER, id, w.planner.accept(TEST_USER, id).archivedPlanIds)
        assertThat(w.writer.created).describedAs("created once in all").hasSize(1)
        assertThat(w.plans.meals(TEST_USER, id).single()).matches { it.mealieEntryId == "entry-1" && it.mealieStatus == MealieSync.DONE }
        assertThat(w.plans.plan(TEST_USER, id)?.mealieSync).isEqualTo(MealieSync.DONE)
    }

    @Test
    fun `an undo while the meals are being written stops the writing and leaves nothing behind`() {
        val w = world()
        val id = w.proposal(soup, soup.copy(date = day(2)))
        w.planner.accept(TEST_USER, id)
        w.writer.afterCreate = { n -> if (n == 1) w.messages.reopen(TEST_USER, id, TAKEN) }
        w.planner.afterAccept(TEST_USER, id, emptyList()) // the sync that was queued
        w.planner.deleteEntriesOf(TEST_USER, id) // the clean-up behind it
        assertThat(w.writer.created).hasSize(1)
        assertThat(w.writer.deleted).containsExactly("entry-1")
        assertThat(w.plans.plan(TEST_USER, id)).matches { it?.status == PlanStatus.DRAFT && it.mealieSync == MealieSync.NONE }
    }

    @Test
    fun `a clean-up that comes after the plan was taken again leaves its meals in Mealie`() {
        val w = world()
        val id = w.proposal(soup)
        w.planner.afterAccept(TEST_USER, id, w.planner.accept(TEST_USER, id).archivedPlanIds)
        w.messages.reopen(TEST_USER, id, TAKEN)
        w.planner.accept(TEST_USER, id) // quicker than the clean-up
        w.planner.deleteEntriesOf(TEST_USER, id)
        w.planner.afterAccept(TEST_USER, id, emptyList())
        assertThat(w.writer.deleted).isEmpty()
        assertThat(w.writer.created).hasSize(1)
    }

    // ------------------------------------------------------------------------------------------------ the coach's text (H30)

    @Test
    fun `the draft prompt says what the text above the week is`() {
        assertThat(PlannerPrompts.draftSystem("nl")).contains("why the week looks like this", "at most two short sentences", "about 110 characters", "no list of the workouts")
    }
}
