package dev.opencoach.core.workout

import dev.opencoach.core.model.HeartRateSample
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class WorkoutRulesTest {
    private val start = at("2026-11-18T18:00:00Z")

    private fun sample(offsetSeconds: Long, bpm: Int) = HeartRateSample(start.plusSeconds(offsetSeconds), bpm)

    // --- recovery ----------------------------------------------------------------------------------------------

    @Test
    fun `recovery drops are null when the series stops at the end`() {
        val samples = (0L..3600L step 60).map { sample(it, 150) }
        assertThat(WorkoutRules.recoveryDrops(samples, start.plusSeconds(3600))).isEqualTo(null to null)
    }

    @Test
    fun `recovery drops are positive when HR falls after the end`() {
        val samples = listOf(sample(3600, 160), sample(3660, 130), sample(3720, 110))
        assertThat(WorkoutRules.recoveryDrops(samples, start.plusSeconds(3600))).isEqualTo(30 to 50)
    }

    @Test
    fun `recovery uses the last sample at or before the end and tolerates 15 seconds`() {
        val end = start.plusSeconds(3600)
        val samples = listOf(sample(3590, 170), sample(3600, 160), sample(3615, 150), sample(3675, 140), sample(3736, 100))
        // +60 s -> first sample >= 3660 is 3675 (within 15 s); +120 s -> first >= 3720 is 3736 (16 s late): null
        assertThat(WorkoutRules.recoveryDrops(samples, end)).isEqualTo(20 to null)
    }

    @Test
    fun `recovery drop of a sample exactly 15 seconds late counts`() {
        val end = start.plusSeconds(3600)
        assertThat(WorkoutRules.recoveryDrops(listOf(sample(3600, 160), sample(3675, 150)), end).first).isEqualTo(10)
    }

    @Test
    fun `recovery is null without a sample at or before the end`() {
        assertThat(WorkoutRules.recoveryDrops(listOf(sample(3700, 100)), start.plusSeconds(3600))).isEqualTo(null to null)
    }

    // --- downsampling ------------------------------------------------------------------------------------------

    @Test
    fun `300 samples or fewer are returned as they are`() {
        val samples = (0L until 300).map { sample(it * 2, 100 + (it % 7).toInt()) }
        val points = WorkoutRules.downsample(samples, start)
        assertThat(points).hasSize(300)
        assertThat(points[1]).isEqualTo(HeartRatePoint(2, 101))
    }

    @Test
    fun `more than 300 samples become one HALF_UP mean per time bucket`() {
        // 601 samples at 1 s: span 600 s, 300 buckets of 2 s -> each bucket holds 2 samples (last one alone in bucket 299).
        val samples = (0L..600L).map { sample(it, if (it % 2 == 0L) 100 else 101) }
        val points = WorkoutRules.downsample(samples, start)
        assertThat(points).hasSize(300)
        assertThat(points[0]).isEqualTo(HeartRatePoint(0, 101)) // mean 100.5 -> 101 (HALF_UP)
        assertThat(points[1]).isEqualTo(HeartRatePoint(2, 101))
        assertThat(points[299]).isEqualTo(HeartRatePoint(598, 100)) // 598, 599, 600 (clamped): (100+101+100)/3 = 100.33
    }

    @Test
    fun `empty buckets give no point so gaps stay visible`() {
        val dense = (0L..200L).map { sample(it, 100) }
        val gap = (1000L..1200L).map { sample(it, 120) }
        val points = WorkoutRules.downsample(dense + gap, start)
        assertThat(points.size).isLessThan(300)
        assertThat(points.map { it.t }).doesNotContain(500)
        assertThat(points.first().t).isEqualTo(0)
        assertThat(points.last().bpm).isEqualTo(120)
    }

    @Test
    fun `more than 300 samples sharing one timestamp give one point without dividing by zero`() {
        val samples = (1..301).map { sample(10, if (it % 2 == 0) 100 else 101) }
        val points = WorkoutRules.downsample(samples, start)
        assertThat(points).hasSize(1)
        assertThat(points[0].t).isEqualTo(10)
        assertThat(points[0].bpm).isBetween(100, 101)
    }

    @Test
    fun `point offsets are seconds from the activity start`() {
        val points = WorkoutRules.downsample(listOf(sample(18, 104)), start)
        assertThat(points).containsExactly(HeartRatePoint(18, 104))
    }

    // --- typical -------------------------------------------------------------------------------------------------

    @Test
    fun `a mean needs 3 values and rounds HALF_UP to one decimal`() {
        assertThat(WorkoutRules.typicalMean(listOf(1.0, 2.0, null))).isNull()
        assertThat(WorkoutRules.typicalMean(listOf(1.0, 2.0, 3.0, null))).isEqualTo(2.0)
        assertThat(WorkoutRules.typicalMean(listOf(0.1, 0.2, 0.2))).isEqualTo(0.2) // 0.1666 -> 0.2
        assertThat(WorkoutRules.typicalMean(listOf(0.0, 0.0, 0.15))).isEqualTo(0.1) // 0.05 -> 0.1 (HALF_UP tie)
    }
}
