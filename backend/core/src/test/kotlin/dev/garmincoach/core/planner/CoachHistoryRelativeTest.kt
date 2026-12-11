package dev.garmincoach.core.planner

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.json.MiniJson
import dev.garmincoach.core.weight.WeightService
import dev.garmincoach.core.workout.workout
import dev.garmincoach.core.port.WeightQueries
import dev.garmincoach.core.port.WeightReading
import dev.garmincoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0027 N4 (e): the history's entries of today and yesterday say so, so the model does not compare ISO dates. */
class CoachHistoryRelativeTest {
    private class NoWeights : WeightQueries {
        override fun readings(userId: UserId, from: LocalDate, to: LocalDate): List<WeightReading> = emptyList()
        override fun latest(userId: UserId, upTo: LocalDate): WeightReading? = null
        override fun garminGoalGrams(userId: UserId): Double? = null
    }

    @Test
    fun `history entries of today and yesterday carry their relative day and older ones none`() {
        val today = day(2) // 2026-12-02
        val world = PlannerWorld().apply { enable() }
        world.clock.now = instantAt(today, "12:00")
        world.sig.current = signals(today = today)
        world.workouts.activities += workout(1, "$today" + "T07:00:00Z", "running")
        world.workouts.activities += workout(2, "${today.minusDays(1)}T08:00:00Z", "cycling")
        world.workouts.activities += workout(3, "${today.minusDays(2)}T08:00:00Z", "swimming")
        // ADR 0027 N4 (g2): an activity whose local date is later than today (a local clock ahead of the start instant) is no "tomorrow" here
        world.workouts.activities += workout(4, "${today}T23:00:00Z", "rowing").let { it.copy(startTimeLocal = today.plusDays(1).atTime(1, 0)) }
        val contexts = PlannerContexts(world.sig, world.calendar, world.recipes, WeightService(NoWeights(), world.clock, ZONE), world.workouts, world.clock, ZONE)

        val json = contexts.context(TEST_USER, WEEK, world.profiles.rows.getValue(TEST_USER)).toJson()

        @Suppress("UNCHECKED_CAST")
        val days = (MiniJson.parse(json) as Map<String, Any?>).let { (it["history"] as Map<String, Any?>)["last14Days"] as List<Map<String, Any?>> }
        assertThat(days.single { it["type"] == "running" }["relative"]).isEqualTo("today")
        assertThat(days.single { it["type"] == "cycling" }["relative"]).isEqualTo("yesterday")
        assertThat(days.single { it["type"] == "swimming" }.keys).doesNotContain("relative")
        assertThat(days.single { it["type"] == "rowing" }.keys).describedAs("a later local date gets no relative").doesNotContain("relative")
        assertThat(days.single { it["type"] == "running" }.keys.toList().take(2)).describedAs("relative follows date").containsExactly("date", "relative")
    }
}
