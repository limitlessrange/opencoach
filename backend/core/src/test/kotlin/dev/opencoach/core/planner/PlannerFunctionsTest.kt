package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.chat.DailyNoteService
import dev.opencoach.core.chat.FakeCoachMessages
import dev.opencoach.core.chat.FakeDailyNotes
import dev.opencoach.core.chat.NoteState
import dev.opencoach.core.chat.NoteView
import dev.opencoach.core.chat.PartOfDay
import dev.opencoach.core.chat.QueuedWork
import dev.opencoach.core.chat.port.DailyNote
import dev.opencoach.core.chat.port.NoteStatus
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.onboarding.ActiveFunctions
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealieSync
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.sync.port.FirstSyncQueries
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * ADR 0033 section 3.3 for what the server starts by itself: the Sunday draft, the adjust proposals, the meals of a plan and Mealie
 * (Weekplan off, Eten off), and ADR 0027 N5: the daily note waits for the first backfill.
 */
class PlannerFunctionsTest {
    private val nextWeek = WEEK.plusDays(7)
    private val allOn = ActiveFunctions.ALL_ON
    private val planJson = """{"focus":"f","workouts":[],"restDays":[],"meals":[{"date":"${day(1)}","slot":"DINNER","recipeId":"r-soup","servings":2}]}"""

    // ------------------------------------------------------------------------------------------------ the Sunday draft

    @Test
    fun `with Weekplan off the Sunday draft skips the user, no plan and no model call`() {
        val model = FakeLanguageModel.replying(planJson)
        val w = PlannerWorld(clock = clockAt(WEEK.plusDays(6), "18:00"), model = model).apply { enable() }
        val sunday = SundayDraftJob(WeekPlannerService(w.plans, w.profiles.changes, w.scopedContexts(allOn.copy(week = false), GarminMode.CONNECTED), w.models, w.writer, w.clock, ZONE), w.profiles, w.plans, w.clock, ZONE, w.scopedContexts(allOn.copy(week = false), GarminMode.CONNECTED))

        assertThat(sunday.run(TEST_USER)).isEqualTo(SundayOutcome.SKIPPED_WEEK_OFF)

        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).isEmpty()
        assertThat(model.requests).isEmpty()
    }

    @Test
    fun `with Weekplan on the same user gets the draft`() {
        val model = FakeLanguageModel.replying(planJson)
        val w = PlannerWorld(clock = clockAt(WEEK.plusDays(6), "18:00"), model = model).apply { enable() }
        val contexts = w.scopedContexts(allOn.copy(food = false, weight = false), GarminMode.PENDING)
        val sunday = SundayDraftJob(WeekPlannerService(w.plans, w.profiles.changes, contexts, w.models, w.writer, w.clock, ZONE), w.profiles, w.plans, w.clock, ZONE, contexts)

        assertThat(sunday.run(TEST_USER)).isEqualTo(SundayOutcome.DRAFTED)
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).hasSize(1)
    }

    // ------------------------------------------------------------------------------------------------ meals and Mealie

    @Test
    fun `with Eten off a draft plans no meals, with Eten on the model's meal stays`() {
        val on = PlannerWorld(model = FakeLanguageModel.replying(planJson)).apply { enable() }
        val off = PlannerWorld(model = FakeLanguageModel.replying(planJson)).apply { enable() }

        val withMeals = WeekPlannerService(on.plans, on.profiles.changes, on.scopedContexts(allOn, GarminMode.CONNECTED), on.models, on.writer, on.clock, ZONE).draft(TEST_USER, WEEK)
        val withoutMeals = WeekPlannerService(off.plans, off.profiles.changes, off.scopedContexts(allOn.copy(food = false), GarminMode.CONNECTED), off.models, off.writer, off.clock, ZONE).draft(TEST_USER, WEEK)

        assertThat(withMeals.meals).describedAs("control: the model's meal is kept while Eten is on").hasSize(1)
        assertThat(withoutMeals.meals).isEmpty()
        assertThat(withoutMeals.source).isEqualTo(PlanSource.MODEL)
    }

    @Test
    fun `with Eten off a fallback draft holds no meals either`() {
        val w = PlannerWorld().apply { enable(); profiles.rows[TEST_USER] = CoachProfile(enabled = false) }
        val content = WeekPlannerService(w.plans, w.profiles.changes, w.scopedContexts(allOn.copy(food = false), GarminMode.CONNECTED), w.models, w.writer, w.clock, ZONE).draft(TEST_USER, WEEK)

        assertThat(content.source).isEqualTo(PlanSource.FALLBACK)
        assertThat(content.meals).isEmpty()
    }

    @Test
    fun `with Eten off nothing is written to Mealie and the stored planned meals stay, on again they are written`() {
        val w = PlannerWorld(model = FakeLanguageModel.replying(planJson)).apply { enable() }
        val on = WeekPlannerService(w.plans, w.profiles.changes, w.scopedContexts(allOn, GarminMode.CONNECTED), w.models, w.writer, w.clock, ZONE)
        val off = WeekPlannerService(w.plans, w.profiles.changes, w.scopedContexts(allOn.copy(food = false), GarminMode.CONNECTED), w.models, w.writer, w.clock, ZONE)
        val id = checkNotNull(w.plans.createGenerating(TEST_USER, WEEK, w.clock.now))
        w.plans.complete(TEST_USER, id, on.draft(TEST_USER, WEEK), w.clock.now)
        val accepted = on.accept(TEST_USER, id)

        off.afterAccept(TEST_USER, id, accepted.archivedPlanIds)

        assertThat(w.writer.created).isEmpty()
        assertThat(w.plans.meals(TEST_USER, id)).hasSize(1).allMatch { it.mealieStatus == MealieSync.PENDING }

        on.syncMeals(TEST_USER, id)

        assertThat(w.writer.created).hasSize(1)
        assertThat(w.plans.plan(TEST_USER, id)?.mealieSync).isEqualTo(MealieSync.DONE)
    }

    // ------------------------------------------------------------------------------------------------ adjust proposals

    private fun adjustWorld(): PlannerWorld = PlannerWorld(model = FakeLanguageModel { _, _ -> error("no model call expected") }).also { w ->
        w.clock.now = instantAt(day(0), "08:00")
        w.sig.current = signals(today = day(0), callLevel = CallLevel.EASY)
        val id = checkNotNull(w.plans.createGenerating(TEST_USER, WEEK, w.clock.now))
        w.plans.complete(TEST_USER, id, content(workout(day(0), intensity = Intensity.HARD, start = "18:00")), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)
    }

    @Test
    fun `with Weekplan off no adjust proposal opens, with it on the same world opens one`() {
        val on = adjustWorld()
        val off = adjustWorld()

        val opened = AdjustService(on.plans, on.profiles, on.scopedContexts(allOn, GarminMode.CONNECTED), on.sig, on.models, on.clock, ZONE).evaluate(TEST_USER)
        val none = AdjustService(off.plans, off.profiles, off.scopedContexts(allOn.copy(week = false), GarminMode.CONNECTED), off.sig, off.models, off.clock, ZONE).evaluate(TEST_USER)

        assertThat(opened).describedAs("control: the trigger holds").isEqualTo(1)
        assertThat(none).isEqualTo(0)
        val planId = off.plans.plansOfWeek(TEST_USER, WEEK).single().id
        assertThat(off.plans.proposals(TEST_USER, planId, ProposalStatus.OPEN)).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ N5: the note waits

    private class NoteFixture(val w: PlannerWorld, val model: FakeLanguageModel, val notes: FakeDailyNotes, val work: QueuedWork, var running: Boolean) {
        val service = DailyNoteService(
            w.profiles, notes, FakeCoachMessages(), w.workouts, w.contexts, w.sig, w.models, work, w.clock, ZONE, firstSync = FirstSyncQueries { running },
        )
    }

    private fun noteFixture(running: Boolean): NoteFixture {
        val model = FakeLanguageModel(ModelStatus.AVAILABLE) { _, _ -> dev.opencoach.core.shared.ModelReply("Rustige start vandaag.", emptyList(), dev.opencoach.core.shared.ModelStop.END) }
        val w = PlannerWorld(model = model).apply { enable() }
        w.clock.now = instantAt(day(0), "08:00")
        w.sig.current = signals(today = day(0))
        return NoteFixture(w, model, FakeDailyNotes(), QueuedWork(), running)
    }

    @Test
    fun `while the first backfill runs the note answers NONE, with no model call, nothing queued and nothing stored`() {
        val f = noteFixture(running = true)

        assertThat(f.service.current(TEST_USER)).isEqualTo(NoteView.NONE)
        f.work.runAll()

        assertThat(f.work.queue).isEmpty()
        assertThat(f.model.requests).isEmpty()
        assertThat(f.notes.rows).isEmpty()
    }

    @Test
    fun `a note stored earlier is not shown while the backfill runs either`() {
        val f = noteFixture(running = true)
        f.notes.rows[Triple(TEST_USER.value, day(0), PartOfDay.MORNING)] = DailyNote(day(0), PartOfDay.MORNING, NoteStatus.READY, "Oud.", instantAt(day(0), "07:00"))

        assertThat(f.service.current(TEST_USER)).isEqualTo(NoteView.NONE)
    }

    @Test
    fun `when the backfill is complete the note is written as before`() {
        val f = noteFixture(running = true)
        assertThat(f.service.current(TEST_USER)).isEqualTo(NoteView.NONE)

        f.running = false

        assertThat(f.service.current(TEST_USER).state).isEqualTo(NoteState.WRITING)
        f.work.runAll()
        assertThat(f.service.current(TEST_USER)).matches { it.state == NoteState.READY && it.text == "Rustige start vandaag." }
    }
}
