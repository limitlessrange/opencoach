package dev.opencoach.core.workout

import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.weight.ManualWeighIn
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/** ADR 0048 R2: a manual entry never prints its values, so a log line or an exception message cannot leak them. */
class ManualEntriesRedactionTest {
    private val title = "Mijn geheime titel 83.7"
    private val date = LocalDate.parse("2026-11-18")
    private val at = Instant.parse("2026-11-18T10:00:00Z")

    @Test
    fun `a manual workout draft prints no value`() {
        val draft = ManualWorkoutDraft(date, PlannedKind.RUN, title, 4242, Intensity.HARD, 17.31, 99)
        assertThat(draft.toString()).isEqualTo("ManualWorkoutDraft(redacted)")
    }

    @Test
    fun `a manual workout prints no value`() {
        val workout = ManualWorkout(1, date, PlannedKind.RUN, title, 4242, Intensity.HARD, 17.31, 99, at, at)
        assertThat(workout.toString()).isEqualTo("ManualWorkout(redacted)")
    }

    @Test
    fun `a manual weigh-in prints no weight`() {
        assertThat(ManualWeighIn(date, 83.7, at).toString()).isEqualTo("ManualWeighIn(redacted)")
    }
}
