package dev.garmincoach.core.dashboard

import dev.garmincoach.core.insights.EffectMetric
import dev.garmincoach.core.owner.*
import dev.garmincoach.core.model.BodyBatterySample
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

/** ADR 0011: ranges, warming-up, trends and sleep feedback. */
class UnderstandingTest {
    private val d = LocalDate.of(2026, 11, 19)
    private val inputs = FakeDashboardInputs()
    private val service = DashboardService(inputs)
    private val cases: JsonNode = ObjectMapper().readTree(Files.readString(Path.of("../../docs/adr/0009-verdict-cases.json")))

    private fun at(back: Long) = d.minusDays(back)

    private fun store(days: Long, sleep: (Long) -> Int? = { 80 }, rhr: (Long) -> Int? = { 50 }, edit: (Long, DayInputs) -> DayInputs = { _, x -> x }) {
        for (back in days - 1 downTo 0L) {
            val date = at(back)
            inputs.put(
                edit(
                    back,
                    emptyDay(date).copy(
                        sleepScore = sleep(back), sleepSeconds = 27000, sleepEnd = wakeOf(date),
                        hrvLastNight = 60, hrvLowUpper = 45, hrvBalancedLow = 52, hrvBalancedUpper = 71,
                        restingHeartRate = rhr(back),
                    ),
                ),
            )
            inputs.samples += BodyBatterySample(wakeOf(date), 70)
        }
    }

    private fun range(key: FactorKey, date: LocalDate = d) = service.dashboard(date).ranges.first { it.key == key }.range

    @TestFactory
    fun `every shared range case gets its expected status`(): List<DynamicTest> {
        val list = cases["rangeCases"].toList()
        assertThat(list).isNotEmpty()
        return list.mapIndexed { i, c ->
            DynamicTest.dynamicTest("range case $i: ${c["why"].asString()}") {
                val value = c["value"].let { if (it.isNull) null else it.asDouble() }
                val r = Ranges.judged(value, c["low"].asDouble(), c["high"].asDouble(), RangeSource.SD28)
                assertThat(r.status.name).isEqualTo(c["expected"].asString())
            }
        }
    }

    @Test
    fun `ranges are always five in factor order`() {
        assertThat(service.dashboard(d).ranges.map { it.key }).containsExactlyElementsOf(FactorKey.entries)
    }

    @Test
    fun `a short history is WARMING_UP with the nights still needed and no band`() {
        store(10)
        val r = range(FactorKey.SLEEP)
        // 9 earlier days in the window: 14 - 9
        assertThat(r).isEqualTo(FactorRange(RangeStatus.WARMING_UP, null, null, null, 5))
        // LOAD: first stored day 9 days back, 27 - 9
        assertThat(range(FactorKey.LOAD)).isEqualTo(FactorRange(RangeStatus.WARMING_UP, null, null, null, 18))
    }

    @Test
    fun `an empty store warms up for 14 nights and 27 days`() {
        assertThat(range(FactorKey.RESTING_HR).nightsNeeded).isEqualTo(14)
        assertThat(range(FactorKey.LOAD).nightsNeeded).isEqualTo(27)
    }

    @Test
    fun `the sleep band is the 28-day mean plus and minus one sample SD and edges are inside`() {
        // D-28..D-1 alternate 70/80: mean 75.0, sd 5.1 (sample), band 69.9..80.1
        store(29, sleep = { back -> if (back == 0L) 85 else if (back % 2 == 0L) 70 else 80 })
        val r = range(FactorKey.SLEEP)
        assertThat(r.low).isEqualTo(69.9)
        assertThat(r.high).isEqualTo(80.1)
        assertThat(r.source).isEqualTo(RangeSource.SD28)
        assertThat(r.status).isEqualTo(RangeStatus.ABOVE)
    }

    @Test
    fun `a value inside the band is IN_RANGE and a value below it is BELOW`() {
        store(29, sleep = { back -> if (back == 0L) 75 else if (back % 2 == 0L) 70 else 80 })
        assertThat(range(FactorKey.SLEEP).status).isEqualTo(RangeStatus.IN_RANGE)
        inputs.put(inputs.days.getValue(d).copy(sleepScore = 60))
        assertThat(range(FactorKey.SLEEP).status).isEqualTo(RangeStatus.BELOW)
    }

    @Test
    fun `a valid baseline without today's value is NO_DATA but keeps its band`() {
        store(29, rhr = { back -> if (back == 0L) null else 50 })
        val r = range(FactorKey.RESTING_HR)
        assertThat(r.status).isEqualTo(RangeStatus.NO_DATA)
        assertThat(r.low).isEqualTo(50.0)
    }

    @Test
    fun `HRV follows Garmin's balanced band when it is complete, else the 28-day band`() {
        store(29)
        val garmin = range(FactorKey.HRV)
        assertThat(garmin).isEqualTo(FactorRange(RangeStatus.IN_RANGE, 52.0, 71.0, RangeSource.GARMIN_BALANCED, null))
        inputs.put(inputs.days.getValue(d).copy(hrvBalancedUpper = null))
        val own = range(FactorKey.HRV)
        assertThat(own.source).isEqualTo(RangeSource.SD28)
        assertThat(own.low).isEqualTo(60.0)
    }

    @Test
    fun `LOAD uses the fixed safe range`() {
        store(40)
        for (back in 39L downTo 0L) inputs.loads[at(back)] = 100.0
        assertThat(range(FactorKey.LOAD)).isEqualTo(FactorRange(RangeStatus.IN_RANGE, 0.8, 1.3, RangeSource.SAFE_RANGE, null))
        inputs.loads[at(0)] = 900.0
        assertThat(range(FactorKey.LOAD).status).isEqualTo(RangeStatus.ABOVE)
    }

    // ---- trends ------------------------------------------------------------------------------------------------

    @Test
    fun `trends are five entries in ADR order and NOT_ENOUGH_DATA with counts below the minimum N`() {
        store(60)
        val trends = service.dashboardWithTrends(d).trends
        assertThat(trends.map { it.metric }).containsExactly(
            EffectMetric.RESTING_HR, EffectMetric.HRV, EffectMetric.SLEEP_SCORE, EffectMetric.SLEEP_DURATION,
            EffectMetric.BODY_BATTERY_AT_WAKE,
        )
        val t = trends.first()
        assertThat(t.status).isEqualTo(TrendStatus.NOT_ENOUGH_DATA)
        assertThat(t.recent).isEqualTo(TrendWindow(null, 30))
        assertThat(t.longTerm).isEqualTo(TrendWindow(null, 60))
        assertThat(t.direction).isNull()
        assertThat(service.dashboard(d).trends).isEmpty()
    }

    @Test
    fun `resting HR that fell in the last 30 days is DOWN with both means and a 0·3 SD threshold`() {
        // 150 days at 52, then the last 30 days at 48 (back 0..29)
        store(180, rhr = { back -> if (back < 30) 48 else 52 })
        val t = service.dashboardWithTrends(d).trends.first { it.metric == EffectMetric.RESTING_HR }
        assertThat(t.status).isEqualTo(TrendStatus.OK)
        assertThat(t.recent).isEqualTo(TrendWindow(48.0, 30))
        assertThat(t.longTerm).isEqualTo(TrendWindow(51.3, 180))
        assertThat(t.delta).isEqualTo(-3.3)
        assertThat(t.direction).isEqualTo(TrendDirection.DOWN)
        // sample SD of 30x48 + 150x52 is 1.495; times 0.3 = 0.449
        assertThat(t.threshold).isEqualTo(0.4)
    }

    @Test
    fun `a flat series is STABLE even with a zero SD`() {
        store(180)
        val t = service.dashboardWithTrends(d).trends.first { it.metric == EffectMetric.SLEEP_SCORE }
        assertThat(t.direction).isEqualTo(TrendDirection.STABLE)
        assertThat(t.threshold).isEqualTo(0.0)
        assertThat(t.delta).isEqualTo(0.0)
    }

    @Test
    fun `exactly the minimum N is enough and one less is not`() {
        // 20 recent + 70 older = 90 long values, all with a value; the rest of the window has gaps
        store(180, rhr = { back -> if (back < 20 || back in 110..179) 50 else null })
        val ok = service.dashboardWithTrends(d).trends.first { it.metric == EffectMetric.RESTING_HR }
        assertThat(ok.status).isEqualTo(TrendStatus.OK)
        assertThat(ok.recent.n).isEqualTo(20)
        assertThat(ok.longTerm.n).isEqualTo(90)
        inputs.put(inputs.days.getValue(at(179)).copy(restingHeartRate = null))
        val short = service.dashboardWithTrends(d).trends.first { it.metric == EffectMetric.RESTING_HR }
        assertThat(short.status).isEqualTo(TrendStatus.NOT_ENOUGH_DATA)
        assertThat(short.longTerm.n).isEqualTo(89)
    }

    // ---- sleep feedback ----------------------------------------------------------------------------------------

    @Test
    fun `sleep feedback passes Garmin codes through and drops NONE and INVALID`() {
        store(3)
        inputs.put(inputs.days.getValue(d).copy(sleepScoreFeedback = "NEGATIVE_LONG_BUT_LIGHT", sleepScoreInsight = "NONE"))
        assertThat(service.dashboard(d).sleep.feedback).isEqualTo(SleepFeedback("NEGATIVE_LONG_BUT_LIGHT", null))
        inputs.put(inputs.days.getValue(d).copy(sleepScoreFeedback = "INVALID", sleepScoreInsight = "POSITIVE_RESTFUL_DAY"))
        assertThat(service.dashboard(d).sleep.feedback).isEqualTo(SleepFeedback(null, "POSITIVE_RESTFUL_DAY"))
        inputs.put(inputs.days.getValue(d).copy(sleepScoreFeedback = "NONE", sleepScoreInsight = null))
        assertThat(service.dashboard(d).sleep.feedback).isNull()
    }
}
