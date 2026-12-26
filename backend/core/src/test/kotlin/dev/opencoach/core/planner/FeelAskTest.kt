package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.manual.FakeManualWorkouts
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import dev.opencoach.core.workout.ManualWorkoutDraft
import dev.opencoach.core.workout.workout
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/** ADR 0027 N6.1: which workout the daily note asks about (pure), and that a manual workout never is one. */
class FeelAskTest {
    private val today = LocalDate.parse("2026-12-02")

    private fun pick(vararg activities: dev.opencoach.core.workout.WorkoutActivity, feels: Set<Long> = emptySet(), asked: Set<Long> = emptySet()) =
        FeelAsk.pick(activities.toList(), feels, asked, today, ZONE)

    @Test
    fun `the newest workout of today or yesterday without a feel is picked`() {
        val yesterdayRun = workout(1, "2026-12-01T07:00:00Z", "running", durationSeconds = 2520.0)
        val todayRide = workout(2, "2026-12-02T06:00:00Z", "cycling", durationSeconds = 3600.0)
        val todayWalk = workout(3, "2026-12-02T07:30:00Z", "walking", durationSeconds = 1800.0)

        assertThat(pick(yesterdayRun)).isEqualTo(FeelAsk(1, "running", "yesterday", 42))
        assertThat(pick(yesterdayRun, todayRide, todayWalk)).isEqualTo(FeelAsk(3, "walking", "today", 30))
        assertThat(pick(todayWalk, todayRide, yesterdayRun, feels = setOf(3L))).describedAs("the walk has a feel: the next newest").isEqualTo(FeelAsk(2, "cycling", "today", 60))
        assertThat(pick()).isNull()
    }

    @Test
    fun `a workout with a feel, a manual workout or one from two days ago is never picked`() {
        val twoDaysAgo = workout(1, "2026-11-30T18:00:00Z", "running")
        val withFeel = workout(2, "2026-12-02T06:00:00Z", "running")
        val tomorrow = workout(4, "2026-12-03T06:00:00Z", "running")

        assertThat(pick(twoDaysAgo, withFeel, tomorrow, feels = setOf(2L))).isNull()

        // A manual workout is not an activity (ADR 0033 A23): the context never offers one, whatever its day and kind.
        val manual = FakeManualWorkouts()
        manual.insert(TEST_USER, ManualWorkoutDraft(today, PlannedKind.RUN, null, 40, Intensity.HARD, null, null), Instant.EPOCH)
        val world = PlannerWorld().apply {
            enable()
            clock.now = instantAt(today, "12:00")
            sig.current = signals(today = today)
        }
        val contexts = PlannerContexts(world.sig, world.calendar, world.recipes, WeightService(NoWeights(), world.clock, ZONE), world.workouts, world.clock, ZONE, manual = manual)
        val ctx = contexts.context(TEST_USER, IsoWeeks.mondayOf(today), world.profiles.rows.getValue(TEST_USER), askedFeelIds = emptySet())

        assertThat(ctx.history).describedAs("the manual workout is in the history").hasSize(1)
        assertThat(ctx.askFeel).isNull()
        assertThat((MiniJson.parse(ctx.toJson()) as Map<*, *>).keys).doesNotContain("askFeel")
    }

    @Test
    fun `a workout asked by another note is not picked again, the same note's rewrite may keep it`() {
        val run = workout(1, "2026-12-02T06:00:00Z", "running")
        val ride = workout(2, "2026-12-01T18:00:00Z", "cycling")

        assertThat(pick(run, ride, asked = setOf(1L))).describedAs("the run was asked by another note: the ride is next").isEqualTo(FeelAsk(2, "cycling", "yesterday", 60))
        assertThat(pick(run, ride, asked = setOf(1L, 2L))).isNull()
        // The caller leaves the ids of the note being rewritten out of `asked` (the repository excludes its own row): it picks the run again.
        assertThat(pick(run, ride, asked = emptySet())?.activityId).isEqualTo(1L)
    }

    @Test
    fun `a rewrite asks about the replaced row's workout again while it has no feel and never about another one`() {
        val run = workout(1, "2026-12-02T06:00:00Z", "running", durationSeconds = 2520.0)
        val ride = workout(2, "2026-12-01T18:00:00Z", "cycling", durationSeconds = 3600.0)

        // The ride was asked about (it was the newest at the time); a newer run arrived since: the rewrite still asks about the ride.
        assertThat(FeelAsk.pick(listOf(run, ride), emptySet(), emptySet(), today, ZONE, replacedAskId = 2L)).isEqualTo(FeelAsk(2, "cycling", "yesterday", 60))
        // Only the replaced workout, even though the run is the newest and unasked.
        assertThat(FeelAsk.pick(listOf(run, ride), emptySet(), emptySet(), today, ZONE, replacedAskId = 2L)?.activityId).isNotEqualTo(1L)
    }

    @Test
    fun `a rewrite whose asked workout got a feel asks nothing`() {
        val run = workout(1, "2026-12-02T06:00:00Z", "running")
        val ride = workout(2, "2026-12-01T18:00:00Z", "cycling")

        assertThat(FeelAsk.pick(listOf(run, ride), setOf(2L), emptySet(), today, ZONE, replacedAskId = 2L)).describedAs("the ride has a feel: not the run either").isNull()
        assertThat(FeelAsk.pick(listOf(run), emptySet(), emptySet(), today, ZONE, replacedAskId = 99L)).describedAs("the asked workout is gone or out of the window").isNull()
    }

    @Test
    fun `a first write on a date that already asked asks nothing, even about a new workout`() {
        val run = workout(1, "2026-12-02T06:00:00Z", "running")

        assertThat(FeelAsk.pick(listOf(run), emptySet(), emptySet(), today, ZONE, dateAsked = true)).isNull()
        assertThat(FeelAsk.pick(listOf(run), emptySet(), emptySet(), today, ZONE, dateAsked = false)?.activityId).isEqualTo(1L)
    }

    private class NoWeights : WeightQueries {
        override fun readings(userId: UserId, from: LocalDate, to: LocalDate): List<WeightReading> = emptyList()
        override fun latest(userId: UserId, upTo: LocalDate): WeightReading? = null
        override fun garminGoalGrams(userId: UserId): Double? = null
    }
}
