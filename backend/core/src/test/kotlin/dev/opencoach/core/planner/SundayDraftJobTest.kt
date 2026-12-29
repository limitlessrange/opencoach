package dev.opencoach.core.planner

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FakeLanguageModels
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.StoredFunctions
import dev.opencoach.core.plan.FallbackReason
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.planner.port.BusyInterval
import dev.opencoach.core.planner.port.ProposalAnswer
import dev.opencoach.core.planner.port.WeekMessageKind
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.shared.ModelException
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.workout.workout
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0021 section 3.4 and ADR 0051 H13, H17 to H20: the Sunday job, only for who said yes to "Hulp bij plannen", and the message it leaves. */
class SundayDraftJobTest {
    private val nextWeek = WEEK.plusDays(7)
    private val runDay = WEEK.plusDays(6)
    private val tick = instantAt(runDay, "18:00")
    private val mondayTick = instantAt(nextWeek, "07:00")
    private val planJson = """{"focus":"f","workouts":[{"date":"${nextWeek.plusDays(1)}","kind":"RUN","title":"Run","intensity":"EASY","start":"18:00","minutes":40}],"restDays":[],"meals":[]}"""
    private val model = FakeLanguageModel.replying(planJson)
    private val threeAWeek = CoachProfile(sessionsPerWeek = 3)

    private fun world(answers: FakeLanguageModel = model): PlannerWorld = PlannerWorld(clock = clockAt(runDay, "18:00"), model = answers).also {
        it.models = FakeLanguageModels(answers, perUser = mapOf(OTHER_USER to FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") }))
    }

    /** Said yes yesterday, with the coach on and three trainings a week: the coach makes the plan. */
    private fun coached(answers: FakeLanguageModel = model) = world(answers).apply { enable(threeAWeek); helpYes() }

    private val basketball = FixedSession(DayOfWeek.TUESDAY, LocalTime.of(19, 0), 60, PlannedKind.BASKETBALL, Intensity.HARD, "Basketbal")

    /** Eight runs in the last eight weeks: a usual sport of one a week, which the rules plan places. */
    private fun PlannerWorld.usualRunning(of: UserId = TEST_USER) {
        (1..8).forEach { workouts.of(of).activities += workout(it.toLong(), "${WEEK.minusDays(it * 6L)}T07:00:00Z", "running") }
    }

    private fun PlannerWorld.row(week: LocalDate = nextWeek) = rows.find(user, week)
    private fun PlannerWorld.message(week: LocalDate = nextWeek) = view.week(user, week).message

    @Test
    fun `a user who said yes gets a MODEL draft for next week when the model is available, and one message about it`() {
        val w = coached()
        assertThat(w.sunday.run(TEST_USER, w.clock.now)).isEqualTo(SundayOutcome.DRAFTED)
        val plan = w.plans.plansOfWeek(TEST_USER, nextWeek).single()
        assertThat(plan).matches { it.status == PlanStatus.DRAFT && it.source == PlanSource.MODEL }
        assertThat(w.message()).isEqualTo(WeekMessage(WeekMessageKind.PROPOSAL, WeekMessageState.OPEN, plan.id, null, w.clock.now))
        assertThat(w.view.week(TEST_USER, nextWeek).sundayPlanId).isEqualTo(plan.id)
    }

    @Test
    fun `a user whose own model is not configured gets a FALLBACK draft with the reason`() {
        val w = world().apply { usualRunning(OTHER_USER) }
        w.profiles.rows[OTHER_USER] = CoachProfile(enabled = true, fixedSessions = listOf(basketball))
        w.helpYes(forUser = OTHER_USER)
        assertThat(w.sunday.run(OTHER_USER, w.clock.now)).isEqualTo(SundayOutcome.DRAFTED)
        assertThat(w.plans.plansOfWeek(OTHER_USER, nextWeek).single()).matches { it.source == PlanSource.FALLBACK && it.fallbackReason == FallbackReason.NOT_CONFIGURED }
    }

    @Test
    fun `a user who never answered, said no, or has Weekplan off gets nothing and the model is not called`() {
        val never = world().apply { enable(threeAWeek) }
        assertThat(never.sunday.run(TEST_USER, never.clock.now)).describedAs("never answered, no row").isEqualTo(SundayOutcome.SKIPPED_HELP_OFF)

        val unanswered = coached().apply { functions.rows[user] = functions.rows.getValue(user).copy(planningOn = false, planningChosenAt = null) }
        assertThat(unanswered.sunday.run(TEST_USER, unanswered.clock.now)).describedAs("a row, never answered").isEqualTo(SundayOutcome.SKIPPED_HELP_OFF)

        val no = coached().apply { functions.rows[user] = functions.rows.getValue(user).copy(planningOn = false) }
        assertThat(no.sunday.run(TEST_USER, no.clock.now)).describedAs("answered no").isEqualTo(SundayOutcome.SKIPPED_HELP_OFF)

        val weekOff = world().apply { enable(threeAWeek); helpYes(weekOn = false) }
        assertThat(weekOff.sunday.run(TEST_USER, weekOff.clock.now)).describedAs("yes stored, Weekplan off").isEqualTo(SundayOutcome.SKIPPED_HELP_OFF)

        listOf(never, unanswered, no, weekOff).forEach {
            assertThat(it.plans.plansOfWeek(TEST_USER, nextWeek)).isEmpty()
            assertThat(it.rows.rows).isEmpty()
        }
        assertThat(model.requests).isEmpty()
    }

    @Test
    fun `the answer must be from before the tick of the run, not before this person's turn in the queue`() {
        // The queue reached this person at 18:03; yes came at 18:01.
        val late = world().apply { enable(threeAWeek); clock.now = instantAt(runDay, "18:03"); helpYes(at = instantAt(runDay, "18:01")) }
        assertThat(late.sunday.run(TEST_USER, tick)).describedAs("yes at 18:01, job at 18:03").isEqualTo(SundayOutcome.SKIPPED_HELP_OFF)
        assertThat(late.plans.plansOfWeek(TEST_USER, nextWeek)).isEmpty()
        late.clock.now = mondayTick
        assertThat(late.sunday.runMonday(TEST_USER, mondayTick)).describedAs("the Monday run asks for the Sunday 18:00 before it").isEqualTo(SundayOutcome.SKIPPED_HELP_OFF)
        assertThat(model.requests).isEmpty()

        val early = world().apply { enable(threeAWeek); clock.now = instantAt(runDay, "18:03"); helpYes(at = instantAt(runDay, "17:59")) }
        assertThat(early.sunday.run(TEST_USER, tick)).describedAs("yes at 17:59").isEqualTo(SundayOutcome.DRAFTED)

        val exactly = world().apply { enable(threeAWeek); helpYes(at = tick) }
        assertThat(exactly.sunday.run(TEST_USER, tick)).describedAs("yes at the very tick is not before it").isEqualTo(SundayOutcome.SKIPPED_HELP_OFF)
    }

    @Test
    fun `with the coach off the plan is made from the rules, and with no profile at all too`() {
        val off = world().apply {
            profiles.rows[TEST_USER] = CoachProfile(enabled = false, fixedSessions = listOf(basketball))
            helpYes()
            usualRunning()
        }
        assertThat(off.sunday.run(TEST_USER, off.clock.now)).isEqualTo(SundayOutcome.DRAFTED)
        assertThat(off.plans.plansOfWeek(TEST_USER, nextWeek).single()).matches { it.status == PlanStatus.DRAFT && it.source == PlanSource.FALLBACK && it.fallbackReason == FallbackReason.OFF }

        val noProfile = world().apply { helpYes(); usualRunning() }
        assertThat(noProfile.profiles.rows).isEmpty()
        assertThat(noProfile.sunday.run(TEST_USER, noProfile.clock.now)).isEqualTo(SundayOutcome.DRAFTED)
        val plan = noProfile.plans.plansOfWeek(TEST_USER, nextWeek).single()
        assertThat(plan).matches { it.status == PlanStatus.DRAFT && it.source == PlanSource.FALLBACK }
        assertThat(noProfile.plans.workouts(TEST_USER, plan.id)).isNotEmpty()
        assertThat(model.requests).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ empty, only fixed sessions (H19)

    @Test
    fun `nothing to plan with leaves an EMPTY message, no plan and no model call`() {
        val w = world().apply { enable(); helpYes() } // the coach is on and available, but knows no sport, no fixed session and no number a week
        assertThat(w.sunday.run(TEST_USER, w.clock.now)).isEqualTo(SundayOutcome.EMPTY)
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).isEmpty()
        assertThat(model.requests).isEmpty()
        assertThat(w.message()).isEqualTo(WeekMessage(WeekMessageKind.EMPTY, WeekMessageState.OPEN, null, null, w.clock.now))
        assertThat(w.sunday.runMonday(TEST_USER, mondayTick)).describedAs("the row counts, so Monday does nothing").isEqualTo(SundayOutcome.SKIPPED_MESSAGE_EXISTS)
    }

    @Test
    fun `trainings per week are something to plan with only for the coach, days alone are not`() {
        val withCoach = coached()
        assertThat(withCoach.sunday.run(TEST_USER, tick)).describedAs("the coach can fill three trainings").isEqualTo(SundayOutcome.DRAFTED)
        val coachOff = world().apply { profiles.rows[TEST_USER] = threeAWeek; helpYes() }
        assertThat(coachOff.sunday.run(TEST_USER, tick)).describedAs("the rules place only what somebody does").isEqualTo(SundayOutcome.EMPTY)
        val noModel = world().apply { profiles.rows[OTHER_USER] = threeAWeek.copy(enabled = true); helpYes(forUser = OTHER_USER) }
        assertThat(noModel.sunday.run(OTHER_USER, tick)).describedAs("the coach is on, but cannot answer").isEqualTo(SundayOutcome.EMPTY)
        val zero = world().apply { enable(CoachProfile(sessionsPerWeek = 0)); helpYes() }
        assertThat(zero.sunday.run(TEST_USER, tick)).describedAs("zero trainings").isEqualTo(SundayOutcome.EMPTY)
    }

    @Test
    fun `a rare sport is nothing to plan with, by the same filter as the rules planner`() {
        val w = world().apply {
            helpYes()
            (1..3).forEach { workouts.activities += workout(it.toLong(), "${WEEK.minusDays(it * 6L)}T07:00:00Z", "running") } // 3 in 8 weeks: under 0.5 a week
        }
        assertThat(w.sunday.run(TEST_USER, tick)).isEqualTo(SundayOutcome.EMPTY)
        w.workouts.activities += workout(4, "${WEEK.minusDays(24)}T07:00:00Z", "running") // the fourth: exactly 0.5 a week
        val four = world().apply { helpYes(); workouts.activities += w.workouts.activities }
        assertThat(four.sunday.run(TEST_USER, tick)).isEqualTo(SundayOutcome.DRAFTED)
    }

    @Test
    fun `the coach fails and the rules have nothing either - the end writes EMPTY over the row of the withdrawn proposal`() {
        val w = coached(FakeLanguageModel { _, _ -> throw ModelException.Unavailable("down") })
        assertThat(w.sunday.run(TEST_USER, tick)).isEqualTo(SundayOutcome.EMPTY)
        assertThat(w.row()).matches { it?.kind == WeekMessageKind.EMPTY && it.plan == null }
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).isEmpty()
        assertThat(w.message()?.kind).isEqualTo(WeekMessageKind.EMPTY)
    }

    @Test
    fun `only fixed sessions leave a FIXED message with their number and no draft, one night only too`() {
        val w = world().apply { profiles.rows[TEST_USER] = CoachProfile(fixedSessions = listOf(basketball)); helpYes() }
        assertThat(w.sunday.run(TEST_USER, tick)).isEqualTo(SundayOutcome.FIXED)
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).isEmpty()
        assertThat(w.message()).isEqualTo(WeekMessage(WeekMessageKind.FIXED, WeekMessageState.OPEN, null, 1, tick))
        assertThat(w.view.week(TEST_USER, nextWeek).days.flatMap { it.workouts }).describedAs("the session is still shown").hasSize(1)

        w.profiles.rows[TEST_USER] = CoachProfile(fixedSessions = listOf(basketball, basketball.copy(weekday = DayOfWeek.THURSDAY)))
        assertThat(w.message()?.fixedCount).describedAs("counted at every read").isEqualTo(2)
        w.profiles.rows[TEST_USER] = CoachProfile()
        assertThat(w.message()).describedAs("no fixed session left: nothing to say").isNull()
    }

    @Test
    fun `meals beside only fixed sessions are a proposal`() {
        val withMeal = """{"focus":"f","workouts":[],"restDays":[],"meals":[{"date":"${nextWeek.plusDays(1)}","slot":"DINNER","recipeId":"r-soup","servings":2}]}"""
        val w = world(FakeLanguageModel.replying(withMeal)).apply { enable(CoachProfile(fixedSessions = listOf(basketball))); helpYes() }
        assertThat(w.sunday.run(TEST_USER, tick)).isEqualTo(SundayOutcome.DRAFTED)
        val plan = w.plans.plansOfWeek(TEST_USER, nextWeek).single()
        assertThat(w.plans.workouts(TEST_USER, plan.id)).allMatch { it.fixed }.hasSize(1)
        assertThat(w.message()?.kind).isEqualTo(WeekMessageKind.PROPOSAL)
    }

    @Test
    fun `a week the calendar fills is discarded without a message, with a usual sport and with fixed sessions in the profile`() {
        fun holiday(profile: CoachProfile, sport: Boolean) = world().apply {
            profiles.rows[TEST_USER] = profile
            helpYes()
            if (sport) usualRunning()
            (0L..6L).forEach { calendar.intervals += BusyInterval(nextWeek.plusDays(it).atStartOfDay(ZONE).toInstant(), nextWeek.plusDays(it + 1).atStartOfDay(ZONE).toInstant(), allDay = false) }
        }
        for ((name, w) in listOf("a usual sport" to holiday(CoachProfile(), true), "fixed sessions" to holiday(CoachProfile(fixedSessions = listOf(basketball)), false))) {
            assertThat(w.sunday.run(TEST_USER, tick)).describedAs(name).isEqualTo(SundayOutcome.DISCARDED_NO_WORKOUTS)
            assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).describedAs(name).isEmpty()
            assertThat(w.message()).describedAs("$name: the evening note comes as always").isNull()
            assertThat(w.messages.replacesNote(TEST_USER)).isFalse()
        }

        val emptyFromModel = coached(FakeLanguageModel.replying("""{"focus":"f","workouts":[],"restDays":[],"meals":[]}"""))
        assertThat(emptyFromModel.sunday.run(TEST_USER, tick)).describedAs("the coach saw a reason to plan nothing").isEqualTo(SundayOutcome.DISCARDED_NO_WORKOUTS)
        assertThat(emptyFromModel.message()).isNull()
    }

    @Test
    fun `EMPTY and FIXED are served in two weeks only, the third leaves a row, no message and the evening note, and Monday does nothing`() {
        for ((kind, profile) in listOf(WeekMessageKind.EMPTY to CoachProfile(), WeekMessageKind.FIXED to CoachProfile(fixedSessions = listOf(basketball)))) {
            val w = world().apply { profiles.rows[TEST_USER] = profile; helpYes() }
            val served = (0L..2L).map { weeks ->
                w.clock.now = instantAt(runDay.plusWeeks(weeks), "18:00")
                val week = nextWeek.plusWeeks(weeks)
                w.sunday.run(TEST_USER, w.clock.now)
                assertThat(w.row(week)?.kind).describedAs("$kind, week $weeks: written every time").isEqualTo(kind)
                assertThat(w.messages.replacesNote(TEST_USER)).describedAs("the note follows the message").isEqualTo(w.message(week) != null)
                assertThat(w.sunday.runMonday(TEST_USER, instantAt(week, "07:00"))).isEqualTo(SundayOutcome.SKIPPED_MESSAGE_EXISTS)
                w.message(week)?.kind
            }
            assertThat(served).containsExactly(kind, kind, null)
            // a new yes starts the two again
            w.functions.setPlanning(TEST_USER, true, w.clock.now)
            w.clock.now = instantAt(runDay.plusWeeks(3), "18:00")
            w.sunday.run(TEST_USER, w.clock.now)
            assertThat(w.message(nextWeek.plusWeeks(3))?.kind).describedAs("$kind after a new answer").isEqualTo(kind)
        }
    }

    // ------------------------------------------------------------------------------------------------ the end is one step

    @Test
    fun `a switch flipped inside the model call discards the plan, a repeated yes does not`() {
        lateinit var flip: () -> Unit
        val flipping = FakeLanguageModel { _, _ -> flip(); ModelReply(planJson, emptyList(), ModelStop.END) }

        for ((name, change) in listOf<Pair<String, (StoredFunctions) -> StoredFunctions>>(
            "help turned off" to { it.copy(planningOn = false) },
            "Weekplan turned off" to { it.copy(active = it.active.copy(week = false)) },
        )) {
            val w = coached(flipping)
            flip = { w.functions.rows[TEST_USER] = change(w.functions.rows.getValue(TEST_USER)) }
            assertThat(w.sunday.run(TEST_USER, w.clock.now)).describedAs(name).isEqualTo(SundayOutcome.DISCARDED_HELP_OFF)
            assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).describedAs("$name: nothing left to show").isEmpty()
            assertThat(w.row()?.let(WeekMessage::counts)).describedAs("$name: the plan never was a draft, its row does not count").isFalse()
        }

        val control = coached(flipping)
        flip = { control.functions.rows[TEST_USER] = control.functions.rows.getValue(TEST_USER).copy(planningChosenAt = control.clock.now.plusSeconds(120)) }
        assertThat(control.sunday.run(TEST_USER, control.clock.now)).describedAs("control: yes again during the call").isEqualTo(SundayOutcome.DRAFTED)
        assertThat(control.plans.plansOfWeek(TEST_USER, nextWeek).single().status).isEqualTo(PlanStatus.DRAFT)
    }

    @Test
    fun `while the model works the row and the plan are there, but there is no message and no draft`() {
        lateinit var look: () -> Unit
        val w = coached(FakeLanguageModel { _, _ -> look(); ModelReply(planJson, emptyList(), ModelStop.END) })
        var looked = 0
        look = {
            looked++
            val week = w.view.week(TEST_USER, nextWeek)
            assertThat(week.draft?.status).isEqualTo(PlanStatus.GENERATING)
            assertThat(week.message).isNull()
            assertThat(week.sundayPlanId).describedAs("the clients can tell it is not the person's own draft").isEqualTo(week.draft?.id)
        }
        assertThat(w.sunday.run(TEST_USER, tick)).isEqualTo(SundayOutcome.DRAFTED)
        assertThat(looked).isEqualTo(1)
    }

    @Test
    fun `the message is from the moment the draft was ready, not from the start of the run`() {
        lateinit var work: () -> Unit
        val w = coached(FakeLanguageModel { _, _ -> work(); ModelReply(planJson, emptyList(), ModelStop.END) })
        work = { w.clock.now = tick.plusSeconds(90) }
        w.sunday.run(TEST_USER, tick)
        assertThat(w.message()?.madeAt).isEqualTo(tick.plusSeconds(90))
    }

    @Test
    fun `a plan the person threw away while the coach worked stores nothing`() {
        lateinit var discard: () -> Unit
        val w = coached(FakeLanguageModel { _, _ -> discard(); ModelReply(planJson, emptyList(), ModelStop.END) })
        discard = { w.planner.discard(TEST_USER, w.plans.plansOfWeek(TEST_USER, nextWeek).single().id) }

        assertThat(w.sunday.run(TEST_USER, w.clock.now)).isEqualTo(SundayOutcome.PLAN_GONE)
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).isEmpty()
        assertThat(w.message()).isNull()
    }

    @Test
    fun `a user who has a DRAFT or an ACCEPTED plan for next week is skipped without a row, a FAILED one does not block`() {
        val w = coached()
        val own = checkNotNull(w.plans.createGenerating(TEST_USER, nextWeek, w.clock.now))
        assertThat(w.sunday.run(TEST_USER, tick)).describedAs("GENERATING").isEqualTo(SundayOutcome.SKIPPED_PLAN_EXISTS)
        w.planner.generate(TEST_USER, own)
        assertThat(w.sunday.run(TEST_USER, tick)).describedAs("DRAFT").isEqualTo(SundayOutcome.SKIPPED_PLAN_EXISTS)
        w.planner.accept(TEST_USER, own)
        assertThat(w.sunday.run(TEST_USER, tick)).describedAs("ACCEPTED").isEqualTo(SundayOutcome.SKIPPED_PLAN_EXISTS)
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).hasSize(1)
        assertThat(w.rows.rows).describedAs("the person already planned").isEmpty()

        val failed = coached()
        val id = checkNotNull(failed.plans.createGenerating(TEST_USER, nextWeek, failed.clock.now))
        failed.plans.fail(TEST_USER, id, failed.clock.now)
        assertThat(failed.sunday.run(TEST_USER, failed.clock.now)).isEqualTo(SundayOutcome.DRAFTED)
    }

    @Test
    fun `a second run sends nothing, also when the first proposal was taken, skipped or thrown away`() {
        for ((name, answer) in listOf<Pair<String, PlannerWorld.(Long) -> Unit>>(
            "open" to { },
            "taken" to { planner.accept(user, it) },
            "skipped" to { messages.skip(user, it) },
            "thrown away in Week" to { planner.discard(user, it) },
        )) {
            val w = coached()
            w.sunday.run(TEST_USER, tick)
            w.answer(w.plans.plansOfWeek(TEST_USER, nextWeek).single().id)
            assertThat(w.sunday.run(TEST_USER, tick)).describedAs(name).isEqualTo(SundayOutcome.SKIPPED_MESSAGE_EXISTS)
            assertThat(w.sunday.runMonday(TEST_USER, mondayTick)).describedAs("$name, Monday").isEqualTo(SundayOutcome.SKIPPED_MESSAGE_EXISTS)
        }
    }

    @Test
    fun `a plan that ends FAILED is reported as FAILED and is left alone, and Monday tries once more`() {
        var broken = true
        val w = coached(FakeLanguageModel { _, _ -> if (broken) throw IllegalStateException("boom") else ModelReply(planJson, emptyList(), ModelStop.END) })

        assertThat(w.sunday.run(TEST_USER, w.clock.now)).isEqualTo(SundayOutcome.FAILED)
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek).single().status).isEqualTo(PlanStatus.FAILED)
        assertThat(w.message()).describedAs("nobody is told").isNull()
        assertThat(w.messages.replacesNote(TEST_USER)).describedAs("the note comes as always").isFalse()

        broken = false
        w.clock.now = mondayTick
        assertThat(w.sunday.runMonday(TEST_USER, mondayTick)).isEqualTo(SundayOutcome.DRAFTED)
        assertThat(w.message()).matches { it?.state == WeekMessageState.OPEN && it.madeAt == mondayTick }
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek).single().status).isEqualTo(PlanStatus.DRAFT)
    }

    /** Right after the start, before the coach is asked. A plan that is not marked started is never stale, so it has to be FAILED here or the week stays blocked. */
    @Test
    fun `a database error just after the start ends FAILED, and Monday makes a proposal`() {
        for (call in listOf("plan", "markStarted")) {
            val asked = FakeLanguageModel.replying(planJson)
            val w = coached(asked)
            w.plans.failsOnce = call
            assertThat(w.sunday.run(TEST_USER, tick)).describedAs(call).isEqualTo(SundayOutcome.FAILED)
            assertThat(w.plans.failsOnce).describedAs("$call was reached").isNull()
            assertThat(asked.requests).describedAs(call).isEmpty()
            assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek).single().status).describedAs(call).isEqualTo(PlanStatus.FAILED)
            assertThat(w.message()).describedAs(call).isNull()

            w.clock.now = mondayTick
            assertThat(w.sunday.runMonday(TEST_USER, mondayTick)).describedAs("$call, Monday").isEqualTo(SundayOutcome.DRAFTED)
            assertThat(w.message()?.state).describedAs(call).isEqualTo(WeekMessageState.OPEN)
        }
    }

    @Test
    fun `a plan that waits in a long queue is not stale, and one that ended before its turn asks no coach and stays as it is`() {
        val asked = FakeLanguageModel.replying(planJson)
        val w = coached(asked)
        val waiting = w.planner.startDraft(TEST_USER, nextWeek, null)
        w.clock.now = w.clock.now.plusSeconds(3 * 3600)
        assertThat(w.planner.failStale(TEST_USER)).isZero()
        assertThat(w.plans.plan(TEST_USER, waiting)?.status).isEqualTo(PlanStatus.GENERATING)

        for ((status, end) in listOf<Pair<PlanStatus, PlannerWorld.(Long) -> Unit>>(PlanStatus.DISCARDED to { planner.discard(user, it) }, PlanStatus.FAILED to { plans.fail(user, it, clock.now) })) {
            val ended = coached(asked)
            val id = ended.planner.startDraft(TEST_USER, nextWeek, null)
            ended.end(id)
            ended.planner.generate(TEST_USER, id)
            assertThat(ended.plans.plan(TEST_USER, id)?.status).isEqualTo(status)
        }
        assertThat(asked.requests).isEmpty()
        w.planner.generate(TEST_USER, waiting)
        assertThat(w.plans.plan(TEST_USER, waiting)?.status).describedAs("its turn came").isEqualTo(PlanStatus.DRAFT)
    }

    @Test
    fun `a server that stopped between the start and the end leaves no message and a marked plan, and Monday makes one`() {
        val w = coached()
        val lost = w.planner.startDraft(TEST_USER, nextWeek, null) // H17.7 ran, then the server stopped
        w.rows.save(TEST_USER, nextWeek, WeekMessageKind.PROPOSAL, lost, tick)
        w.plans.markStarted(TEST_USER, lost, tick)
        assertThat(w.message()).isNull()
        assertThat(w.view.week(TEST_USER, nextWeek).sundayPlanId).isEqualTo(lost)

        w.clock.now = mondayTick
        assertThat(w.sunday.runMonday(TEST_USER, mondayTick)).describedAs("the stale plan is failed first").isEqualTo(SundayOutcome.DRAFTED)
        assertThat(w.message()?.planId).isNotNull().isNotEqualTo(lost)
    }

    @Test
    fun `a queue that passes midnight still plans the week after the tick, not the one after the turn`() {
        val w = coached()
        w.clock.now = tick.plusSeconds(6 * 3600 + 1800) // this person's turn comes Monday 00:30

        assertThat(w.sunday.run(TEST_USER, tick)).isEqualTo(SundayOutcome.DRAFTED)
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).hasSize(1)
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek.plusDays(7))).isEmpty()
        assertThat(w.message()).describedAs("on Monday it is about this week").isNotNull()
    }

    @Test
    fun `the plan is for the Monday after today, whichever day the job runs`() {
        val w = PlannerWorld(clock = clockAt(WEEK.plusDays(2), "18:00"), model = model).apply { enable(threeAWeek); helpYes() }
        w.sunday.run(TEST_USER, w.clock.now)
        assertThat(w.plans.plansOfWeek(TEST_USER, nextWeek)).hasSize(1)
    }

    @Test
    fun `two people one after the other each get their own plan and row`() {
        val w = coached().apply { usualRunning(OTHER_USER); profiles.rows[OTHER_USER] = CoachProfile(); helpYes(forUser = OTHER_USER) }
        assertThat(w.sunday.run(TEST_USER, tick)).isEqualTo(SundayOutcome.DRAFTED)
        assertThat(w.sunday.run(OTHER_USER, tick)).isEqualTo(SundayOutcome.DRAFTED)
        val mine = w.view.week(TEST_USER, nextWeek).message?.planId
        val theirs = w.view.week(OTHER_USER, nextWeek).message?.planId
        assertThat(mine).isNotNull().isNotEqualTo(theirs)
        assertThat(theirs).isNotNull()
    }

    // ------------------------------------------------------------------------------------------------ the pause (H20)

    /** Three Sundays in a row whose proposal nobody answers; [between] runs after each, with its plan. */
    private fun PlannerWorld.sundays(count: Int, from: Long = 0, between: PlannerWorld.(Long, Long) -> Unit = { _, _ -> }): List<SundayOutcome> = (from until from + count).map { weeks ->
        clock.now = instantAt(runDay.plusWeeks(weeks), "18:00")
        val outcome = this.sunday.run(user, clock.now)
        rows.find(user, nextWeek.plusWeeks(weeks))?.plan?.id?.let { between(weeks, it) }
        outcome
    }

    /** Answers with a run in the week it is asked about. */
    private fun anyWeek() = FakeLanguageModel { request, _ ->
        val asked = request.messages.filterIsInstance<ModelMessage.User>().first().text
        val monday = checkNotNull(Regex("""\((\d{4}-\d{2}-\d{2}) to""").find(asked)).groupValues[1].let(LocalDate::parse)
        ModelReply(planJson.replace(nextWeek.plusDays(1).toString(), monday.plusDays(1).toString()), emptyList(), ModelStop.END)
    }

    @Test
    fun `three ignored proposals in a row pause the sending with one message of that day, and weer sturen starts again`() {
        val w = coached(anyWeek())
        assertThat(w.sundays(3)).containsOnly(SundayOutcome.DRAFTED)
        assertThat(w.sundays(1, from = 3)).containsExactly(SundayOutcome.PAUSED)
        val fourth = nextWeek.plusWeeks(3)
        assertThat(w.plans.plansOfWeek(TEST_USER, fourth)).describedAs("no plan is made").isEmpty()
        assertThat(w.message(fourth)).isEqualTo(WeekMessage(WeekMessageKind.PAUSE, WeekMessageState.OPEN, null, null, w.clock.now))
        assertThat(w.messages.replacesNote(TEST_USER)).isTrue()

        w.clock.now = instantAt(fourth, "07:00")
        assertThat(w.sunday.runMonday(TEST_USER, w.clock.now)).describedAs("Monday after the pause").isEqualTo(SundayOutcome.SKIPPED_PAUSED)
        assertThat(w.message(fourth)).describedAs("the pause is told on its own day only").isNull()
        assertThat(w.sundays(1, from = 4)).containsExactly(SundayOutcome.SKIPPED_PAUSED)

        w.functions.setPlanning(TEST_USER, true, w.clock.now)
        assertThat(w.sundays(4, from = 5)).describedAs("the three start again").containsExactly(SundayOutcome.DRAFTED, SundayOutcome.DRAFTED, SundayOutcome.DRAFTED, SundayOutcome.PAUSED)
    }

    @Test
    fun `a pause the Monday run sets is seen that Monday`() {
        val w = coached(anyWeek())
        w.sundays(3)
        val monday = nextWeek.plusWeeks(3)
        w.clock.now = instantAt(monday, "07:00") // the server was down on Sunday
        assertThat(w.sunday.runMonday(TEST_USER, w.clock.now)).isEqualTo(SundayOutcome.PAUSED)
        assertThat(w.message(monday)?.kind).isEqualTo(WeekMessageKind.PAUSE)
    }

    @Test
    fun `any answer to the second one breaks the three`() {
        for ((name, answer) in listOf<Pair<String, PlannerWorld.(Long) -> Unit>>(
            "taken" to { planner.accept(user, it) },
            "skipped" to { messages.skip(user, it) },
            "thrown away in Week" to { planner.discard(user, it) },
            "looked" to { messages.looked(user, it) },
            "taken and put back" to { planner.accept(user, it); messages.reopen(user, it, ProposalAnswer.TAKEN) },
        )) {
            val w = coached(anyWeek())
            val outcomes = w.sundays(4) { week, plan -> if (week == 1L) answer(plan) }
            assertThat(outcomes).describedAs(name).containsOnly(SundayOutcome.DRAFTED)
        }
    }

    @Test
    fun `a week without a proposal between them breaks the three - an own plan, and a Sunday the server was down`() {
        val own = coached(anyWeek())
        own.sundays(1)
        own.clock.now = instantAt(runDay.plusWeeks(1), "10:00")
        own.planner.startDraft(TEST_USER, nextWeek.plusWeeks(1), null)
        assertThat(own.sundays(3, from = 1)).containsExactly(SundayOutcome.SKIPPED_PLAN_EXISTS, SundayOutcome.DRAFTED, SundayOutcome.DRAFTED)

        val down = coached(anyWeek())
        down.sundays(1)
        assertThat(down.sundays(3, from = 2)).containsOnly(SundayOutcome.DRAFTED)
        assertThat(down.sundays(1, from = 5)).describedAs("then three in a row").containsExactly(SundayOutcome.PAUSED)
    }

    @Test
    fun `an answer given while the job was about to pause wins`() {
        val w = coached(anyWeek())
        w.sundays(3)
        w.functions.beforePause = { w.functions.setPlanning(TEST_USER, true, w.clock.now) }
        assertThat(w.sundays(1, from = 3)).containsExactly(SundayOutcome.SKIPPED_HELP_OFF)
        assertThat(w.functions.rows.getValue(TEST_USER).planningPausedAt).isNull()
    }
}
