package dev.garmincoach.core.food

import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.planner.WorkoutStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import dev.garmincoach.core.planner.workout as plannedWorkout

/** Fuelling around a long session (ADR 0022 F22, proposal B5 section 5). */
class FuelAdviceTest {
    @Test
    fun `no advice under 90 minutes, from 90 minutes 30 to 60 g an hour, above 150 minutes 60 to 90`() {
        fun during(minutes: Int) = FuelAdvice.of(PlannedKind.RUN, minutes, true, 70.0)?.let { it.duringMinGPerHour to it.duringMaxGPerHour }

        assertThat(during(89)).isNull()
        assertThat(during(90)).isEqualTo(30 to 60)
        assertThat(during(150)).isEqualTo(30 to 60)
        assertThat(during(151)).isEqualTo(60 to 90)
        assertThat(during(300)).isEqualTo(60 to 90)
    }

    @Test
    fun `before and after are 1 g per kilo carbs to 10 g, after also 0,3 g per kilo protein to 5 g`() {
        assertThat(FuelAdvice.of(PlannedKind.CYCLING, 210, true, 70.0)).isEqualTo(FuelAdvice(70, 60, 90, 70, 20))
        assertThat(FuelAdvice.of(PlannedKind.CYCLING, 210, true, 65.0)).isEqualTo(FuelAdvice(70, 60, 90, 70, 20)) // 65 -> 70 (half up), 19.5 -> 20
        assertThat(FuelAdvice.of(PlannedKind.RUN, 120, true, 83.2)).isEqualTo(FuelAdvice(80, 30, 60, 80, 25)) // 24.96 -> 25
    }

    @Test
    fun `only a run, ride or swim gets advice`() {
        assertThat(PlannedKind.entries.filter { FuelAdvice.of(it, 120, true, 70.0) != null }).containsExactlyInAnyOrder(PlannedKind.RUN, PlannedKind.CYCLING, PlannedKind.SWIM)
    }

    @Test
    fun `no advice with the guide off or without a weight`() {
        assertThat(FuelAdvice.of(PlannedKind.RUN, 120, false, 70.0)).isNull()
        assertThat(FuelAdvice.of(PlannedKind.RUN, 120, true, null)).isNull()
    }

    @Test
    fun `a skipped or rest item gets no advice, a planned one does`() {
        val date = LocalDate.of(2026, 12, 6)

        assertThat(FuelAdvice.of(plannedWorkout(date, PlannedKind.CYCLING, minutes = 120), true, 70.0)).isNotNull()
        assertThat(FuelAdvice.of(plannedWorkout(date, PlannedKind.CYCLING, minutes = 120, status = WorkoutStatus.SKIPPED), true, 70.0)).isNull()
        assertThat(FuelAdvice.of(plannedWorkout(date, PlannedKind.CYCLING, Intensity.REST, minutes = 120), true, 70.0)).isNull()
    }
}
