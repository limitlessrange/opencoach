package dev.garmincoach.core.fitness

import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.Load
import dev.garmincoach.core.dashboard.RangeStatus
import dev.garmincoach.core.dashboard.TrendDirection
import dev.garmincoach.core.insights.Valence
import dev.garmincoach.core.model.Vo2MaxSport
import dev.garmincoach.core.port.FitnessAgePoint
import dev.garmincoach.core.status.AvailabilityStatus
import dev.garmincoach.core.status.AvailabilityUnit
import dev.garmincoach.core.status.RecoveryState
import dev.garmincoach.core.status.m
import dev.garmincoach.core.status.range
import dev.garmincoach.core.status.statusDashboard
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0020 sections 2 and 3: every threshold at, below and above its edge. */
class WeekVerdictRulesTest {
    // 2026-11-22 is a Sunday.
    private val end = LocalDate.of(2026, 11, 22)

    private fun day(
        date: LocalDate,
        rhr: Int? = 50,
        hrv: Int? = 60,
        ratio: Double? = 1.0,
        state: RecoveryState? = RecoveryState.RECOVERED,
        rhrSd: Double? = null,
        hrvSd: Double? = null,
    ): Dashboard {
        val status = if (state == null) RangeStatus.NO_DATA else RangeStatus.IN_RANGE
        val bad = state == RecoveryState.BEHIND
        return statusDashboard(
            hrv = m(hrv, sd28 = hrvSd), rhr = m(rhr, sd28 = rhrSd),
            hrvRange = range(if (bad) RangeStatus.BELOW else status),
            rhrRange = range(if (bad) RangeStatus.ABOVE else status),
            bbRange = range(if (bad) RangeStatus.BELOW else status),
        ).copy(date = date, load = Load(640.0, 450.7, ratio))
    }

    /** One value per day: [then] over `[E-55, E-28]` and [now] over `[E-27, E]`. */
    private class World(var thenRhr: Int? = 50, var nowRhr: Int? = 50, var thenHrv: Int? = 60, var nowHrv: Int? = 60)

    private fun inputs(
        w: World = World(),
        ratio: Double? = 1.0,
        recovery: (Int) -> RecoveryState? = { RecoveryState.RECOVERED },
        vo2: List<Pair<LocalDate, Double>> = emptyList(),
        fitnessAge: List<FitnessAgePoint> = emptyList(),
        first: LocalDate? = end.minusDays(200),
        rhrSd: Double? = null,
        hrvSd: Double? = null,
        rhrNull: Set<Long> = emptySet(),
    ): WeekInputs {
        val dashboards = (0L..70L).associate { back ->
            val d = end.minusDays(back)
            val isNow = back <= 27
            d to day(
                d,
                // beyond E-55 a different value must not leak into the then side
                rhr = if (back in rhrNull) null else if (back >= 56) 99 else if (isNow) w.nowRhr else w.thenRhr,
                hrv = if (isNow) w.nowHrv else w.thenHrv,
                ratio = if (back == 0L) ratio else 1.0,
                state = if (back <= 6) recovery(back.toInt()) else RecoveryState.RECOVERED,
                rhrSd = rhrSd, hrvSd = hrvSd,
            )
        }
        return WeekInputs(dashboards, Vo2MaxSport.GENERIC, vo2, fitnessAge, first)
    }

    private fun row(e: WeekEvaluation, s: WeekSignal) = e.evidence.single { it.signal == s }
    private fun eval(i: WeekInputs) = WeekVerdictRules.evaluate(end, i)

    // ---- shape --------------------------------------------------------------------------------------------------

    @Test
    fun `there are always 6 rows in contract order`() {
        val e = eval(inputs())
        assertThat(e.evidence.map { it.signal }).containsExactly(
            WeekSignal.VO2_MAX, WeekSignal.FITNESS_AGE, WeekSignal.RESTING_HR, WeekSignal.HRV, WeekSignal.LOAD, WeekSignal.RECOVERY,
        )
        assertThat(eval(inputs(first = null)).evidence).hasSize(6)
    }

    // ---- row 1: VO2 max -----------------------------------------------------------------------------------------

    private fun vo2Rows(now: Double, then: Double) = listOf(end.minusDays(84) to then, end.minusDays(3) to now)

    @Test
    fun `VO2 change below 1 is STABLE, at 1 it is UP and pushes FITTER, above too`() {
        val below = row(eval(inputs(vo2 = vo2Rows(47.1, 46.2))), WeekSignal.VO2_MAX)
        assertThat(below.direction).isEqualTo(TrendDirection.STABLE)
        assertThat(below.push).isEqualTo(WeekPush.NONE)
        assertThat(below.valence).isNull()
        assertThat(below.judged).isTrue()

        val at = row(eval(inputs(vo2 = vo2Rows(47.2, 46.2))), WeekSignal.VO2_MAX)
        assertThat(at.direction).isEqualTo(TrendDirection.UP)
        assertThat(at.valence).isEqualTo(Valence.BETTER)
        assertThat(at.push).isEqualTo(WeekPush.FITTER)
        assertThat(at.now).isEqualTo(47.2)
        assertThat(at.then).isEqualTo(46.2)

        assertThat(row(eval(inputs(vo2 = vo2Rows(47.3, 46.2))), WeekSignal.VO2_MAX).push).isEqualTo(WeekPush.FITTER)
    }

    @Test
    fun `VO2 DOWN by 1_0 is WORSE and pushes nothing`() {
        val r = row(eval(inputs(vo2 = vo2Rows(45.2, 46.2))), WeekSignal.VO2_MAX)
        assertThat(r.direction).isEqualTo(TrendDirection.DOWN)
        assertThat(r.valence).isEqualTo(Valence.WORSE)
        assertThat(r.push).isEqualTo(WeekPush.NONE)
    }

    @Test
    fun `VO2 then is the newest value within 28 days around E-84, edges included`() {
        fun then(daysBack: Long) = row(eval(inputs(vo2 = listOf(end.minusDays(daysBack) to 40.0, end.minusDays(2) to 47.0))), WeekSignal.VO2_MAX)

        assertThat(then(112).then).isEqualTo(40.0)
        assertThat(then(56).then).isEqualTo(40.0)
        assertThat(then(113).then).isNull()
        assertThat(then(55).then).isNull()
        assertThat(then(113).direction).isNull()
        assertThat(then(113).judged).isFalse()
    }

    @Test
    fun `W14 VO2 then is a different earlier reading, the same reading is not a comparison`() {
        // one reading, inside the window around E-84 and also the latest: now and then would be the same one
        val same = row(eval(inputs(vo2 = listOf(end.minusDays(60) to 47.0))), WeekSignal.VO2_MAX)
        assertThat(same.now).isEqualTo(47.0)
        assertThat(same.then).isNull()
        assertThat(same.direction).isNull()
        assertThat(same.judged).isFalse()

        // two readings on different dates: the earlier one is then
        val two = row(eval(inputs(vo2 = listOf(end.minusDays(70) to 45.0, end.minusDays(60) to 47.0))), WeekSignal.VO2_MAX)
        assertThat(two.then).isEqualTo(45.0)
        assertThat(two.judged).isTrue()
        assertThat(two.push).isEqualTo(WeekPush.FITTER)

        // a reading on the same date as the latest is that reading
        val sameDay = row(eval(inputs(vo2 = listOf(end.minusDays(60) to 47.0, end.minusDays(60) to 47.0))), WeekSignal.VO2_MAX)
        assertThat(sameDay.then).isNull()
    }

    @Test
    fun `W14 fitness age then is a snapshot strictly before the one now comes from`() {
        val same = row(eval(inputs(fitnessAge = listOf(fa(end.minusDays(90), 38.0)))), WeekSignal.FITNESS_AGE)
        assertThat(same.now).isEqualTo(38.0)
        assertThat(same.then).isNull()
        assertThat(same.judged).isFalse()

        val two = row(eval(inputs(fitnessAge = listOf(fa(end.minusDays(100), 40.0), fa(end.minusDays(90), 38.0)))), WeekSignal.FITNESS_AGE)
        assertThat(two.then).isEqualTo(40.0)
        assertThat(two.judged).isTrue()
        assertThat(two.push).isEqualTo(WeekPush.FITTER)
    }

    @Test
    fun `VO2 uses the value on or before E only`() {
        val r = row(eval(inputs(vo2 = listOf(end.minusDays(84) to 46.0, end to 47.5, end.plusDays(1) to 60.0))), WeekSignal.VO2_MAX)
        assertThat(r.now).isEqualTo(47.5)
    }

    // ---- row 2: fitness age -------------------------------------------------------------------------------------

    private fun fa(date: LocalDate, v: Double?) = FitnessAgePoint(date, v, 40, null)

    @Test
    fun `fitness age DOWN by 1_0 pushes FITTER, 0_9 is STABLE, UP by 1_0 is WORSE and pushes nothing`() {
        fun faRow(now: Double) = row(eval(inputs(fitnessAge = listOf(fa(end.minusDays(84), 38.5), fa(end.minusDays(1), now)))), WeekSignal.FITNESS_AGE)

        assertThat(faRow(37.6).direction).isEqualTo(TrendDirection.STABLE)
        assertThat(faRow(37.6).push).isEqualTo(WeekPush.NONE)
        val down = faRow(37.5)
        assertThat(down.direction).isEqualTo(TrendDirection.DOWN)
        assertThat(down.valence).isEqualTo(Valence.BETTER)
        assertThat(down.push).isEqualTo(WeekPush.FITTER)
        assertThat(faRow(36.0).push).isEqualTo(WeekPush.FITTER)
        val up = faRow(39.5)
        assertThat(up.direction).isEqualTo(TrendDirection.UP)
        assertThat(up.valence).isEqualTo(Valence.WORSE)
        assertThat(up.push).isEqualTo(WeekPush.NONE)
    }

    @Test
    fun `fitness age is context until a snapshot exists on or before E-84`() {
        fun fitnessRow(thenDaysBack: Long) =
            row(eval(inputs(fitnessAge = listOf(fa(end.minusDays(thenDaysBack), 40.0), fa(end, 38.5)))), WeekSignal.FITNESS_AGE)

        val context = fitnessRow(83)
        assertThat(context.now).isEqualTo(38.5)
        assertThat(context.then).isNull()
        assertThat(context.direction).isNull()
        assertThat(context.push).isEqualTo(WeekPush.NONE)
        assertThat(context.judged).isFalse()

        assertThat(fitnessRow(84).then).isEqualTo(40.0)
        assertThat(fitnessRow(84).judged).isTrue()
    }

    // ---- rows 3 and 4 -------------------------------------------------------------------------------------------

    @Test
    fun `RHR bar is half the fixed margin 2 bpm, a change of 0 is STABLE, 1 is UP CAREFUL, DOWN 1 is FITTER`() {
        fun r(delta: Int, sd: Double? = null) = row(eval(inputs(World(nowRhr = 50 + delta), rhrSd = sd)), WeekSignal.RESTING_HR)

        assertThat(r(0).direction).isEqualTo(TrendDirection.STABLE)
        val up = r(1)
        assertThat(up.direction).isEqualTo(TrendDirection.UP)
        assertThat(up.valence).isEqualTo(Valence.WORSE)
        assertThat(up.push).isEqualTo(WeekPush.CAREFUL)
        assertThat(r(3).push).isEqualTo(WeekPush.CAREFUL)
        val down = r(-1)
        assertThat(down.valence).isEqualTo(Valence.BETTER)
        assertThat(down.push).isEqualTo(WeekPush.FITTER)
    }

    @Test
    fun `RHR bar uses 0_5 x the 28-day SD of E when it is above zero`() {
        // sd 4.0 -> bar 2.0: a 1 bpm change is STABLE with the SD, UP with the fixed margin (bar 1.0)
        assertThat(row(eval(inputs(World(nowRhr = 51), rhrSd = 4.0)), WeekSignal.RESTING_HR).direction).isEqualTo(TrendDirection.STABLE)
        assertThat(row(eval(inputs(World(nowRhr = 52), rhrSd = 4.0)), WeekSignal.RESTING_HR).direction).isEqualTo(TrendDirection.UP)
        assertThat(row(eval(inputs(World(nowRhr = 51), rhrSd = 0.0)), WeekSignal.RESTING_HR).direction).isEqualTo(TrendDirection.UP)
        assertThat(row(eval(inputs(World(nowRhr = 51), rhrSd = null)), WeekSignal.RESTING_HR).direction).isEqualTo(TrendDirection.UP)
    }

    @Test
    fun `HRV bar is half the fixed margin 3 ms, UP is better and DOWN is CAREFUL`() {
        fun r(delta: Int) = row(eval(inputs(World(nowHrv = 60 + delta))), WeekSignal.HRV)

        assertThat(r(1).direction).isEqualTo(TrendDirection.STABLE)
        assertThat(r(1).push).isEqualTo(WeekPush.NONE)
        val up = r(2)
        assertThat(up.direction).isEqualTo(TrendDirection.UP)
        assertThat(up.valence).isEqualTo(Valence.BETTER)
        assertThat(up.push).isEqualTo(WeekPush.FITTER)
        val down = r(-2)
        assertThat(down.direction).isEqualTo(TrendDirection.DOWN)
        assertThat(down.valence).isEqualTo(Valence.WORSE)
        assertThat(down.push).isEqualTo(WeekPush.CAREFUL)
        // sd 4.0 -> bar 2.0: a change of 1 is below, a change of 2 is exactly at the bar and counts
        assertThat(row(eval(inputs(World(nowHrv = 61), hrvSd = 4.0)), WeekSignal.HRV).direction).isEqualTo(TrendDirection.STABLE)
        assertThat(row(eval(inputs(World(nowHrv = 62), hrvSd = 4.0)), WeekSignal.HRV).direction).isEqualTo(TrendDirection.UP)
    }

    @Test
    fun `a mean side needs 14 values, 13 give no mean, direction, valence or push`() {
        val ok = row(eval(inputs(World(nowRhr = 55), rhrNull = (0L..13L).toSet())), WeekSignal.RESTING_HR)
        assertThat(ok.now).isEqualTo(55.0)
        assertThat(ok.judged).isTrue()
        assertThat(ok.push).isEqualTo(WeekPush.CAREFUL)

        val short = row(eval(inputs(World(nowRhr = 55), rhrNull = (0L..14L).toSet())), WeekSignal.RESTING_HR)
        assertThat(short.now).isNull()
        assertThat(short.then).isEqualTo(50.0)
        assertThat(short.direction).isNull()
        assertThat(short.valence).isNull()
        assertThat(short.push).isEqualTo(WeekPush.NONE)
        assertThat(short.judged).isFalse()

        // the then side: values of [E-55, E-28] are 28 days, null out 14 (ok) and 15 (short)
        val thenOk = row(eval(inputs(World(nowRhr = 55), rhrNull = (28L..41L).toSet())), WeekSignal.RESTING_HR)
        assertThat(thenOk.then).isEqualTo(50.0)
        val thenShort = row(eval(inputs(World(nowRhr = 55), rhrNull = (28L..42L).toSet())), WeekSignal.RESTING_HR)
        assertThat(thenShort.then).isNull()
        assertThat(thenShort.push).isEqualTo(WeekPush.NONE)
    }

    @Test
    fun `the windows are E-27 to E and E-55 to E-28`() {
        // a day 28 back holds the then side, 27 back the now side
        val atEdge = inputs(World(thenRhr = 40, nowRhr = 50))
        val r = row(eval(atEdge), WeekSignal.RESTING_HR)
        assertThat(r.then).isEqualTo(40.0)
        assertThat(r.now).isEqualTo(50.0)
    }

    // ---- row 5: load --------------------------------------------------------------------------------------------

    @Test
    fun `LOAD ratio 1_3 is not careful, above 1_3 is, 1_49 is not strong, 1_5 is`() {
        fun load(ratio: Double?) = row(eval(inputs(ratio = ratio)), WeekSignal.LOAD)

        val at = load(1.3)
        assertThat(at.push).isEqualTo(WeekPush.NONE)
        assertThat(at.valence).isNull()
        assertThat(at.judged).isTrue()
        assertThat(at.now).isEqualTo(1.3)

        val above = load(1.31)
        assertThat(above.push).isEqualTo(WeekPush.CAREFUL)
        assertThat(above.valence).isEqualTo(Valence.WORSE)
        assertThat(above.strong).isFalse()
        assertThat(load(1.49).strong).isFalse()
        assertThat(load(1.5).strong).isTrue()
        assertThat(load(1.5).push).isEqualTo(WeekPush.CAREFUL)
        assertThat(above.acute7d).isEqualTo(640.0)
        assertThat(above.chronic28dWeekly).isEqualTo(450.7)
    }

    @Test
    fun `LOAD without a ratio is not judged and carries no numbers`() {
        val r = row(eval(inputs(ratio = null)), WeekSignal.LOAD)
        assertThat(r.now).isNull()
        assertThat(r.judged).isFalse()
        assertThat(r.push).isEqualTo(WeekPush.NONE)
        assertThat(r.strong).isFalse()
        assertThat(r.acute7d).isNull()
    }

    @Test
    fun `only LOAD carries strong and the load numbers`() {
        val e = eval(inputs(ratio = 1.6))
        assertThat(e.evidence.filter { it.signal != WeekSignal.LOAD }).allSatisfy {
            assertThat(it.strong).isFalse()
            assertThat(it.acute7d).isNull()
            assertThat(it.chronic28dWeekly).isNull()
        }
    }

    // ---- row 6: recovery ----------------------------------------------------------------------------------------

    /** [recovered] of the 7 mornings RECOVERED, [behind] BEHIND, the rest without a state. */
    private fun mornings(recovered: Int, behind: Int): (Int) -> RecoveryState? = { back ->
        when {
            back < recovered -> RecoveryState.RECOVERED
            back < recovered + behind -> RecoveryState.BEHIND
            else -> null
        }
    }

    @Test
    fun `RECOVERY is judged from 4 mornings, CAREFUL when twice the recovered ones is below the judged ones`() {
        fun r(recovered: Int, behind: Int) = row(eval(inputs(recovery = mornings(recovered, behind))), WeekSignal.RECOVERY)

        val three = r(0, 3)
        assertThat(three.of).isEqualTo(3)
        assertThat(three.judged).isFalse()
        assertThat(three.push).isEqualTo(WeekPush.NONE)

        val half = r(2, 2) // 2 * 2 < 4 is false
        assertThat(half.judged).isTrue()
        assertThat(half.push).isEqualTo(WeekPush.NONE)
        assertThat(half.valence).isNull()

        val low = r(1, 3)
        assertThat(low.push).isEqualTo(WeekPush.CAREFUL)
        assertThat(low.valence).isEqualTo(Valence.WORSE)
        assertThat(low.now).isEqualTo(1.0)
        assertThat(low.of).isEqualTo(4)

        assertThat(r(3, 4).push).isEqualTo(WeekPush.CAREFUL) // 6 < 7
        assertThat(r(4, 3).push).isEqualTo(WeekPush.NONE) // 8 < 7 false
    }

    @Test
    fun `the served recovery state of today replaces the stored one when E is today`() {
        val i = inputs(recovery = { RecoveryState.RECOVERED })

        val stored = WeekVerdictRules.evaluate(end, i)
        val served = WeekVerdictRules.evaluate(end, i, TodayRecovery(end, null))

        assertThat(row(stored, WeekSignal.RECOVERY).of).isEqualTo(7)
        assertThat(row(served, WeekSignal.RECOVERY).of).isEqualTo(6)
        assertThat(row(served, WeekSignal.RECOVERY).now).isEqualTo(6.0)
    }

    // ---- history ------------------------------------------------------------------------------------------------

    @Test
    fun `the verdict needs 55 days since the first stored day, one less is LEARNING`() {
        val ok = eval(inputs(first = end.minusDays(55)))
        assertThat(ok.verdict).isEqualTo(WeekVerdict.STABLE)
        assertThat(ok.availability.status).isEqualTo(AvailabilityStatus.OK)

        val learning = eval(inputs(first = end.minusDays(54)))
        assertThat(learning.verdict).isNull()
        assertThat(learning.availability.status).isEqualTo(AvailabilityStatus.LEARNING)
        assertThat(learning.availability.have).isEqualTo(55)
        assertThat(learning.availability.need).isEqualTo(56)
        assertThat(learning.availability.unit).isEqualTo(AvailabilityUnit.DAYS)
        assertThat(learning.signals).isEmpty()
        assertThat(learning.evidence).hasSize(6)
    }

    @Test
    fun `LEARNING counts the stored days and caps at 55, an empty store has 0`() {
        assertThat(eval(inputs(first = end.minusDays(30))).availability.have).isEqualTo(31)
        assertThat(eval(inputs(first = end)).availability.have).isEqualTo(1)
        assertThat(eval(inputs(first = end.plusDays(3))).availability.have).isEqualTo(0)
        val none = eval(inputs(first = null))
        assertThat(none.verdict).isNull()
        assertThat(none.availability.have).isEqualTo(0)
        assertThat(none.availability.need).isEqualTo(56)
    }

    // ---- verdict ------------------------------------------------------------------------------------------------

    @Test
    fun `fewer than 3 judged rows of rows 3 to 6 is NO_DATA`() {
        // RHR judged, HRV judged, LOAD and RECOVERY not: 2 judged
        val two = eval(inputs(ratio = null, recovery = mornings(0, 3)))
        assertThat(two.verdict).isNull()
        assertThat(two.availability.status).isEqualTo(AvailabilityStatus.NO_DATA)
        assertThat(two.signals).isEmpty()

        // a third judged row (LOAD) is enough
        assertThat(eval(inputs(ratio = 1.0, recovery = mornings(0, 3))).verdict).isEqualTo(WeekVerdict.STABLE)
    }

    @Test
    fun `VO2 and fitness age do not count as judged rows`() {
        val e = eval(inputs(ratio = null, recovery = mornings(0, 3), vo2 = vo2Rows(48.0, 46.0), fitnessAge = listOf(fa(end.minusDays(84), 40.0), fa(end, 38.0))))
        assertThat(e.verdict).isNull()
        assertThat(e.availability.status).isEqualTo(AvailabilityStatus.NO_DATA)
    }

    @Test
    fun `LEARNING wins over NO_DATA`() {
        val e = eval(inputs(first = end.minusDays(10), ratio = null, recovery = mornings(0, 3)))
        assertThat(e.availability.status).isEqualTo(AvailabilityStatus.LEARNING)
    }

    @Test
    fun `a strong LOAD alone is STABLE (W15), a single careful row is STABLE`() {
        val strong = eval(inputs(ratio = 1.5))
        assertThat(strong.verdict).isEqualTo(WeekVerdict.STABLE)
        assertThat(strong.signals).isEmpty()
        assertThat(row(strong, WeekSignal.LOAD).strong).isTrue()

        val one = eval(inputs(ratio = 1.49))
        assertThat(one.verdict).isEqualTo(WeekVerdict.STABLE)
        assertThat(one.signals).isEmpty()
    }

    @Test
    fun `a strong LOAD with one body row careful is WATCH with LOAD first (W15, W9)`() {
        val e = eval(inputs(World(nowRhr = 53), ratio = 1.5))
        assertThat(e.verdict).isEqualTo(WeekVerdict.WATCH)
        assertThat(e.signals).containsExactly(WeekSignal.LOAD, WeekSignal.RESTING_HR)

        val recovery = eval(inputs(ratio = 1.5, recovery = mornings(1, 6)))
        assertThat(recovery.verdict).isEqualTo(WeekVerdict.WATCH)
        assertThat(recovery.signals).containsExactly(WeekSignal.LOAD, WeekSignal.RECOVERY)
    }

    @Test
    fun `a LOAD above 1_3 that is not strong with one body row is WATCH in row order, without a body row it is STABLE`() {
        val e = eval(inputs(World(nowRhr = 53), ratio = 1.31))
        assertThat(e.verdict).isEqualTo(WeekVerdict.WATCH)
        assertThat(e.signals).containsExactly(WeekSignal.RESTING_HR, WeekSignal.LOAD)

        val none = eval(inputs(ratio = 1.49))
        assertThat(none.verdict).isEqualTo(WeekVerdict.STABLE)
        // LOAD exactly at 1.3 is not careful, so a body row alone stays STABLE
        assertThat(eval(inputs(World(nowRhr = 53), ratio = 1.3)).verdict).isEqualTo(WeekVerdict.STABLE)
    }

    @Test
    fun `two body rows are WATCH without LOAD`() {
        val e = eval(inputs(World(nowRhr = 53, nowHrv = 54), ratio = 1.0))
        assertThat(e.verdict).isEqualTo(WeekVerdict.WATCH)
        assertThat(e.signals).containsExactly(WeekSignal.RESTING_HR, WeekSignal.HRV)
    }

    @Test
    fun `two careful rows are WATCH`() {
        val e = eval(inputs(World(nowRhr = 53), ratio = 1.4))
        assertThat(e.verdict).isEqualTo(WeekVerdict.WATCH)
        assertThat(e.signals).containsExactly(WeekSignal.RESTING_HR, WeekSignal.LOAD)
    }

    @Test
    fun `WATCH outranks FITTER`() {
        // W15: a strong LOAD alone is only one careful row, so FITTER is blocked (careful != 0) and the verdict is STABLE
        val e = eval(inputs(World(nowRhr = 47, nowHrv = 66), ratio = 1.5))
        assertThat(e.verdict).isEqualTo(WeekVerdict.STABLE)
        val twoCareful = eval(inputs(World(nowRhr = 47, nowHrv = 66), ratio = 1.4, recovery = mornings(1, 6), vo2 = vo2Rows(48.0, 46.0)))
        assertThat(twoCareful.verdict).isEqualTo(WeekVerdict.WATCH)
    }

    @Test
    fun `two FITTER pushes and no careful row are FITTER`() {
        val e = eval(inputs(World(nowRhr = 48, nowHrv = 64)))
        assertThat(e.verdict).isEqualTo(WeekVerdict.FITTER)
        assertThat(e.signals).containsExactly(WeekSignal.RESTING_HR, WeekSignal.HRV)

        // one fitter push is STABLE
        assertThat(eval(inputs(World(nowRhr = 48))).verdict).isEqualTo(WeekVerdict.STABLE)
        // two fitter pushes with one careful row are STABLE (not WATCH: only one careful)
        assertThat(eval(inputs(World(nowRhr = 48, nowHrv = 64), ratio = 1.4)).verdict).isEqualTo(WeekVerdict.STABLE)
    }

    @Test
    fun `VO2 and fitness age can push FITTER`() {
        val e = eval(inputs(vo2 = vo2Rows(48.0, 46.0), fitnessAge = listOf(fa(end.minusDays(84), 40.0), fa(end, 38.0))))
        assertThat(e.verdict).isEqualTo(WeekVerdict.FITTER)
        assertThat(e.signals).containsExactly(WeekSignal.VO2_MAX, WeekSignal.FITNESS_AGE)
    }

    @Test
    fun `a VO2 or fitness age row with valence WORSE blocks FITTER`() {
        val fit = World(nowRhr = 48, nowHrv = 64)
        assertThat(eval(inputs(fit)).verdict).isEqualTo(WeekVerdict.FITTER)

        assertThat(eval(inputs(fit, vo2 = vo2Rows(45.0, 46.5))).verdict).isEqualTo(WeekVerdict.STABLE)
        assertThat(eval(inputs(fit, fitnessAge = listOf(fa(end.minusDays(84), 38.0), fa(end, 40.0)))).verdict).isEqualTo(WeekVerdict.STABLE)
    }

    @Test
    fun `signals are the rows pushing the verdict's way in row order, at most 2`() {
        val watch = eval(inputs(World(nowRhr = 53, nowHrv = 54), recovery = mornings(0, 7)))
        assertThat(watch.verdict).isEqualTo(WeekVerdict.WATCH)
        assertThat(watch.signals).containsExactly(WeekSignal.RESTING_HR, WeekSignal.HRV)

        val fitter = eval(inputs(World(nowRhr = 48, nowHrv = 64), vo2 = vo2Rows(48.0, 46.0)))
        assertThat(fitter.verdict).isEqualTo(WeekVerdict.FITTER)
        assertThat(fitter.signals).containsExactly(WeekSignal.VO2_MAX, WeekSignal.RESTING_HR)
    }

    @Test
    fun `for a strong WATCH the LOAD comes first`() {
        val e = eval(inputs(World(nowRhr = 53, nowHrv = 54), ratio = 1.6))
        assertThat(e.verdict).isEqualTo(WeekVerdict.WATCH)
        assertThat(e.signals).containsExactly(WeekSignal.LOAD, WeekSignal.RESTING_HR)
    }
}
