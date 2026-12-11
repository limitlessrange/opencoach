package dev.garmincoach.core.status

import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.workout.ManualWorkout
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/** ADR 0033 section 5.5: a manual workout adds sessions and distance to the Verloop week's `sports`, and never load. */
class VerloopWeeksManualTest {
    // Wednesday 2026-11-18; its ISO week is 16 to 22 Nov.
    private val today = LocalDate.of(2026, 11, 18)

    private fun manual(id: Long, date: String, kind: PlannedKind, km: Double? = null) =
        ManualWorkout(id, LocalDate.parse(date), kind, "title", 40, Intensity.NORMAL, km, null, Instant.EPOCH, Instant.EPOCH)

    private fun weeks(vararg manual: ManualWorkout) = VerloopWeeks.weeks(today, emptyMap(), null, manual = manual.toList()) { null }

    @Test
    fun `a manual run counts as a session with its distance and no load`() {
        val w = weeks(manual(1, "2026-11-17", PlannedKind.RUN, km = 5.2)).last()

        assertThat(w.sports).containsExactly(VerloopSport("running", 1, 5200, null))
    }

    @Test
    fun `manual workouts add to Garmin sessions of the same type and the load stays the Garmin sum`() {
        val garmin = dev.garmincoach.core.port.StatusSession(
            1, "running", null, Instant.parse("2026-11-16T07:00:00Z"), java.time.LocalDateTime.parse("2026-11-16T07:00:00"), 1800.0, null, null, null, 80.0, null, 3000.0,
        )

        val w = VerloopWeeks.weeks(today, emptyMap(), null, sessions = listOf(garmin), manual = listOf(manual(2, "2026-11-17", PlannedKind.RUN, km = 4.0))) { null }.last()

        assertThat(w.sports).containsExactly(VerloopSport("running", 2, 7000, 80.0))
    }

    @Test
    fun `each kind is counted under its type key and a kind without distance has none`() {
        val w = weeks(
            manual(1, "2026-11-16", PlannedKind.STRENGTH),
            manual(2, "2026-11-16", PlannedKind.YOGA),
            manual(3, "2026-11-17", PlannedKind.MOBILITY),
            manual(4, "2026-11-17", PlannedKind.SWIM, km = 1.5),
            manual(5, "2026-11-17", PlannedKind.OTHER),
        ).last()

        assertThat(w.sports.associate { it.typeKey to it.sessions }).containsOnly(
            org.assertj.core.api.Assertions.entry("yoga", 2), org.assertj.core.api.Assertions.entry("strength_training", 1),
            org.assertj.core.api.Assertions.entry("lap_swimming", 1), org.assertj.core.api.Assertions.entry("other", 1),
        )
        assertThat(w.sports.single { it.typeKey == "strength_training" }.distanceMeters).isNull()
        assertThat(w.sports.single { it.typeKey == "lap_swimming" }.distanceMeters).isEqualTo(1500)
    }

    @Test
    fun `a manual workout counts only in its own week and up to today`() {
        val w = weeks(manual(1, "2026-11-12", PlannedKind.RUN, 3.0), manual(2, "2026-11-19", PlannedKind.RUN, 3.0))

        assertThat(w.last().sports).describedAs("tomorrow is not counted").isEmpty()
        assertThat(w[w.size - 2].sports).containsExactly(VerloopSport("running", 1, 3000, null))
    }
}
