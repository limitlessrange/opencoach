package dev.opencoach.core.dashboard

import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.owner.*
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

class DashboardServiceTest {
    private val d = LocalDate.of(2026, 11, 19)
    private val inputs = FakeDashboardInputs()
    private val service = DashboardService(inputs)

    private fun at(daysBack: Long) = d.minusDays(daysBack)

    /** 29 days (D-28..D) with stable values; today's sleep score is 85, BB at wake 73, load 100/day. */
    private fun fullStore() {
        for (back in 28L downTo 0L) {
            val date = at(back)
            inputs.put(
                emptyDay(date).copy(
                    sleepScore = if (back == 0L) 85 else 80, sleepSeconds = 27000, sleepEnd = wakeOf(date),
                    hrvLastNight = 60, hrvLowUpper = 45, hrvBalancedLow = 52, hrvBalancedUpper = 71,
                    restingHeartRate = 50, stressAvg = 30, steps = 8000,
                    intensityMinutesModerate = 20, intensityMinutesVigorous = 10,
                ),
            )
            inputs.samples += BodyBatterySample(wakeOf(date), if (back == 0L) 73 else 70)
            inputs.loads[date] = 100.0
        }
    }

    private fun factor(r: Readiness, key: FactorKey) = r.factors.first { it.key == key }

    /** 70 irregular days (gaps, nulls, varying loads, samples in and just outside each wake window). */
    private fun irregularStore() {
        for (back in 69L downTo 0L) {
            val date = at(back)
            val i = back.toInt()
            if (i % 9 == 4) continue // a day without any row
            inputs.put(
                emptyDay(date).copy(
                    sleepScore = if (i % 7 == 3) null else 60 + (i * 13) % 35,
                    sleepSeconds = 21000 + (i * 977) % 9000,
                    sleepEnd = if (i % 11 == 5) null else wakeOf(date).plusSeconds(((i * 431) % 5400).toLong() - 1800),
                    hrvLastNight = 40 + (i * 7) % 30, hrvLowUpper = 45, hrvBalancedLow = 52, hrvBalancedUpper = 71,
                    restingHeartRate = if (i % 5 == 2) null else 45 + (i * 3) % 12,
                    stressAvg = 20 + (i * 17) % 40, steps = 3000 + (i * 1231) % 12000,
                    intensityMinutesModerate = (i * 5) % 50, intensityMinutesVigorous = if (i % 6 == 1) null else (i * 3) % 25,
                ),
            )
            val wake = wakeOf(date)
            inputs.samples += BodyBatterySample(wake.minus(Duration.ofMinutes(31)), 10 + i % 50)
            inputs.samples += BodyBatterySample(wake.plus(Duration.ofMinutes((i % 50).toLong())), 30 + (i * 7) % 60)
            inputs.samples += BodyBatterySample(wake.plus(Duration.ofMinutes(61)), 99)
            if (i % 4 != 0) inputs.loads[date] = 17.3 * (i % 8) + 0.1 * i
        }
        inputs.firstDay = at(69)
        inputs.lastSynced = Instant.parse("2026-11-19T07:31:02Z")
    }

    @Test
    fun `batched dashboards equal the single date dashboard of every date`() {
        irregularStore()
        val dates = (13L downTo 0L).map { at(it) } + listOf(at(40), at(41))
        val single = dates.associateWith { service.dashboard(it) }
        inputs.sampleQueries.clear()
        val batched = service.dashboards(dates)
        assertThat(batched).isEqualTo(single)
        assertThat(batched.keys).containsExactlyElementsOf(dates)
        assertThat(inputs.sampleQueries).hasSize(1)
    }

    @Test
    fun `dates more than 28 days apart are read apart, so the days between them are never read`() {
        irregularStore()
        val old = at(45)
        val dates = listOf(d, old, at(1))
        val single = dates.associateWith { service.dashboard(it) }
        inputs.sampleQueries.clear()

        assertThat(service.dashboards(dates)).isEqualTo(single)

        assertThat(inputs.sampleQueries).hasSize(2)
        assertThat(inputs.sampleQueries.first().second).describedAs("the old date's read ends at its own morning").isBefore(wakeOf(old.plusDays(1)))
        inputs.sampleQueries.clear()
        service.dashboards(listOf(d, at(28)))
        assertThat(inputs.sampleQueries).describedAs("28 days apart: the windows touch, one read").hasSize(1)
        inputs.sampleQueries.clear()
        service.dashboards(listOf(d, at(29)))
        assertThat(inputs.sampleQueries).describedAs("29 days apart").hasSize(2)
    }

    @Test
    fun `batched dashboards of no dates is empty and of one date equals dashboard`() {
        irregularStore()
        assertThat(service.dashboards(emptyList())).isEmpty()
        assertThat(service.dashboards(listOf(d, d))).isEqualTo(mapOf(d to service.dashboard(d)))
    }

    @Test
    fun `an empty store gives null values and insufficient data without throwing`() {
        val dash = service.dashboard(d)
        assertThat(dash.readiness.status).isEqualTo(ReadinessStatus.INSUFFICIENT_DATA)
        assertThat(dash.readiness.score).isNull()
        assertThat(dash.readiness.band).isNull()
        assertThat(dash.readiness.coverage).isEqualTo(0.0)
        assertThat(dash.readiness.factors).hasSize(5).allMatch { it.status == FactorStatus.MISSING }
        assertThat(factor(dash.readiness, FactorKey.SLEEP).missingReason).isEqualTo(MissingReason.NO_DATA)
        assertThat(factor(dash.readiness, FactorKey.LOAD).missingReason).isEqualTo(MissingReason.NOT_ENOUGH_HISTORY)
        assertThat(dash.sleep.score.value).isNull()
        assertThat(dash.sleep.score.baseline7d).isEqualTo(Baseline(null, 0, false))
        assertThat(dash.sleep.score.deltaVs7d).isNull()
        assertThat(dash.sleep.score.last7Days).hasSize(7).allMatch { it.value == null }
        assertThat(dash.sleep.stages).isEqualTo(SleepStages(null, null, null, null))
        assertThat(dash.hrv.band).isEqualTo(HrvBand(null, null, null))
        assertThat(dash.load).isEqualTo(Load(0.0, 0.0, null))
        assertThat(dash.lastSyncedAt).isNull()
    }

    @Test
    fun `a full store yields the hand computed readiness`() {
        fullStore()
        inputs.lastSynced = Instant.parse("2026-11-19T07:31:02Z")
        val dash = service.dashboard(d)
        val r = dash.readiness
        assertThat(r.status).isEqualTo(ReadinessStatus.OK)
        assertThat(r.coverage).isEqualTo(1.0)
        // sleep 85 -> 25.5, hrv 60>=52 -> 25.0, rhr 50 vs mean 50 -> 20.0, bb 73 -> 10.95 -> 11.0, load 1.0 -> 10.0
        assertThat(r.factors.map { it.contribution }).containsExactly(25.5, 25.0, 20.0, 11.0, 10.0)
        assertThat(r.score).isEqualTo(92)
        assertThat(r.band).isEqualTo(ReadinessBand.READY)
        assertThat(factor(r, FactorKey.HRV).reference).isEqualTo(FactorReference.Hrv(45, 52, 71))
        assertThat(factor(r, FactorKey.RESTING_HR).reference).isEqualTo(FactorReference.RestingHr(50.0))
        assertThat(factor(r, FactorKey.LOAD).reference).isEqualTo(FactorReference.LoadRatio(700.0, 700.0, 1.3))
        assertThat(factor(r, FactorKey.LOAD).value).isEqualTo(1.0)
        assertThat(dash.load).isEqualTo(Load(700.0, 700.0, 1.0))
        assertThat(dash.lastSyncedAt).isEqualTo(Instant.parse("2026-11-19T07:31:02Z"))
    }

    @Test
    fun `metrics carry value, baselines, delta and exactly seven days oldest first`() {
        fullStore()
        val m = service.dashboard(d).sleep.score
        assertThat(m.value).isEqualTo(85)
        assertThat(m.baseline7d).isEqualTo(Baseline(80.0, 7, true))
        assertThat(m.baseline28d).isEqualTo(Baseline(80.0, 28, true, 0.0))
        assertThat(m.deltaVs7d).isEqualTo(5.0)
        assertThat(m.last7Days.map { it.date }).containsExactlyElementsOf((6L downTo 0L).map { at(it) })
        assertThat(m.last7Days.last().value).isEqualTo(85)
    }

    @Test
    fun `28 day baseline carries the rounded sample sd only when valid, the 7 day baseline never`() {
        for (back in 1L..14L) inputs.put(emptyDay(at(back)).copy(sleepScore = if (back % 2 == 0L) 10 else 20))
        val valid = service.dashboard(d).sleep.score
        assertThat(valid.baseline28d).isEqualTo(Baseline(15.0, 14, true, 5.2))
        assertThat(valid.baseline7d.sd).isNull()
        inputs.days.remove(at(14))
        val invalid = service.dashboard(d).sleep.score
        assertThat(invalid.baseline28d).isEqualTo(Baseline(null, 13, false, null))
    }

    @Test
    fun `last7Days holds null for absent days and delta is null when the baseline is invalid`() {
        inputs.put(emptyDay(d).copy(sleepScore = 80))
        inputs.put(emptyDay(at(2)).copy(sleepScore = 70))
        val m = service.dashboard(d).sleep.score
        assertThat(m.last7Days.map { it.value }).containsExactly(null, null, null, null, 70, null, 80)
        assertThat(m.baseline7d).isEqualTo(Baseline(null, 1, false))
        assertThat(m.deltaVs7d).isNull()
    }

    @Test
    fun `delta is null when today has no value though the baseline is valid`() {
        fullStore()
        inputs.put(inputs.days.getValue(d).copy(sleepScore = null))
        val m = service.dashboard(d).sleep.score
        assertThat(m.baseline7d.valid).isTrue()
        assertThat(m.deltaVs7d).isNull()
    }

    @Test
    fun `delta is computed from the unrounded mean and then rounded half up`() {
        // 7d mean of 78, 78, 78, 79 = 78.25 (displayed 78.3); today 80 -> delta 1.75 -> 1.8 (not 80 - 78.3 = 1.7)
        inputs.put(emptyDay(d).copy(sleepScore = 80))
        listOf(1L to 78, 2L to 78, 3L to 78, 4L to 79).forEach { inputs.put(emptyDay(at(it.first)).copy(sleepScore = it.second)) }
        val m = service.dashboard(d).sleep.score
        assertThat(m.baseline7d.mean).isEqualTo(78.3)
        assertThat(m.deltaVs7d).isEqualTo(1.8)
    }

    @Test
    fun `hrv outcomes at the band edges`() {
        fullStore()
        fun hrv(x: Int?, low: Int? = 45, bal: Int? = 52) =
            inputs.put(inputs.days.getValue(d).copy(hrvLastNight = x, hrvLowUpper = low, hrvBalancedLow = bal))
        hrv(52)
        assertThat(factor(service.dashboard(d).readiness, FactorKey.HRV).subScore).isEqualTo(100.0)
        hrv(48)
        assertThat(factor(service.dashboard(d).readiness, FactorKey.HRV).subScore).isEqualTo(77.1)
        hrv(30)
        assertThat(factor(service.dashboard(d).readiness, FactorKey.HRV).subScore).isEqualTo(40.0)
        hrv(0)
        val zero = factor(service.dashboard(d).readiness, FactorKey.HRV)
        assertThat(zero.status).isEqualTo(FactorStatus.OK)
        assertThat(zero.value).isEqualTo(0.0)
        assertThat(zero.subScore).isEqualTo(0.0)
    }

    @Test
    fun `hrv missing reasons follow R5`() {
        fullStore()
        fun reason(day: DayInputs): MissingReason? {
            inputs.put(day)
            val f = factor(service.dashboard(d).readiness, FactorKey.HRV)
            assertThat(f.status).isEqualTo(FactorStatus.MISSING)
            assertThat(f.reference).isNull()
            assertThat(f.value).isNull()
            return f.missingReason
        }
        val base = inputs.days.getValue(d)
        assertThat(reason(base.copy(hrvLastNight = null))).isEqualTo(MissingReason.NO_DATA)
        assertThat(reason(base.copy(hrvLastNight = null, hrvLowUpper = null))).isEqualTo(MissingReason.NO_DATA)
        assertThat(reason(base.copy(hrvLowUpper = null))).isEqualTo(MissingReason.BASELINE_NOT_READY)
        assertThat(reason(base.copy(hrvBalancedLow = null))).isEqualTo(MissingReason.BASELINE_NOT_READY)
        assertThat(reason(base.copy(hrvLowUpper = 52, hrvBalancedLow = 52))).isEqualTo(MissingReason.BASELINE_NOT_READY)
        assertThat(reason(base.copy(hrvLowUpper = 60, hrvBalancedLow = 52))).isEqualTo(MissingReason.BASELINE_NOT_READY)
        assertThat(reason(base.copy(hrvLowUpper = 0, hrvBalancedLow = 52))).isEqualTo(MissingReason.BASELINE_NOT_READY)
    }

    @Test
    fun `hrv with a null balancedUpper is not ready so an OK reference is always complete`() {
        fullStore()
        inputs.put(inputs.days.getValue(d).copy(hrvBalancedUpper = null))
        val f = factor(service.dashboard(d).readiness, FactorKey.HRV)
        assertThat(f.status).isEqualTo(FactorStatus.MISSING)
        assertThat(f.missingReason).isEqualTo(MissingReason.BASELINE_NOT_READY)
        assertThat(f.reference).isNull()
    }

    @Test
    fun `hrv above balancedUpper still scores 100 because that bound is unused by the formula`() {
        fullStore()
        inputs.put(inputs.days.getValue(d).copy(hrvLastNight = 200))
        val f = factor(service.dashboard(d).readiness, FactorKey.HRV)
        assertThat(f.subScore).isEqualTo(100.0)
    }

    @Test
    fun `resting hr factor uses delta against the 7 day baseline`() {
        fullStore()
        fun rhr(v: Int) = inputs.put(inputs.days.getValue(d).copy(restingHeartRate = v))
        rhr(50)
        assertThat(factor(service.dashboard(d).readiness, FactorKey.RESTING_HR).subScore).isEqualTo(100.0)
        rhr(51)
        assertThat(factor(service.dashboard(d).readiness, FactorKey.RESTING_HR).subScore).isEqualTo(90.0)
        rhr(60)
        assertThat(factor(service.dashboard(d).readiness, FactorKey.RESTING_HR).subScore).isEqualTo(0.0)
        rhr(70)
        assertThat(factor(service.dashboard(d).readiness, FactorKey.RESTING_HR).subScore).isEqualTo(0.0)
    }

    @Test
    fun `resting hr needs 4 baseline days`() {
        inputs.put(emptyDay(d).copy(restingHeartRate = 50))
        for (back in 1L..3L) inputs.put(emptyDay(at(back)).copy(restingHeartRate = 50))
        var f = factor(service.dashboard(d).readiness, FactorKey.RESTING_HR)
        assertThat(f.missingReason).isEqualTo(MissingReason.BASELINE_NOT_READY)
        assertThat(f.reference).isNull()
        inputs.put(emptyDay(at(4)).copy(restingHeartRate = 50))
        f = factor(service.dashboard(d).readiness, FactorKey.RESTING_HR)
        assertThat(f.status).isEqualTo(FactorStatus.OK)
    }

    @Test
    fun `resting hr without a value today is no data`() {
        fullStore()
        inputs.put(inputs.days.getValue(d).copy(restingHeartRate = null))
        assertThat(factor(service.dashboard(d).readiness, FactorKey.RESTING_HR).missingReason).isEqualTo(MissingReason.NO_DATA)
    }

    @Test
    fun `load ratio of exactly 1_3 scores 100 and above it the sub score drops`() {
        fullStore()
        inputs.loads.clear()
        inputs.loads[d] = 130.0
        inputs.loads[at(20)] = 270.0 // chronic = 400 / 4 = 100, acute = 130
        var f = factor(service.dashboard(d).readiness, FactorKey.LOAD)
        assertThat(f.value).isEqualTo(1.3)
        assertThat(f.subScore).isEqualTo(100.0)
        inputs.loads[d] = 150.0
        inputs.loads[at(20)] = 250.0 // acute 150, chronic 100 -> ratio 1.5
        f = factor(service.dashboard(d).readiness, FactorKey.LOAD)
        assertThat(f.value).isEqualTo(1.5)
        assertThat(f.subScore).isEqualTo(60.0)
        inputs.loads[d] = 200.0
        inputs.loads[at(20)] = 200.0 // ratio 2.0 -> 100 - 140 floors at 0
        assertThat(factor(service.dashboard(d).readiness, FactorKey.LOAD).subScore).isEqualTo(0.0)
    }

    @Test
    fun `the ratio sub score uses the unrounded ratio while the value is rounded to 2 decimals`() {
        fullStore()
        inputs.loads.clear()
        inputs.loads[d] = 131.4
        inputs.loads[at(20)] = 268.6 // chronic 100.0 weekly: ratio 1.314
        val f = factor(service.dashboard(d).readiness, FactorKey.LOAD)
        assertThat(f.value).isEqualTo(1.31)
        assertThat(f.subScore).isEqualTo(97.2) // 100 - 200 * 0.014 = 97.2 (rounded value 1.31 would give 98.0)
    }

    @Test
    fun `load history needs 27 days between the first stored day and the date`() {
        fullStore()
        inputs.firstDay = at(26)
        var f = factor(service.dashboard(d).readiness, FactorKey.LOAD)
        assertThat(f.missingReason).isEqualTo(MissingReason.NOT_ENOUGH_HISTORY)
        assertThat(service.dashboard(d).load.ratio).isNull()
        inputs.firstDay = at(27)
        f = factor(service.dashboard(d).readiness, FactorKey.LOAD)
        assertThat(f.status).isEqualTo(FactorStatus.OK)
    }

    @Test
    fun `history is checked before chronic zero, and zero chronic is no data`() {
        fullStore()
        inputs.loads.clear()
        inputs.firstDay = at(5)
        assertThat(factor(service.dashboard(d).readiness, FactorKey.LOAD).missingReason).isEqualTo(MissingReason.NOT_ENOUGH_HISTORY)
        inputs.firstDay = at(28)
        val dash = service.dashboard(d)
        assertThat(factor(dash.readiness, FactorKey.LOAD).missingReason).isEqualTo(MissingReason.NO_DATA)
        assertThat(factor(dash.readiness, FactorKey.LOAD).reference).isNull()
        assertThat(dash.load).isEqualTo(Load(0.0, 0.0, null))
    }

    @Test
    fun `acute covers 7 days and chronic 28 days, days without load simply absent`() {
        fullStore()
        inputs.loads.clear()
        inputs.loads[d] = 10.04
        inputs.loads[at(6)] = 20.0
        inputs.loads[at(7)] = 100.0 // outside acute, inside chronic
        inputs.loads[at(27)] = 100.0 // last chronic day
        inputs.loads[at(28)] = 5000.0 // outside
        val load = service.dashboard(d).load
        assertThat(load.acute7d).isEqualTo(30.0)
        assertThat(load.chronic28dWeekly).isEqualTo(57.5)
        assertThat(load.ratio).isEqualTo(0.52)
    }

    @Test
    fun `body battery at wake includes the edges minus 30 and plus 60 minutes`() {
        fullStore()
        inputs.samples.clear()
        val wake = wakeOf(d)
        inputs.samples += BodyBatterySample(wake.minus(Duration.ofMinutes(30)), 40)
        assertThat(service.dashboard(d).bodyBattery.atWake.value).isEqualTo(40)
        inputs.samples.clear()
        inputs.samples += BodyBatterySample(wake.plus(Duration.ofMinutes(60)), 55)
        assertThat(service.dashboard(d).bodyBattery.atWake.value).isEqualTo(55)
    }

    @Test
    fun `body battery samples just outside the window are ignored`() {
        fullStore()
        inputs.samples.clear()
        val wake = wakeOf(d)
        inputs.samples += BodyBatterySample(wake.minus(Duration.ofMinutes(30)).minusSeconds(1), 40)
        inputs.samples += BodyBatterySample(wake.plus(Duration.ofMinutes(60)).plusSeconds(1), 55)
        assertThat(service.dashboard(d).bodyBattery.atWake.value).isNull()
        assertThat(factor(service.dashboard(d).readiness, FactorKey.BODY_BATTERY).missingReason).isEqualTo(MissingReason.NO_DATA)
    }

    @Test
    fun `body battery picks the nearest sample and on a tie the later one`() {
        fullStore()
        inputs.samples.clear()
        val wake = wakeOf(d)
        inputs.samples += BodyBatterySample(wake.minus(Duration.ofMinutes(10)), 30)
        inputs.samples += BodyBatterySample(wake.plus(Duration.ofMinutes(10)), 50)
        inputs.samples += BodyBatterySample(wake.plus(Duration.ofMinutes(20)), 90)
        assertThat(service.dashboard(d).bodyBattery.atWake.value).isEqualTo(50)
        inputs.samples += BodyBatterySample(wake.minus(Duration.ofMinutes(2)), 33)
        assertThat(service.dashboard(d).bodyBattery.atWake.value).isEqualTo(33)
    }

    @Test
    fun `body battery at wake is null without a sleep row or without samples`() {
        fullStore()
        inputs.put(inputs.days.getValue(d).copy(sleepEnd = null))
        assertThat(service.dashboard(d).bodyBattery.atWake.value).isNull()
        inputs.put(inputs.days.getValue(d).copy(sleepEnd = wakeOf(d)))
        inputs.samples.clear()
        assertThat(service.dashboard(d).bodyBattery.atWake.value).isNull()
        assertThat(service.dashboard(d).bodyBattery.atWake.last7Days).allMatch { it.value == null }
    }

    @Test
    fun `body battery at wake gets baselines over derived values and uses one samples query`() {
        fullStore()
        val m = service.dashboard(d).bodyBattery.atWake
        assertThat(m.value).isEqualTo(73)
        assertThat(m.baseline7d).isEqualTo(Baseline(70.0, 7, true))
        assertThat(m.baseline28d).isEqualTo(Baseline(70.0, 28, true, 0.0))
        assertThat(inputs.sampleQueries).hasSize(1)
    }

    @Test
    fun `intensity total is moderate plus twice vigorous and null when either part is null`() {
        fullStore()
        assertThat(service.dashboard(d).activity.intensityMinutes.value).isEqualTo(40)
        assertThat(service.dashboard(d).activity.intensityMinutes.baseline7d).isEqualTo(Baseline(40.0, 7, true))
        inputs.put(inputs.days.getValue(d).copy(intensityMinutesVigorous = null))
        assertThat(service.dashboard(d).activity.intensityMinutes.value).isNull()
        inputs.put(inputs.days.getValue(d).copy(intensityMinutesVigorous = 10, intensityMinutesModerate = null))
        assertThat(service.dashboard(d).activity.intensityMinutes.value).isNull()
        inputs.put(inputs.days.getValue(d).copy(intensityMinutesVigorous = 0, intensityMinutesModerate = 0))
        assertThat(service.dashboard(d).activity.intensityMinutes.value).isEqualTo(0)
    }

    @Test
    fun `plain fields are copied from the day`() {
        inputs.put(
            emptyDay(d).copy(
                sleepQualifier = "GOOD", deepSleepSeconds = 1, lightSleepSeconds = 2, remSleepSeconds = 3, awakeSleepSeconds = 4,
                sleepNeedMinutes = 495, sleepNeedBaselineMinutes = 510, hrvWeeklyAvg = 61, hrvStatus = "BALANCED",
                bodyBatteryCharged = 62, bodyBatteryDrained = 55, bodyBatteryHighest = 88, bodyBatteryLowest = 21,
                stressMax = 87, stressRestSeconds = 5, stressLowSeconds = 6, stressMediumSeconds = 7, stressHighSeconds = 8,
                stepGoal = 8000, intensityMinutesModerate = 20, intensityMinutesVigorous = 15, intensityMinutesGoal = 150,
            ),
        )
        val dash = service.dashboard(d)
        assertThat(dash.sleep.qualifier).isEqualTo("GOOD")
        assertThat(dash.sleep.stages).isEqualTo(SleepStages(1, 2, 3, 4))
        assertThat(dash.sleep.needMinutes).isEqualTo(SleepNeed(495, 510))
        assertThat(dash.hrv.weeklyAvg).isEqualTo(61)
        assertThat(dash.hrv.status).isEqualTo("BALANCED")
        assertThat(dash.bodyBattery.charged).isEqualTo(62)
        assertThat(dash.bodyBattery.lowest).isEqualTo(21)
        assertThat(dash.stress.max).isEqualTo(87)
        assertThat(dash.stress.durations).isEqualTo(StressDurations(5, 6, 7, 8))
        assertThat(dash.activity.stepGoal).isEqualTo(8000)
        assertThat(dash.activity.intensityMinutesBreakdown).isEqualTo(IntensityBreakdown(20, 15, 150))
    }

    @Test
    fun `window excludes data older than 28 days and later than the date`() {
        fullStore()
        inputs.put(emptyDay(at(29)).copy(sleepScore = 1))
        inputs.put(emptyDay(d.plusDays(1)).copy(sleepScore = 1))
        val m = service.dashboard(d).sleep.score
        assertThat(m.baseline28d.sampleDays).isEqualTo(28)
    }

    @Test
    fun `coverage of exactly 0_60 yields a score through the full service`() {
        // sleep 30 + resting hr 20 + load 10 = 0.60
        inputs.put(emptyDay(d).copy(sleepScore = 80, restingHeartRate = 50))
        for (back in 1L..27L) {
            inputs.put(emptyDay(at(back)).copy(restingHeartRate = 50))
            inputs.loads[at(back)] = 100.0
        }
        inputs.loads[d] = 100.0
        val ok = service.dashboard(d).readiness
        assertThat(ok.coverage).isEqualTo(0.6)
        assertThat(ok.status).isEqualTo(ReadinessStatus.OK)
        // 80*30/60=40.0 + 100*20/60=33.3 + 100*10/60=16.7
        assertThat(ok.score).isEqualTo(90)
    }

    @Test
    fun `resting hr with a fractional baseline mean and delta scores from the unrounded mean`() {
        // baseline days D-5..D-1: 49, 49, 49, 50, 50 -> mean 49.4 (5 days, valid); today 52 -> delta 2.6 -> 100 - 26
        inputs.put(emptyDay(d).copy(restingHeartRate = 52))
        listOf(49, 49, 49, 50, 50).forEachIndexed { i, v -> inputs.put(emptyDay(at(5L - i)).copy(restingHeartRate = v)) }

        val f = factor(service.dashboard(d).readiness, FactorKey.RESTING_HR)

        assertThat(f.status).isEqualTo(FactorStatus.OK)
        assertThat(f.reference).isEqualTo(FactorReference.RestingHr(49.4))
        assertThat(f.subScore).isEqualTo(74.0)
    }

    @Test
    fun `coverage of 0_55 is insufficient through the full service`() {
        inputs.put(emptyDay(d).copy(sleepScore = 80, hrvLastNight = 60, hrvLowUpper = 45, hrvBalancedLow = 52, hrvBalancedUpper = 71))
        val r = service.dashboard(d).readiness
        assertThat(r.coverage).isEqualTo(0.55)
        assertThat(r.status).isEqualTo(ReadinessStatus.INSUFFICIENT_DATA)
        assertThat(r.score).isNull()
        assertThat(factor(r, FactorKey.SLEEP).status).isEqualTo(FactorStatus.OK)
    }
}
