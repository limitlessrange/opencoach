package dev.opencoach.core.status

import dev.opencoach.core.body.Usual
import dev.opencoach.core.model.Availability
import dev.opencoach.core.model.AvailabilityStatus
import dev.opencoach.core.model.AvailabilityUnit
import dev.opencoach.core.recovery.RecoveryRules
import dev.opencoach.core.recovery.RecoveryState
import dev.opencoach.core.recovery.SignVerdict
import dev.opencoach.core.dashboard.HrvBand
import dev.opencoach.core.dashboard.RangeSource
import dev.opencoach.core.dashboard.RangeStatus
import dev.opencoach.core.dashboard.EffectMetric
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class PerformingRulesTest {
    private val today = LocalDate.of(2026, 11, 22)

    /** One 100-load session per day of the 8 past rolling weeks plus [current] load in the current week. */
    private fun history(current: Double, firstDay: LocalDate = today.minusDays(100)): PerformingRules.Result {
        val past = (7L..62L).map { back -> session(back, today.minusDays(back).atTime(8, 0).toString(), load = 70.0) }
        val now = listOf(session(1000, today.atTime(7, 0).toString(), load = current))
        return PerformingRules.evaluate(today, past + now, firstDay)
    }

    @Test
    fun `rolling weeks are nine, oldest first, ending on D minus 7k`() {
        val r = history(480.0)
        assertThat(r.weeks.map { it.end }).containsExactlyElementsOf((8 downTo 0).map { today.minusDays(7L * it) })
        assertThat(r.weeks.first().load).isEqualTo(490.0)
        assertThat(r.current.load).isEqualTo(480.0)
        assertThat(r.normalWeek).isEqualTo(NormalWeek(416.5, 490.0, 563.5, 8))
    }

    @Test
    fun `the word follows the current week against the normal week`() {
        assertThat(history(490.0).state).isEqualTo(PerformingState.HOLDING)
        assertThat(history(600.0).state).isEqualTo(PerformingState.BUILDING)
        assertThat(history(800.0).state).isEqualTo(PerformingState.MUCH_MORE)
        assertThat(history(100.0).state).isEqualTo(PerformingState.LOWER)
    }

    @Test
    fun `fewer than three usable past weeks is LEARNING with days since the first stored day`() {
        // first stored day D-20: weeks k=1 ([D-13, D-7]) and k=2 ([D-20, D-14]) are usable, k=3 is not
        val r = history(480.0, firstDay = today.minusDays(20))
        assertThat(r.state).isNull()
        assertThat(r.normalWeek).isNull()
        assertThat(r.availability).isEqualTo(Availability(AvailabilityStatus.LEARNING, 21, 28, AvailabilityUnit.DAYS))
        assertThat(history(480.0, firstDay = today.minusDays(27)).availability.status).isEqualTo(AvailabilityStatus.OK)
    }

    @Test
    fun `no typed session in 28 days is NO_TRAINING even with older load`() {
        val old = (29L..62L).map { back -> session(back, today.minusDays(back).atTime(8, 0).toString(), load = 70.0) }
        val untyped = session(5000, today.minusDays(3).atTime(8, 0).toString(), typeKey = null)
        val r = PerformingRules.evaluate(today, old + untyped, today.minusDays(100))
        assertThat(r.state).isEqualTo(PerformingState.NO_TRAINING)
    }

    @Test
    fun `sessions without load count as zero and are counted`() {
        val r = PerformingRules.evaluate(today, listOf(session(1, today.atTime(7, 0).toString(), load = null), session(2, today.minusDays(6).atTime(7, 0).toString(), load = 30.0)), today)
        assertThat(r.current.load).isEqualTo(30.0)
        assertThat(r.current.sessions).isEqualTo(2)
        assertThat(r.current.sessionsWithoutLoad).isEqualTo(1)
    }
}

class RecoveryRulesTest {
    private val worse = -20.0 // far beyond every fixed margin: a WORSE sign for HRV and BB
    private val rhrWorse = 6.0

    @Test
    fun `nothing off is RECOVERED and the key metric is the first judged`() {
        val r = RecoveryRules.evaluate(statusDashboard())
        assertThat(r.state).isEqualTo(RecoveryState.RECOVERED)
        assertThat(r.keyMetric).isEqualTo(EffectMetric.HRV)
        assertThat(r.metrics.map { it.metric }).containsExactly(EffectMetric.HRV, EffectMetric.RESTING_HR, EffectMetric.BODY_BATTERY_AT_WAKE)
    }

    @Test
    fun `bad side of the range is off, the good side is not`() {
        assertThat(RecoveryRules.evaluate(statusDashboard(hrvRange = range(RangeStatus.BELOW))).state).isEqualTo(RecoveryState.IN_PROGRESS)
        assertThat(RecoveryRules.evaluate(statusDashboard(hrvRange = range(RangeStatus.ABOVE))).state).isEqualTo(RecoveryState.RECOVERED)
        assertThat(RecoveryRules.evaluate(statusDashboard(rhrRange = range(RangeStatus.ABOVE))).state).isEqualTo(RecoveryState.IN_PROGRESS)
        assertThat(RecoveryRules.evaluate(statusDashboard(rhrRange = range(RangeStatus.BELOW))).state).isEqualTo(RecoveryState.RECOVERED)
        assertThat(RecoveryRules.evaluate(statusDashboard(bbRange = range(RangeStatus.BELOW))).state).isEqualTo(RecoveryState.IN_PROGRESS)
    }

    @Test
    fun `a WORSE sign alone is off, so SIGN_WORSE never sits next to RECOVERED`() {
        val r = RecoveryRules.evaluate(statusDashboard(bb = m(50, delta = worse)))
        assertThat(r.metrics.last().sign).isEqualTo(SignVerdict.WORSE)
        assertThat(r.metrics.last().off).isTrue()
        assertThat(r.state).isEqualTo(RecoveryState.IN_PROGRESS)
    }

    @Test
    fun `two off is IN_PROGRESS and three off is BEHIND`() {
        val two = statusDashboard(hrvRange = range(RangeStatus.BELOW), rhrRange = range(RangeStatus.ABOVE))
        assertThat(RecoveryRules.evaluate(two).state).isEqualTo(RecoveryState.IN_PROGRESS)
        val three = statusDashboard(hrvRange = range(RangeStatus.BELOW), rhrRange = range(RangeStatus.ABOVE), bbRange = range(RangeStatus.BELOW))
        assertThat(RecoveryRules.evaluate(three).state).isEqualTo(RecoveryState.BEHIND)
    }

    @Test
    fun `far off on SD28 is beyond mean minus or plus two SD of the serialized baseline`() {
        // BB mean 70 sd 5: 59 < 60 is far off, 60 is not
        val far = statusDashboard(bb = m(59, mean28 = 70.0, sd28 = 5.0), bbRange = range(RangeStatus.BELOW))
        assertThat(RecoveryRules.evaluate(far).state).isEqualTo(RecoveryState.BEHIND)
        val edge = statusDashboard(bb = m(60, mean28 = 70.0, sd28 = 5.0), bbRange = range(RangeStatus.BELOW))
        assertThat(RecoveryRules.evaluate(edge).state).isEqualTo(RecoveryState.IN_PROGRESS)
        // resting HR: above, 61 > 50 + 2 x 5
        val rhr = statusDashboard(rhr = m(61, mean28 = 50.0, sd28 = 5.0), rhrRange = range(RangeStatus.ABOVE))
        assertThat(RecoveryRules.evaluate(rhr).metrics[1].farOff).isTrue()
    }

    @Test
    fun `far off on Garmin's band is below lowUpper, not the SD rule`() {
        val band = HrvBand(45, 52, 75)
        val below = statusDashboard(hrv = m(44, mean28 = 60.0, sd28 = 1.0), hrvBand = band, hrvRange = range(RangeStatus.BELOW, 52.0, 75.0, RangeSource.GARMIN_BALANCED))
        assertThat(RecoveryRules.evaluate(below).state).isEqualTo(RecoveryState.BEHIND)
        val atLowUpper = statusDashboard(hrv = m(45, mean28 = 60.0, sd28 = 1.0), hrvBand = band, hrvRange = range(RangeStatus.BELOW, 52.0, 75.0, RangeSource.GARMIN_BALANCED))
        assertThat(RecoveryRules.evaluate(atLowUpper).state).isEqualTo(RecoveryState.IN_PROGRESS)
    }

    @Test
    fun `fewer than two judged metrics has no state and reports the nights still needed`() {
        val r = RecoveryRules.evaluate(
            statusDashboard(hrvRange = range(RangeStatus.WARMING_UP, nightsNeeded = 9), rhrRange = range(RangeStatus.WARMING_UP, nightsNeeded = 4)),
        )
        assertThat(r.judged).isEqualTo(1)
        assertThat(r.state).isNull()
        assertThat(r.nightsStillNeeded).isEqualTo(4) // S7a: 2nd-smallest of (9, 4, 0)
        assertThat(r.keyMetric).isEqualTo(EffectMetric.BODY_BATTERY_AT_WAKE)
    }

    @Test
    fun `a sign-only off metric that is not judged still counts as off`() {
        val r = RecoveryRules.evaluate(statusDashboard(rhr = m(60, delta = rhrWorse), rhrRange = range(RangeStatus.WARMING_UP)))
        assertThat(r.metrics[1].off).isTrue()
        assertThat(r.state).isEqualTo(RecoveryState.IN_PROGRESS)
    }
}

class StressUsualTest {
    private val today = LocalDate.of(2026, 11, 22)
    private val at = LocalTime.of(17, 40)

    private fun day(back: Long, value: Int, minutesOff: Long = 0): Pair<Instant, Int> =
        today.minusDays(back).atTime(at).plusMinutes(minutesOff).toInstant(ZoneOffset.UTC) to value

    @Test
    fun `fewer than five comparable days is NOT_ENOUGH_DATA`() {
        val four = (1L..4L).map { day(it, 20) }
        assertThat(SleepStressRules.usual(40, at, today, ZoneOffset.UTC, four)).isEqualTo(SleepStressRules.Usual(StressUsual.NOT_ENOUGH_DATA, 4))
    }

    @Test
    fun `only snapshots within 60 minutes of the same local time count`() {
        val snapshots = (1L..5L).map { day(it, 20, minutesOff = 60) } + day(6, 20, minutesOff = 61)
        assertThat(SleepStressRules.usual(20, at, today, ZoneOffset.UTC, snapshots).n).isEqualTo(5)
    }

    @Test
    fun `ABOVE at mean plus sd, IN_LINE just below, BELOW at mean minus sd`() {
        // values 20, 22, 24, 26, 28: mean 24, sample sd 3.16
        val snapshots = listOf(20, 22, 24, 26, 28).mapIndexed { i, v -> day(i + 1L, v) }
        fun usual(v: Int) = SleepStressRules.usual(v, at, today, ZoneOffset.UTC, snapshots).usual
        assertThat(usual(28)).isEqualTo(StressUsual.ABOVE)
        assertThat(usual(27)).isEqualTo(StressUsual.IN_LINE)
        assertThat(usual(21)).isEqualTo(StressUsual.IN_LINE)
        assertThat(usual(20)).isEqualTo(StressUsual.BELOW)
    }

    @Test
    fun `the SD is floored at 1 so a flat history does not flip on one point`() {
        val flat = (1L..5L).map { day(it, 24) }
        assertThat(SleepStressRules.usual(25, at, today, ZoneOffset.UTC, flat).usual).isEqualTo(StressUsual.ABOVE)
        assertThat(SleepStressRules.usual(24, at, today, ZoneOffset.UTC, flat).usual).isEqualTo(StressUsual.IN_LINE)
    }

    @Test
    fun `evening is BUSY above the usual and keeps the morning word otherwise`() {
        assertThat(SleepStressRules.evening(SleepStressState.GOOD, StressUsual.ABOVE)).isEqualTo(SleepStressState.BUSY)
        assertThat(SleepStressRules.evening(SleepStressState.SHORT, StressUsual.IN_LINE)).isEqualTo(SleepStressState.SHORT)
        assertThat(SleepStressRules.evening(SleepStressState.GOOD, StressUsual.BELOW)).isEqualTo(SleepStressState.GOOD)
        assertThat(SleepStressRules.evening(SleepStressState.GOOD, StressUsual.NOT_ENOUGH_DATA)).isEqualTo(SleepStressState.GOOD)
    }

    @Test
    fun `debt needs four nights with both values`() {
        val d = LocalDate.of(2026, 11, 1)
        val three = (0L..2L).map { SleepDay(d.plusDays(it), 400, 450) } + SleepDay(d.plusDays(3), null, 450)
        assertThat(SleepStressRules.debt(three)).isNull()
        val four = (0L..2L).map { SleepDay(d.plusDays(it), 400, 450) } + SleepDay(d.plusDays(3), 500, 450)
        assertThat(SleepStressRules.debt(four)).isEqualTo(150)
    }
}

class NightAndWakeTest {
    private val today = LocalDate.of(2026, 11, 22)

    @Test
    fun `four same-day arrivals are not enough, five give the median rounded to five minutes`() {
        val times = listOf("07:31", "07:33", "09:31", "07:29", "07:34")
        val arrivals = times.mapIndexed { i, t -> today.minusDays(i + 1L).let { d -> d to d.atTime(LocalTime.parse(t)).toInstant(ZoneOffset.UTC) } }.toMap()
        assertThat(NightArrival.expected(arrivals.filterKeys { it != today.minusDays(5) }, today, ZoneOffset.UTC)).isEqualTo(null to 0)
        assertThat(NightArrival.expected(arrivals, today, ZoneOffset.UTC)).isEqualTo(LocalTime.of(7, 35) to 5)
    }

    @Test
    fun `an arrival on another date than its night is ignored`() {
        val arrivals = (1L..5L).associate { back -> today.minusDays(back) to today.minusDays(back).atTime(7, 30).toInstant(ZoneOffset.UTC) }
            .plus(today.minusDays(6) to today.minusDays(4).atTime(8, 0).toInstant(ZoneOffset.UTC))
        assertThat(NightArrival.expected(arrivals, today, ZoneOffset.UTC).second).isEqualTo(5)
    }

    @Test
    fun `usual wake needs five of the last fourteen nights`() {
        val four = (0L..3L).associate { today.minusDays(it) to today.minusDays(it).atTime(7, 5).toInstant(ZoneOffset.UTC) }
        assertThat(Bedtime.usualWake(four, today, ZoneOffset.UTC)).isNull()
        val five = four + (today.minusDays(13) to today.minusDays(13).atTime(6, 0).toInstant(ZoneOffset.UTC))
        assertThat(Bedtime.usualWake(five, today, ZoneOffset.UTC)).isEqualTo(LocalTime.of(7, 5))
        val outside = four + (today.minusDays(14) to today.minusDays(14).atTime(6, 0).toInstant(ZoneOffset.UTC))
        assertThat(Bedtime.usualWake(outside, today, ZoneOffset.UTC)).isNull()
    }
}
