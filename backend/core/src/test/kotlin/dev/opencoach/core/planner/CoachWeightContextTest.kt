package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.UserId
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0022 F24.8.3: the coach context's change per week is the weight screen's, null unless the grip of its window is OK. */
class CoachWeightContextTest {
    private class Readings(val kg: Map<Long, Double>) : WeightQueries {
        private val rows = kg.map { (back, value) -> SUNDAY.minusDays(back).let { WeightReading(instantAt(it, "07:00"), it, value) } }
        override fun readings(userId: UserId, from: LocalDate, to: LocalDate) = rows.filter { it.date in from..to }
        override fun latest(userId: UserId, upTo: LocalDate) = rows.filter { !it.date.isAfter(upTo) }.maxByOrNull { it.date }
        override fun garminGoalGrams(userId: UserId): Double? = null
    }

    private fun changePerWeek(kg: Map<Long, Double>): Double? {
        val world = PlannerWorld().apply { enable() }
        val contexts = PlannerContexts(world.sig, world.calendar, world.recipes, WeightService(Readings(kg), world.clock, ZONE), world.workouts, world.clock, ZONE)
        return contexts.context(TEST_USER, WEEK, world.profiles.rows.getValue(TEST_USER)).weight.changePerWeekKg
    }

    @Test
    fun `a weekly weigher's trend reaches the coach, a two-weekly weigher's (SPARSE) and a scattered one (NOISY) do not`() {
        assertThat(changePerWeek(mapOf(0L to 80.0, 7L to 80.35, 14L to 80.7, 21L to 81.05))).isCloseTo(-0.35, Offset.offset(1e-9))
        assertThat(changePerWeek(mapOf(0L to 80.0, 13L to 80.65, 26L to 81.3))).isNull()
        assertThat(changePerWeek((0L..18L step 2).mapIndexed { i, back -> back to if (i % 2 == 0) 82.25 else 77.75 }.toMap())).isNull()
    }
}
