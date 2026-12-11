package dev.garmincoach.core.manual

import dev.garmincoach.core.food.BodyActivity
import dev.garmincoach.core.food.BodyProfile
import dev.garmincoach.core.food.BodySex
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.weight.ManualWeighIn
import dev.garmincoach.core.workout.ManualWorkoutDraft
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

class ManualFakesTest {
    private val a = UserId(1)
    private val b = UserId(2)
    private val day = LocalDate.parse("2026-12-05")
    private val at = Instant.parse("2026-12-05T18:40:11Z")

    @Test
    fun `a body profile never prints a value`() {
        val profile = BodyProfile(178, 1988, BodySex.FEMALE, BodyActivity.HEAVY, at)

        val text = listOf(profile.toString(), "$profile", listOf(profile).toString()).joinToString()

        assertThat(text).doesNotContain("178", "1988", "FEMALE", "HEAVY")
    }

    @Test
    fun `a second weigh-in for a date replaces the first and users stay apart`() {
        val weights = FakeManualWeights()
        weights.upsert(a, ManualWeighIn(day, 80.0, at))
        weights.upsert(a, ManualWeighIn(day, 81.4, at.plusSeconds(60)))
        weights.upsert(b, ManualWeighIn(day, 99.0, at))

        assertThat(weights.readings(a, day, day).map { it.weightKg }).containsExactly(81.4)
        assertThat(weights.latest(a, day.minusDays(1))).isNull()
        weights.delete(a, day)
        assertThat(weights.latest(a, day)).isNull()
        assertThat(weights.latest(b, day)?.weightKg).isEqualTo(99.0)
    }

    @Test
    fun `manual workouts list newest first, another user's id finds nothing and an edit keeps the plan link`() {
        val workouts = FakeManualWorkouts()
        val draft = ManualWorkoutDraft(day, PlannedKind.RUN, null, 35, Intensity.NORMAL, 5.2, -29486100)
        val first = workouts.insert(a, draft, at)
        val second = workouts.insert(a, draft.copy(date = day.minusDays(1), planItem = null), at)
        val third = workouts.insert(a, draft.copy(planItem = null), at)

        assertThat(workouts.list(a, day.minusDays(31), day, 200).map { it.id }).containsExactly(third.id, first.id, second.id)
        assertThat(workouts.find(b, first.id)).isNull()
        assertThat(workouts.update(b, first.id, draft, at)).isNull()
        assertThat(workouts.delete(b, first.id)).isNull()
        assertThat(workouts.update(a, first.id, draft.copy(minutes = 40, planItem = null), at.plusSeconds(5))?.planItem).isEqualTo(-29486100)
        assertThat(workouts.delete(a, first.id)?.minutes).isEqualTo(40)
    }
}
