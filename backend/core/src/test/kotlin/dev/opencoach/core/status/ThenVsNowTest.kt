package dev.opencoach.core.status

import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.rating
import dev.opencoach.core.dashboard.Dashboard
import dev.opencoach.core.dashboard.TrendDirection
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.recovery.RecoveryState
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

class ThenVsNowTest {
    private val today = LocalDate.of(2026, 11, 22)

    /** RHR [then] on `[D-34, D-28]`, [now] on `[D-6, D]`, missing elsewhere; [nowDays] of the now window have a value. */
    private fun dashboards(then: Int, now: Int, nowDays: Int = 7, sd: Double? = null): Map<LocalDate, Dashboard> =
        (0L..55L).associate { back ->
            val d = today.minusDays(back)
            val value = when (back) {
                in 28L..34L -> then
                in 0L until nowDays.toLong() -> now
                else -> null
            }
            d to statusDashboard(rhr = m(value, sd28 = if (back == 0L) sd else null), sleepDuration = m(null), hrv = m(null)).copy(date = d)
        }

    private fun row(rows: List<ThenVsNowRow>, metric: ThenVsNowMetric) = rows.first { it.metric == metric }

    @Test
    fun `resting HR down by more than half the fixed margin is DOWN and BETTER`() {
        val r = row(ThenVsNow.rows(today, dashboards(52, 50), emptyList(), emptyList()), ThenVsNowMetric.RESTING_HR)
        assertThat(r).isEqualTo(ThenVsNowRow(ThenVsNowMetric.RESTING_HR, 52.0, 50.0, 7, 7, TrendDirection.DOWN, Valence.BETTER))
    }

    @Test
    fun `a change below half of today's SD is STABLE without valence`() {
        val r = row(ThenVsNow.rows(today, dashboards(52, 50, sd = 5.0), emptyList(), emptyList()), ThenVsNowMetric.RESTING_HR)
        assertThat(r.direction).isEqualTo(TrendDirection.STABLE)
        assertThat(r.valence).isNull()
    }

    @Test
    fun `fewer than four values make that side null and the direction null`() {
        val r = row(ThenVsNow.rows(today, dashboards(52, 50, nowDays = 3), emptyList(), emptyList()), ThenVsNowMetric.RESTING_HR)
        assertThat(r.now).isNull()
        assertThat(r.nNow).isEqualTo(3)
        assertThat(r.direction).isNull()
        assertThat(row(ThenVsNow.rows(today, dashboards(52, 50, nowDays = 4), emptyList(), emptyList()), ThenVsNowMetric.RESTING_HR).now).isEqualTo(50.0)
    }

    @Test
    fun `VO2 max compares the latest values four weeks apart with a 1 point threshold`() {
        val up = listOf(today.minusDays(40) to 46.0, today.minusDays(3) to 47.0)
        assertThat(row(ThenVsNow.rows(today, dashboards(50, 50), up, emptyList()), ThenVsNowMetric.VO2_MAX))
            .isEqualTo(ThenVsNowRow(ThenVsNowMetric.VO2_MAX, 46.0, 47.0, 1, 1, TrendDirection.UP, Valence.BETTER))
        val small = listOf(today.minusDays(40) to 46.1, today.minusDays(3) to 47.0)
        assertThat(row(ThenVsNow.rows(today, dashboards(50, 50), small, emptyList()), ThenVsNowMetric.VO2_MAX).direction).isEqualTo(TrendDirection.STABLE)
        val stale = listOf(today.minusDays(60) to 46.0, today.minusDays(3) to 47.0)
        assertThat(row(ThenVsNow.rows(today, dashboards(50, 50), stale, emptyList()), ThenVsNowMetric.VO2_MAX).then).isNull()
    }

    @Test
    fun `pain days are counted per four weeks and a side before the first body-log row is null`() {
        val rows = listOf(
            rating(today.minusDays(50).toString(), BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MILD), // open 15 days: D-50..D-36
            rating(today.minusDays(10).toString(), BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MILD), // open D-10..D
        )
        val r = row(ThenVsNow.rows(today, dashboards(50, 50), emptyList(), rows), ThenVsNowMetric.PAIN_DAYS)
        assertThat(r.then).isNull() // the then window starts at D-55, before the first row (D-50)
        assertThat(r.now).isEqualTo(11.0)
        val earlier = rows + rating(today.minusDays(55).toString(), BodyPart.KNEE_LEFT, BodyKind.SORE, BodySeverity.MILD)
        val r2 = row(ThenVsNow.rows(today, dashboards(50, 50), emptyList(), earlier), ThenVsNowMetric.PAIN_DAYS)
        assertThat(r2.then).isEqualTo(20.0) // D-55..D-36
        assertThat(r2.direction).isEqualTo(TrendDirection.DOWN)
        assertThat(r2.valence).isEqualTo(Valence.BETTER)
    }

    @Test
    fun `a Verloop week without nights counts zero nights and zero mornings`() {
        val dash = (0L..55L).associate { back ->
            val d = today.minusDays(back)
            val noNight = back in 7L..13L
            d to statusDashboard(
                sleepDuration = if (noNight) m(null) else m(27000),
                hrv = if (noNight) m(null) else m(60),
                rhr = if (noNight) m(null) else m(50),
                bb = if (noNight) m(null) else m(70),
                hrvRange = if (noNight) range(dev.opencoach.core.dashboard.RangeStatus.NO_DATA) else range(dev.opencoach.core.dashboard.RangeStatus.IN_RANGE),
                rhrRange = if (noNight) range(dev.opencoach.core.dashboard.RangeStatus.NO_DATA) else range(dev.opencoach.core.dashboard.RangeStatus.IN_RANGE),
                bbRange = if (noNight) range(dev.opencoach.core.dashboard.RangeStatus.NO_DATA) else range(dev.opencoach.core.dashboard.RangeStatus.IN_RANGE),
            ).copy(date = d)
        }
        val weeks = VerloopWeeks.weeks(today, dash, RecoveryState.RECOVERED) { null }
        assertThat(weeks).hasSize(8)
        assertThat(weeks.last()).isEqualTo(VerloopWeek(LocalDate.of(2026, 11, 16), today, null, 7, 7, 0, 7))
        assertThat(weeks[6]).isEqualTo(VerloopWeek(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 15), null, 0, 0, 0, 0))
    }
}
