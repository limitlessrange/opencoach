package dev.garmincoach.core.workout

import dev.garmincoach.core.model.HeartRateSample
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class WorkoutRulesTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val start = at("2026-11-18T18:00:00Z")

    private fun sample(offsetSeconds: Long, bpm: Int) = HeartRateSample(start.plusSeconds(offsetSeconds), bpm)

    // --- activity end and morning 1 ------------------------------------------------------------------------

    @Test
    fun `end is start plus duration, else the last HR sample, else the start`() {
        assertThat(WorkoutRules.activityEnd(start, 5400.0, at("2030-01-01T00:00:00Z"))).isEqualTo(start.plusSeconds(5400))
        assertThat(WorkoutRules.activityEnd(start, null, start.plusSeconds(700))).isEqualTo(start.plusSeconds(700))
        assertThat(WorkoutRules.activityEnd(start, null, null)).isEqualTo(start)
    }

    @Test
    fun `an evening session ends before midnight and its first morning is the next date`() {
        val end = at("2026-11-18T19:30:00Z")
        assertThat(WorkoutRules.firstMorning(end, utc, sleepEndOnEndDate = at("2026-11-18T06:30:00Z")))
            .isEqualTo(LocalDate.of(2026, 11, 19))
    }

    @Test
    fun `a morning session after that morning's wake also has the next date as first morning`() {
        val end = at("2026-11-18T08:00:00Z")
        assertThat(WorkoutRules.firstMorning(end, utc, at("2026-11-18T06:30:00Z"))).isEqualTo(LocalDate.of(2026, 11, 19))
    }

    @Test
    fun `a session that ended before the wake of its own date has that date as first morning`() {
        val end = at("2026-11-19T00:40:00Z")
        assertThat(WorkoutRules.firstMorning(end, utc, at("2026-11-19T06:30:00Z"))).isEqualTo(LocalDate.of(2026, 11, 19))
    }

    @Test
    fun `a session ending exactly at the wake is not before it`() {
        val end = at("2026-11-19T06:30:00Z")
        assertThat(WorkoutRules.firstMorning(end, utc, end)).isEqualTo(LocalDate.of(2026, 11, 20))
    }

    @Test
    fun `without a sleep row the first morning is the next date`() {
        assertThat(WorkoutRules.firstMorning(at("2026-11-19T00:40:00Z"), utc, null)).isEqualTo(LocalDate.of(2026, 11, 20))
    }

    @Test
    fun `the end date is judged in the configured zone`() {
        val auckland = ZoneId.of("Pacific/Auckland") // UTC+13 in November
        // 2026-11-18T12:00Z is 2026-11-19 01:00 local
        assertThat(WorkoutRules.firstMorning(at("2026-11-18T12:00:00Z"), auckland, at("2026-11-18T18:00:00Z")))
            .isEqualTo(LocalDate.of(2026, 11, 19))
    }

    @Test
    fun `wake is the sleep end or 12 00 local without a row`() {
        val date = LocalDate.of(2026, 11, 19)
        assertThat(WorkoutRules.wake(date, at("2026-11-19T05:50:00Z"), utc)).isEqualTo(at("2026-11-19T05:50:00Z"))
        assertThat(WorkoutRules.wake(date, null, utc)).isEqualTo(at("2026-11-19T12:00:00Z"))
        assertThat(WorkoutRules.wake(date, null, ZoneId.of("Europe/Amsterdam"))).isEqualTo(at("2026-11-19T11:00:00Z"))
    }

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
