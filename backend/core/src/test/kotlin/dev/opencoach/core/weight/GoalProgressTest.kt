package dev.opencoach.core.weight

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.UserId
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import dev.opencoach.core.weight.port.WeightSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0048 R35: distance to the goal weight and "reached", one rule in core. */
class GoalProgressTest {
    private fun of(latest: Double?, goal: Double?, direction: WeightDirection?) = GoalProgress.of(latest, goal, direction)

    @Test
    fun `lose above the goal is not reached and shows the distance`() {
        assertThat(of(94.1, 90.0, WeightDirection.LOSE)).isEqualTo(GoalProgress(4.1, false))
    }

    @Test
    fun `lose exactly at the goal is reached`() {
        assertThat(of(90.0, 90.0, WeightDirection.LOSE)).isEqualTo(GoalProgress(0.0, true))
    }

    @Test
    fun `lose below the goal is reached and the distance is not negative`() {
        assertThat(of(88.0, 90.0, WeightDirection.LOSE)).isEqualTo(GoalProgress(2.0, true))
    }

    @Test
    fun `gain below the goal is not reached`() {
        assertThat(of(78.0, 80.0, WeightDirection.GAIN)).isEqualTo(GoalProgress(2.0, false))
    }

    @Test
    fun `gain exactly at the goal is reached`() {
        assertThat(of(80.0, 80.0, WeightDirection.GAIN)).isEqualTo(GoalProgress(0.0, true))
    }

    @Test
    fun `gain above the goal is reached`() {
        assertThat(of(82.0, 80.0, WeightDirection.GAIN)).isEqualTo(GoalProgress(2.0, true))
    }

    @Test
    fun `hold is reached only when the two screen numbers are equal, on either side`() {
        assertThat(of(90.04, 90.0, WeightDirection.HOLD)).isEqualTo(GoalProgress(0.0, true))
        assertThat(of(89.96, 90.0, WeightDirection.HOLD)).isEqualTo(GoalProgress(0.0, true))
        assertThat(of(91.0, 90.0, WeightDirection.HOLD)?.reached).isFalse()
        assertThat(of(89.0, 90.0, WeightDirection.HOLD)?.reached).isFalse()
    }

    @Test
    fun `no direction is reached only when the two screen numbers are equal, even beyond the goal`() {
        assertThat(of(88.0, 90.0, null)).isEqualTo(GoalProgress(2.0, false))
        assertThat(of(92.0, 90.0, null)).isEqualTo(GoalProgress(2.0, false))
        assertThat(of(90.04, 90.0, null)).isEqualTo(GoalProgress(0.0, true))
    }

    @Test
    fun `80 point 04 against 80 is reached and 80 point 05 is a tenth to go and not reached`() {
        assertThat(of(80.04, 80.0, null)).isEqualTo(GoalProgress(0.0, true))
        assertThat(of(80.05, 80.0, null)).isEqualTo(GoalProgress(0.1, false))
        assertThat(of(79.95, 80.0, WeightDirection.HOLD)).isEqualTo(GoalProgress(0.0, true))
        assertThat(of(79.94, 80.0, WeightDirection.HOLD)).isEqualTo(GoalProgress(0.1, false))
    }

    @Test
    fun `the distance adds up with the two numbers on the screen, each taken at two decimals and then at one, half up`() {
        // 84.24 shows 84.2 and 79.96 shows 80.0: 4.2, not the 4.28 of the stored values
        assertThat(of(84.24, 79.96, null)).isEqualTo(GoalProgress(4.2, false))
        // 77.95 shows 78.0 (not 77.9): 2.0
        assertThat(of(77.95, 80.0, WeightDirection.LOSE)).isEqualTo(GoalProgress(2.0, true))
        // two steps: 80.045 is 80.05 in the answer and 80.1 on the screen (one step would give 80.0)
        assertThat(of(80.045, 80.0, null)).isEqualTo(GoalProgress(0.1, false))
    }

    @Test
    fun `without a goal or without a weigh-in both are null`() {
        assertThat(of(90.0, null, WeightDirection.LOSE)).isNull()
        assertThat(of(null, 90.0, WeightDirection.LOSE)).isNull()
        assertThat(of(null, null, null)).isNull()
    }

    // ---- through WeightService: which weight and which goal count

    private val today = LocalDate.parse("2026-12-07")
    private val clock = Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC)

    private fun reading(daysAgo: Long, kg: Double): WeightReading {
        val date = today.minusDays(daysAgo)
        return WeightReading(date.atTime(7, 0).toInstant(ZoneOffset.UTC), date, kg, WeightSource.GARMIN)
    }

    private class Queries(val rows: List<WeightReading>, val garminGoalGrams: Double?, val latest: WeightReading? = rows.maxByOrNull { it.date }) : WeightQueries {
        override fun readings(userId: UserId, from: LocalDate, to: LocalDate) = rows.filter { it.date in from..to }
        override fun latest(userId: UserId, upTo: LocalDate) = latest
        override fun garminGoalGrams(userId: UserId): Double? = garminGoalGrams
    }

    private fun progress(
        queries: Queries,
        profileGoal: Double? = null,
        direction: WeightDirection? = WeightDirection.LOSE,
    ) = WeightService(queries, clock, ZoneOffset.UTC, profileGoalKg = { profileGoal }, direction = { direction }).trend(TEST_USER).goalProgress

    @Test
    fun `the latest weigh-in counts when the seven-day average is on the other side of the goal`() {
        // latest 89.0 is below the goal 90.0, the average of the week is above it
        val rows = listOf(reading(6, 95.0), reading(5, 95.0), reading(4, 95.0), reading(3, 95.0), reading(0, 89.0))
        val trend = WeightService(Queries(rows, null), clock, ZoneOffset.UTC, profileGoalKg = { 90.0 }, direction = { WeightDirection.LOSE }).trend(TEST_USER)

        assertThat(trend.avg7Kg).isGreaterThan(90.0)
        assertThat(trend.goalProgress).isEqualTo(GoalProgress(1.0, true))
    }

    @Test
    fun `the distance is that of the latest weigh-in, not of the average`() {
        val rows = listOf(reading(6, 95.5), reading(5, 95.5), reading(4, 95.5), reading(0, 94.1))
        val trend = WeightService(Queries(rows, null), clock, ZoneOffset.UTC, profileGoalKg = { 90.0 }, direction = { WeightDirection.LOSE }).trend(TEST_USER)

        assertThat(trend.avg7Kg).isCloseTo(95.15, org.assertj.core.data.Offset.offset(0.001))
        assertThat(trend.goalProgress).isEqualTo(GoalProgress(4.1, false))
    }

    @Test
    fun `an old latest weigh-in outside the readings window still counts`() {
        val old = reading(400, 88.0)
        val trend = progress(Queries(emptyList(), null, latest = old), profileGoal = 90.0)

        assertThat(trend).isEqualTo(GoalProgress(2.0, true))
    }

    @Test
    fun `Garmin's goal counts when the profile has none`() {
        val trend = progress(Queries(listOf(reading(0, 94.0)), 90000.0), profileGoal = null)

        assertThat(trend).isEqualTo(GoalProgress(4.0, false))
    }

    @Test
    fun `the profile goal wins over Garmin's for the distance`() {
        val trend = progress(Queries(listOf(reading(0, 94.0)), 80000.0), profileGoal = 92.0)

        assertThat(trend).isEqualTo(GoalProgress(2.0, false))
    }

    @Test
    fun `without a goal anywhere or without a weigh-in the service gives no progress`() {
        assertThat(progress(Queries(listOf(reading(0, 94.0)), null))).isNull()
        assertThat(progress(Queries(emptyList(), 90000.0))).isNull()
    }

    @Test
    fun `a person without a direction is reached only within a tenth`() {
        val trend = progress(Queries(listOf(reading(0, 88.0)), null), profileGoal = 90.0, direction = null)

        assertThat(trend).isEqualTo(GoalProgress(2.0, false))
    }
}
