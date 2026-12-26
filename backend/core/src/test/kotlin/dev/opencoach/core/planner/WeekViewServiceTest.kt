package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.checkin.CheckIn
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.planner.port.BusyInterval
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.profile.InvalidProfileException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalTime

/** `GET /api/week` (ADR 0021 section 9, R4, R6) as core types, plus the small pure helpers of the planner. */
class WeekViewServiceTest {
    private fun world() = PlannerWorld(clock = clockAt(day(1), "08:00"), model = FakeLanguageModel { _, _ -> error("no model") })

    private fun plan(w: PlannerWorld, status: PlanStatus, vararg items: PlanWorkout): Long {
        val id = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        when (status) {
            PlanStatus.GENERATING -> Unit
            PlanStatus.FAILED -> w.plans.fail(TEST_USER, id, w.clock.now)
            else -> {
                w.plans.complete(TEST_USER, id, content(*items), w.clock.now)
                if (status == PlanStatus.ACCEPTED) w.plans.accept(TEST_USER, id, w.clock.now)
            }
        }
        return id
    }

    /** Weigh-ins on [dates]; [asked] counts the reads. */
    private class WeighIns(private val dates: List<java.time.LocalDate>) : dev.opencoach.core.weight.port.WeightQueries {
        var asked = 0
        override fun readings(userId: dev.opencoach.core.model.UserId, from: java.time.LocalDate, to: java.time.LocalDate): List<dev.opencoach.core.weight.port.WeightReading> {
            asked++
            return dates.filter { it in from..to }.map { dev.opencoach.core.weight.port.WeightReading(instantAt(it, "07:00"), it, 80.0) }
        }
        override fun latest(userId: dev.opencoach.core.model.UserId, upTo: java.time.LocalDate) = null
        override fun garminGoalGrams(userId: dev.opencoach.core.model.UserId): Double? = null
    }

    private fun weighView(w: PlannerWorld, weighIns: WeighIns) =
        WeekViewService(w.plans, w.profiles, w.checkins, w.contexts, w.sig, w.coachStatus, w.clock, ZONE, overrides = w.overrides, sessions = w.sessions, weighIns = weighIns)

    @Test
    fun `F25 2 each day of the weigh plan is PLANNED or DONE by a Garmin weigh-in of that date, every other day null, a missed day stays PLANNED`() {
        val w = PlannerWorld(clock = clockAt(day(3), "20:00"), model = FakeLanguageModel { _, _ -> error("no model") }) // Thursday evening
        w.profiles.rows[TEST_USER] = CoachProfile(weighDays = setOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.WEDNESDAY, java.time.DayOfWeek.SATURDAY))
        val weighIns = WeighIns(listOf(day(0), day(1))) // Monday (planned) and Tuesday (not planned)

        val days = weighView(w, weighIns).week(TEST_USER, WEEK).days

        assertThat(days.map { it.weighIn }).describedAs("Mon..Sun, the view NONE (no week plan)").containsExactly(
            dev.opencoach.core.weight.WeighInState.DONE, null, dev.opencoach.core.weight.WeighInState.PLANNED, null,
            null, dev.opencoach.core.weight.WeighInState.PLANNED, null,
        )
        assertThat(weighIns.asked).describedAs("one read for the week").isEqualTo(1)
    }

    @Test
    fun `F25 2 without a weigh plan no day has a weigh-in line and no weigh-in is read`() {
        val w = PlannerWorld(clock = clockAt(day(1), "08:00"), model = FakeLanguageModel { _, _ -> error("no model") })
        w.profiles.rows[TEST_USER] = CoachProfile()
        val weighIns = WeighIns(listOf(day(0)))

        assertThat(weighView(w, weighIns).week(TEST_USER, WEEK).days.map { it.weighIn }).containsOnlyNulls()
        assertThat(weighIns.asked).isZero()
    }

    @Test
    fun `F25 2 the weigh state follows a single pure rule`() {
        val plan = setOf(java.time.DayOfWeek.WEDNESDAY)
        val wednesday = day(2)
        assertThat(dev.opencoach.core.weight.WeighDays.state(wednesday, plan, emptySet())).isEqualTo(dev.opencoach.core.weight.WeighInState.PLANNED)
        assertThat(dev.opencoach.core.weight.WeighDays.state(wednesday, plan, setOf(wednesday))).isEqualTo(dev.opencoach.core.weight.WeighInState.DONE)
        assertThat(dev.opencoach.core.weight.WeighDays.state(day(1), plan, setOf(day(1)))).describedAs("weighed on an unplanned day").isNull()
        assertThat(dev.opencoach.core.weight.WeighDays.state(wednesday, emptySet(), setOf(wednesday))).isNull()
    }

    @Test
    fun `reading a week writes nothing unless it holds a GENERATING plan old enough to be stale`() {
        val w = world()
        w.view.week(TEST_USER, WEEK)
        assertThat(w.plans.failStaleCalls).describedAs("no plan").isZero()

        val id = plan(w, PlanStatus.GENERATING)
        w.plans.markStarted(TEST_USER, id, w.clock.now)
        assertThat(w.view.week(TEST_USER, WEEK).draft?.status).isEqualTo(PlanStatus.GENERATING)
        assertThat(w.plans.failStaleCalls).describedAs("fresh GENERATING plan").isZero()

        w.clock.now = w.clock.now.plus(java.time.Duration.ofDays(1))
        val v = w.view.week(TEST_USER, WEEK)
        assertThat(w.plans.failStaleCalls).describedAs("stale GENERATING plan").isEqualTo(1)
        assertThat(v.draft?.status).describedAs("R25.5: the stale plan is failed on the read path").isEqualTo(PlanStatus.FAILED)
    }

    @Test
    fun `the accepted plan's workouts are read once when the accepted plan is the one shown`() {
        val w = world()
        plan(w, PlanStatus.ACCEPTED, workout(day(1), id = 0))
        val before = w.plans.workoutReads

        val v = w.view.week(TEST_USER, WEEK)

        assertThat(v.view).isEqualTo(WeekViewKind.ACCEPTED)
        assertThat(v.acceptedToday).hasSize(1)
        assertThat(w.plans.workoutReads - before).isEqualTo(1) // was 2: once for the days, once for today and the proposals
    }

    @Test
    fun `a week without a plan has view NONE and always seven days with calendar, check-in and the call on today only`() {
        val w = world()
        w.sig.current = signals(today = day(1), callLevel = CallLevel.NORMAL)
        w.calendar.intervals += BusyInterval(instantAt(day(1), "09:00"), instantAt(day(1), "17:30"), false)
        w.calendar.intervals += BusyInterval(instantAt(day(2), "00:00"), instantAt(day(3), "00:00"), true)
        w.checkins.upsert(TEST_USER, CheckIn(day(1), 4, w.clock.now))

        val v = w.view.week(TEST_USER, WEEK)

        assertThat(v.view).isEqualTo(WeekViewKind.NONE)
        assertThat(v.days).hasSize(7)
        assertThat(v.days[1]).matches { it.busy == listOf(LocalSpan(LocalTime.of(9, 0), LocalTime.of(17, 30))) && it.checkinEnergy == 4 && it.callLevel == CallLevel.NORMAL && !it.allDayBusy }
        assertThat(v.days[2]).matches { it.allDayBusy && it.busy.isEmpty() && it.callLevel == null }
        assertThat(v.days.filter { it.callLevel != null }).hasSize(1)
        assertThat(v.weekEnd).isEqualTo(day(6))
    }

    @Test
    fun `a draft wins the view over an accepted plan, a failed draft too, and the accepted workouts of today stay available`() {
        val w = world()
        val accepted = plan(w, PlanStatus.ACCEPTED, workout(day(1), id = 0), workout(day(3)))
        assertThat(w.view.week(TEST_USER, WEEK)).matches { it.view == WeekViewKind.ACCEPTED && it.draft == null && it.accepted?.id == accepted }

        val draft = plan(w, PlanStatus.DRAFT, workout(day(4)))
        val v = w.view.week(TEST_USER, WEEK)
        assertThat(v).matches { it.view == WeekViewKind.DRAFT && it.draft?.id == draft && it.accepted?.id == accepted }
        assertThat(v.days.flatMap { it.workouts }.map { it.date }).containsExactly(day(4)) // the days show the draft
        assertThat(v.acceptedToday.map { it.date }).containsExactly(day(1)) // R6

        w.plans.discard(TEST_USER, draft, w.clock.now)
        val failed = plan(w, PlanStatus.FAILED)
        assertThat(w.view.week(TEST_USER, WEEK)).matches { it.view == WeekViewKind.DRAFT && it.draft?.status == PlanStatus.FAILED && it.draft.id == failed }
    }

    @Test
    fun `OPEN proposals of the accepted plan come with the workout as it is now, and the coach block follows the seam`() {
        val w = world()
        val id = plan(w, PlanStatus.ACCEPTED, workout(day(1), intensity = Intensity.HARD))
        w.sig.current = signals(today = day(1), callLevel = CallLevel.EASY)
        w.adjust.evaluate(TEST_USER)
        w.enable()

        val v = w.view.week(TEST_USER, WEEK)

        assertThat(v.proposals.single().workout).matches { it.intensity == Intensity.HARD && it.date == day(1) }
        assertThat(v.proposals.single().proposal.planId).isEqualTo(id)
        assertThat(v).matches { it.coachEnabled && it.coachAvailable && it.providerName == "Fake" }
    }

    @Test
    fun `an open proposal the clock already refuses is left out, a lighter one from the start on, a rest from the end on (ADR 0048 R37)`() {
        fun shownAt(date: java.time.LocalDate, time: String, change: ProposalChange, trigger: ProposalTrigger = ProposalTrigger.T1): Boolean {
            val w = PlannerWorld(clock = clockAt(day(1), "08:00"), model = FakeLanguageModel { _, _ -> error("no model") })
            val id = plan(w, PlanStatus.ACCEPTED, workout(day(1), intensity = Intensity.HARD, start = "18:00", minutes = 45))
            val item = w.plans.workouts(TEST_USER, id).single().id
            w.plans.insertProposal(TEST_USER, Proposal(0, id, item, trigger, ProposalStatus.OPEN, PlanSource.FALLBACK, change, "why", w.clock.now))
            w.clock.now = instantAt(date, time)
            val shown = w.view.week(TEST_USER, WEEK).proposals.isNotEmpty()
            assertThat(w.plans.proposals(TEST_USER, id, ProposalStatus.OPEN)).describedAs("the read writes nothing").hasSize(1)
            return shown
        }
        val lighter = ProposalChange(intensity = Intensity.EASY)
        val rest = ProposalChange(rest = true)

        assertThat(shownAt(day(1), "17:59", lighter)).isTrue()
        assertThat(shownAt(day(1), "18:00", lighter)).isFalse()
        assertThat(shownAt(day(1), "18:00", lighter, ProposalTrigger.CHAT)).isFalse()
        assertThat(shownAt(day(1), "18:44", rest)).isTrue()
        assertThat(shownAt(day(1), "18:45", rest)).isFalse()
        assertThat(shownAt(day(2), "06:00", rest)).describedAs("an earlier day's").isFalse()
    }

    @Test
    fun `a week with a generating plan is a draft view without items`() {
        val w = world()
        plan(w, PlanStatus.GENERATING)
        assertThat(w.view.week(TEST_USER, WEEK)).matches { it.view == WeekViewKind.DRAFT && it.draft?.status == PlanStatus.GENERATING && it.days.all { d -> d.workouts.isEmpty() } }
    }

    // ----------------------------------------------------------------------------------- pure helpers

    @Test
    fun `ISO week ids round trip and bad ones are refused`() {
        assertThat(IsoWeeks.id(WEEK)).isEqualTo("2026-W49")
        assertThat(IsoWeeks.parse("2026-W49")).isEqualTo(WEEK)
        assertThat(IsoWeeks.parse("2026-W53")).isEqualTo(java.time.LocalDate.parse("2026-12-28")) // 2026 has 53 ISO weeks
        assertThat(IsoWeeks.parse("2027-W53")).isNull()
        assertThat(listOf("2026-W00", "2026-49", "2026-W5", "x", "2026-W54", "")).allMatch { IsoWeeks.parse(it) == null }
        assertThat(IsoWeeks.mondayOf(java.time.LocalDate.parse("2026-12-06"))).isEqualTo(WEEK)
    }

    @Test
    fun `profile validation refuses out-of-range values and a week of seven fixed weekdays`() {
        fun fixed(day: java.time.DayOfWeek) = FixedSession(day, LocalTime.of(7, 0), 45, PlannedKind.RUN, Intensity.NORMAL, "Rennen")
        assertThat(CoachProfile().validated()).isNotNull()
        val bad = listOf(
            CoachProfile(earliest = LocalTime.of(22, 0)), CoachProfile(bufferMinutes = -1), CoachProfile(sessionsPerWeek = 15), CoachProfile(weightGoalKg = 5.0),
            CoachProfile(language = "fr"), CoachProfile(fixedSessions = java.time.DayOfWeek.entries.map { fixed(it) }),
            CoachProfile(fixedSessions = listOf(fixed(java.time.DayOfWeek.MONDAY).copy(minutes = 5))),
            CoachProfile(fixedSessions = List(3) { fixed(java.time.DayOfWeek.MONDAY) }),
            CoachProfile(mealSlots = listOf(dev.opencoach.core.plan.MealSlot.DINNER, dev.opencoach.core.plan.MealSlot.DINNER)),
            // Two sessions of one weekday that overlap cannot both be planned as given (R24.2).
            CoachProfile(fixedSessions = listOf(fixed(java.time.DayOfWeek.MONDAY), fixed(java.time.DayOfWeek.MONDAY).copy(start = LocalTime.of(7, 30)))),
        )
        bad.forEach { p -> assertThat(runCatching { p.validated() }.exceptionOrNull()).describedAs(p.toString()).isInstanceOf(InvalidProfileException::class.java) }
    }

    @Test
    fun `ADR 0037 S2 the fuelling reference is the profile goal when Garmin also has a goal`() {
        val w = PlannerWorld(clock = clockAt(day(1), "09:00"), model = FakeLanguageModel { _, _ -> error("no model") })
        val sunday = day(6)
        w.enable(CoachProfile(carbGuide = true, weightGoalKg = 80.0, fixedSessions = listOf(FixedSession(sunday.dayOfWeek, LocalTime.of(8, 0), 210, PlannedKind.CYCLING, Intensity.NORMAL, "Lange rit"))))
        val weights = object : dev.opencoach.core.weight.port.WeightQueries {
            override fun readings(userId: dev.opencoach.core.model.UserId, from: java.time.LocalDate, to: java.time.LocalDate) =
                listOf(dev.opencoach.core.weight.port.WeightReading(instantAt(day(0), "07:00"), day(0), 70.0))
            override fun latest(userId: dev.opencoach.core.model.UserId, upTo: java.time.LocalDate) = readings(userId, upTo, upTo).firstOrNull()
            override fun garminGoalGrams(userId: dev.opencoach.core.model.UserId): Double? = 100_000.0
        }
        val view = WeekViewService(
            w.plans, w.profiles, w.checkins, w.contexts, w.sig, w.coachStatus, w.clock, ZONE, overrides = w.overrides, sessions = w.sessions,
            weights = dev.opencoach.core.weight.WeightService(weights, w.clock, ZONE, profileGoalKg = { w.profiles.find(it)?.weightGoalKg }),
        )

        val week = view.week(TEST_USER, WEEK)

        val ride = week.days.single { it.date == sunday }.workouts.single()
        // 1 g/kg of the reference, rounded to 10: the profile's 80 gives 80, Garmin's 100 would give 100
        assertThat(week.fuel.getValue(ride.id).beforeCarbsG).isEqualTo(80)
    }
}
