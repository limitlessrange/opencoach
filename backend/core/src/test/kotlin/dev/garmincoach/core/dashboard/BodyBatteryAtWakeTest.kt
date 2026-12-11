package dev.garmincoach.core.dashboard

import dev.garmincoach.core.model.BodyBatterySample
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalDate
import kotlin.math.abs

class BodyBatteryAtWakeTest {
    private val start = LocalDate.of(2025, 1, 1)

    /** The original O(days x samples) definition (R9), kept as the reference. */
    private fun reference(days: List<DayInputs>, samples: List<BodyBatterySample>): Map<LocalDate, Int> =
        days.mapNotNull { d -> d.sleepEnd?.let { d.date to it } }.mapNotNull { (date, wake) ->
            val lo = wake.minus(ReadinessModel.WAKE_WINDOW_BEFORE)
            val hi = wake.plus(ReadinessModel.WAKE_WINDOW_AFTER)
            samples.filter { !it.timestamp.isBefore(lo) && !it.timestamp.isAfter(hi) }
                .minWithOrNull(compareBy({ abs(it.timestamp.toEpochMilli() - wake.toEpochMilli()) }, { -it.timestamp.toEpochMilli() }))
                ?.let { date to it.level }
        }.toMap()

    private fun daysAndSamples(count: Int): Pair<List<DayInputs>, List<BodyBatterySample>> {
        val days = (0 until count).map { start.plusDays(it.toLong()) }.map { d ->
            // some days without a wake time
            emptyDay(d).copy(sleepEnd = if (d.toEpochDay() % 11 == 0L) null else wakeOf(d))
        }
        val samples = days.flatMap { d ->
            // every 7 minutes around the wake, unsorted delivery below; ties and window edges included
            (-45..75 step 7).map { m -> BodyBatterySample(wakeOf(d.date).plus(Duration.ofMinutes(m.toLong())), (d.date.toEpochDay() * 3 + m).toInt() % 100) }
        } + days.take(5).flatMap { d ->
            listOf(-30L, -10L, 10L, 60L, 61L, -31L).map { BodyBatterySample(wakeOf(d.date).plus(Duration.ofMinutes(it)), 50 + it.toInt() % 40) }
        }
        return days to samples
    }

    @Test
    fun `many days and samples give the same result as the plain definition including ties and window edges`() {
        val (days, samples) = daysAndSamples(400)
        val actual = MetricSeries.bodyBatteryAtWake(days) { from, to -> samples.filter { it.timestamp in from..to }.shuffled(java.util.Random(7)) }
        assertThat(actual).isEqualTo(reference(days, samples))
        assertThat(actual).hasSizeGreaterThan(300)
    }

    @Test
    fun `a later sample wins a tie at equal distance`() {
        val d = start
        val wake = wakeOf(d)
        val samples = listOf(
            BodyBatterySample(wake.minus(Duration.ofMinutes(10)), 11),
            BodyBatterySample(wake.plus(Duration.ofMinutes(10)), 22),
        )
        val result = MetricSeries.bodyBatteryAtWake(listOf(emptyDay(d).copy(sleepEnd = wake))) { _, _ -> samples }
        assertThat(result).containsEntry(d, 22)
    }

    @Test
    fun `Body Battery at wake picks the nearest of many points`() {
        // ADR 0034: a chunked report gives up to 192 points a day (here one every 7.5 minutes); the ADR 0004 rule is unchanged.
        val wake = wakeOf(start)
        val samples = (0 until 192).map { BodyBatterySample(wake.minus(Duration.ofHours(12)).plusSeconds(it * 450L + 90), it % 100) }
        val day = emptyDay(start).copy(sleepEnd = wake)

        val result = MetricSeries.bodyBatteryAtWake(listOf(day)) { from, to -> samples.filter { it.timestamp in from..to } }

        // The point 90 seconds after the wake (index 96) is nearer than the one 360 seconds before it (index 95).
        assertThat(result).containsEntry(start, 96)
        assertThat(result).isEqualTo(reference(listOf(day), samples))
    }

    @Test
    fun `no days with a wake time reads no samples`() {
        var calls = 0
        val result = MetricSeries.bodyBatteryAtWake(listOf(emptyDay(start))) { _, _ -> calls++; emptyList<BodyBatterySample>() }
        assertThat(result).isEmpty()
        assertThat(calls).isEqualTo(0)
    }
}
