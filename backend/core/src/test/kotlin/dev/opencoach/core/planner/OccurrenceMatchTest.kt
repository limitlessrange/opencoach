package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.OverrideSession
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.workout.port.WorkoutQueries
import dev.opencoach.core.workout.WorkoutActivity
import dev.opencoach.core.workout.workout as activity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

private class CountingQueries(private val inner: WorkoutQueries) : WorkoutQueries by inner {
    var reads = 0

    override fun startingBetween(userId: UserId, from: Instant, toExclusive: Instant): List<WorkoutActivity> {
        reads++
        return inner.startingBetween(userId, from, toExclusive)
    }
}

/**
 * ADR 0025 A19 a: occurrence items (`fx:` derived fixed sessions, `ov:` one-offs) are matched to activities at read time with the same
 * DoneMatcher as plan rows; a status the person set wins; an activity is used once. Tuesday 1 December, 22:00, no accepted plan unless said.
 */
class OccurrenceMatchTest {
    private val tuesday = day(1)
    private val basketball = FixedSession(DayOfWeek.TUESDAY, LocalTime.of(21, 0), 90, PlannedKind.BASKETBALL, Intensity.NORMAL, "Basketbal")
    private val profile = CoachProfile(intakeDone = true, fixedSessions = listOf(basketball))

    private fun world(): PlannerWorld = PlannerWorld().also {
        it.clock.now = instantAt(tuesday, "22:00")
        it.sig.current = signals(today = tuesday)
        it.enable(profile)
    }

    private fun PlannerWorld.play(id: Long, type: String, at: String): WorkoutActivity = activity(id, at, typeKey = type).also { workouts.activities += it }

    private fun PlannerWorld.items(): List<PlanWorkout> = view.week(TEST_USER, WEEK).days.first { it.date == tuesday }.workouts

    private fun PlannerWorld.extra(kind: PlannedKind, title: String, start: String) =
        overrides.addExtra(TEST_USER, tuesday, OverrideSession(kind, title, Intensity.NORMAL, LocalTime.parse(start), 50), null, clock.now, WEEK.minusWeeks(8))

    @Test
    fun `a played fixed session of today reads DONE with its activity id`() {
        val w = world()
        w.play(77, "basketball", "2026-12-01T21:05:00Z")

        val item = w.items().single()

        assertThat(item).matches { it.occurrenceId == "fx:2026-12-01:21:00" && it.status == WorkoutStatus.DONE && it.activityId == 77L }
        assertThat(w.view.week(TEST_USER, WEEK).acceptedToday.single()).matches { it.status == WorkoutStatus.DONE && it.activityId == 77L }
    }

    @Test
    fun `a fixed session without a matching activity stays PLANNED, also when another kind was played`() {
        val w = world()
        w.play(77, "running", "2026-12-01T21:05:00Z")

        assertThat(w.items().single()).matches { it.status == WorkoutStatus.PLANNED && it.activityId == null }
    }

    @Test
    fun `a skipped fixed session stays SKIPPED even when an activity matches`() {
        val w = world()
        w.play(77, "basketball", "2026-12-01T21:05:00Z")
        w.overrides.markFixed(TEST_USER, tuesday, LocalTime.of(21, 0), WorkoutStatus.SKIPPED, w.clock.now, WEEK.minusWeeks(8))

        assertThat(w.items().single()).matches { it.status == WorkoutStatus.SKIPPED && it.activityId == null }
    }

    @Test
    fun `an extra matches an activity, but an extra the person marked skipped does not`() {
        val w = world()
        w.extra(PlannedKind.STRENGTH, "Bovenlichaam", "16:30")
        val skipped = w.extra(PlannedKind.RUN, "Duurloop", "08:00")
        w.overrides.setExtraStatus(TEST_USER, skipped.id, WorkoutStatus.SKIPPED)
        w.play(5, "strength_training", "2026-12-01T16:40:00Z")
        w.play(6, "running", "2026-12-01T08:00:00Z")

        val byTitle = w.items().associateBy { it.title }

        assertThat(byTitle.getValue("Bovenlichaam")).matches { it.status == WorkoutStatus.DONE && it.activityId == 5L && it.occurrenceId?.startsWith("ov:") == true }
        assertThat(byTitle.getValue("Duurloop")).matches { it.status == WorkoutStatus.SKIPPED && it.activityId == null }
    }

    @Test
    fun `an activity a plan row holds is not reused by an occurrence, and two occurrences share one activity once`() {
        val w = world()
        val plan = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, plan, content(workout(tuesday, kind = PlannedKind.STRENGTH, start = "10:00", title = "Plan kracht")), w.clock.now)
        w.plans.accept(TEST_USER, plan, w.clock.now)
        w.extra(PlannedKind.STRENGTH, "Extra kracht", "16:30")
        w.extra(PlannedKind.BASKETBALL, "Extra basket 1", "17:00")
        w.extra(PlannedKind.BASKETBALL, "Extra basket 2", "18:00")
        w.play(1, "strength_training", "2026-12-01T10:00:00Z")
        w.play(2, "basketball", "2026-12-01T17:30:00Z")

        val byTitle = w.items().associateBy { it.title }

        // The plan row (earlier in the day) takes the only strength activity; the extra stays planned.
        assertThat(byTitle.getValue("Extra kracht")).matches { it.status == WorkoutStatus.PLANNED && it.activityId == null }
        assertThat(byTitle.getValue("Extra basket 1")).matches { it.status == WorkoutStatus.DONE && it.activityId == 2L }
        assertThat(byTitle.getValue("Extra basket 2")).matches { it.status == WorkoutStatus.PLANNED && it.activityId == null }
    }

    @Test
    fun `an activity of a plan row that the person set by hand is not offered to an occurrence`() {
        val w = world()
        val plan = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, plan, content(workout(tuesday, kind = PlannedKind.BASKETBALL, start = "10:00", title = "Plan basket")), w.clock.now)
        w.plans.accept(TEST_USER, plan, w.clock.now)
        val row = w.plans.workouts(TEST_USER, plan).single()
        w.plans.matchWorkout(TEST_USER, row.id, WorkoutStatus.DONE, 9L)
        w.extra(PlannedKind.BASKETBALL, "Extra basket", "21:00")
        w.play(9, "basketball", "2026-12-01T10:00:00Z")

        assertThat(w.items().single { it.title == "Extra basket" }).matches { it.status == WorkoutStatus.PLANNED && it.activityId == null }
    }

    @Test
    fun `the coach's context lists the played fixed session as DONE, like the week view`() {
        val w = world()
        w.play(77, "basketball", "2026-12-01T21:05:00Z")

        val fromContext = w.contexts.context(TEST_USER, WEEK, profile, w.sig.current, withSessions = true).sessions.orEmpty().single { it.date == tuesday }

        assertThat(fromContext).matches { it.status == WorkoutStatus.DONE && it.activityId == 77L && it.occurrenceId == "fx:2026-12-01:21:00" }
        assertThat(fromContext).isEqualTo(w.items().single())
        assertThat(CoachContext.sessionJson(fromContext)["status"]).isEqualTo("DONE")
    }

    @Test
    fun `the week view reads the activities once, however many occurrence items there are`() {
        val w = world()
        w.extra(PlannedKind.STRENGTH, "A", "08:00")
        w.extra(PlannedKind.RUN, "B", "09:00")
        w.extra(PlannedKind.WALK, "C", "10:00")
        val counting = CountingQueries(w.workouts)
        val sessions = WeekSessions(w.plans, w.overrides, counting, ZONE) { LocalDate.now(w.clock.withZone(ZONE)) }

        sessions.week(TEST_USER, WEEK, profile)

        assertThat(counting.reads).isEqualTo(1)
    }

    @Test
    fun `WeekViewService week makes one activity read in total, and none for a future week or a week without a matchable item`() {
        val w = world()
        w.extra(PlannedKind.STRENGTH, "A", "08:00")
        w.extra(PlannedKind.RUN, "B", "09:00")
        val counting = CountingQueries(w.workouts)
        val sessions = WeekSessions(w.plans, w.overrides, counting, ZONE) { LocalDate.now(w.clock.withZone(ZONE)) }
        val view = WeekViewService(w.plans, w.profiles, w.checkins, w.contexts, w.sig, w.coachStatus, w.clock, ZONE, overrides = w.overrides, sessions = sessions)

        view.week(TEST_USER, WEEK)
        assertThat(counting.reads).describedAs("this week").isEqualTo(1)

        view.week(TEST_USER, WEEK.plusWeeks(1))
        assertThat(counting.reads).describedAs("a future week: nothing is due").isEqualTo(1)

        w.overrides.markFixed(TEST_USER, tuesday, LocalTime.of(21, 0), WorkoutStatus.SKIPPED, w.clock.now, WEEK.minusWeeks(8))
        w.overrides.rows.removeIf { it.second.kind == dev.opencoach.core.planner.port.OverrideKind.EXTRA }
        counting.reads = 0
        view.week(TEST_USER, WEEK)
        assertThat(counting.reads).describedAs("only a skipped fixed session: nothing to match").isZero()
    }

    @Test
    fun `an occurrence that starts earlier than a DONE plan row of the same kind does not take that row's activity`() {
        val w = world()
        val plan = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, plan, content(workout(tuesday, kind = PlannedKind.STRENGTH, start = "10:00", title = "Plan kracht")), w.clock.now)
        w.plans.accept(TEST_USER, plan, w.clock.now)
        w.plans.matchWorkout(TEST_USER, w.plans.workouts(TEST_USER, plan).single().id, WorkoutStatus.DONE, 1L) // as PlanTracker does: DONE, not manual
        w.extra(PlannedKind.STRENGTH, "Extra vroeg", "08:00")
        w.play(1, "strength_training", "2026-12-01T10:00:00Z")

        val byTitle = w.items().associateBy { it.title }

        assertThat(byTitle.getValue("Plan kracht")).matches { it.status == WorkoutStatus.DONE && it.activityId == 1L }
        assertThat(byTitle.getValue("Extra vroeg")).matches { it.status == WorkoutStatus.PLANNED && it.activityId == null }
    }

    @Test
    fun `toMatchActivity reads the local date from the start instant in the zone, near local midnight, when startTimeLocal is missing`() {
        val amsterdam = java.time.ZoneId.of("Europe/Amsterdam")
        // 23:30 UTC on 1 December is 00:30 on 2 December in Amsterdam (UTC+1).
        val late = activity(3, "2026-12-01T23:30:00Z", typeKey = "basketball").copy(startTimeLocal = null)

        assertThat(late.toMatchActivity(amsterdam)).isEqualTo(MatchActivity(3, LocalDate.parse("2026-12-02"), "basketball", LocalTime.of(0, 30)))
        assertThat(late.copy(startTimeLocal = java.time.LocalDateTime.parse("2026-12-01T22:00:00")).toMatchActivity(amsterdam))
            .describedAs("startTimeLocal wins when present").isEqualTo(MatchActivity(3, LocalDate.parse("2026-12-01"), "basketball", LocalTime.of(22, 0)))
    }
}
