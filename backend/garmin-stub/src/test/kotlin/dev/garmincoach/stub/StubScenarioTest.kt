package dev.garmincoach.stub

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** ADR 0006 section 2: every scenario row, at its relative days. Ratios and readiness follow ADR 0004's formulas. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.junit.jupiter.api.Tag("scenario")
class StubScenarioTest {
    private val stub = StubHarness()
    private val json = JsonMapper.builder().build()
    /** Fed by what the stub SERVES (through the real client), not by its internals. */
    private val adr = Adr0004.fromServed(stub)

    @AfterAll
    fun stopStub() = stub.close()

    private fun rel(r: Long): LocalDate = TODAY.plusDays(r)

    @Test
    fun `the gap week has no data on any endpoint`() {
        val from = rel(-60)
        val to = rel(-54)
        endpointsFor(from, to).forEach { endpoint ->
            val reply = stub.get(endpoint.path)
            // HRV answers 204 (no body) when it has nothing in the range, as the spec documents.
            assertThat(reply.status).describedAs(endpoint.name).isEqualTo(if (endpoint.name == "hrv") 204 else 200)
            if (reply.status == 204) return@forEach
            val node = json.readTree(reply.text)
            val items = if (node.isArray) node.size() else node.properties().filter { it.value.isArray }.sumOf { it.value.size() }
            assertThat(items).describedAs("${endpoint.name} items in the gap week").isZero()
        }
        generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.forEach { date ->
            perDayEndpointsFor(date).forEach { assertThat(stub.get(it.path).body).describedAs("${it.name} $date").isEmpty() }
        }
        // The days around the gap are not affected.
        listOf(rel(-61), rel(-53)).forEach { date ->
            endpointsFor(date, date).filter { it.name in setOf("daily summaries", "sleep", "hrv", "stress", "body battery") }.forEach {
                assertThat(stub.get(it.path).body).describedAs("${it.name} $date").isNotEmpty()
                assertThat(json.readTree(stub.get(it.path).text).let { n -> if (n.isArray) n.size() else n.properties().first { p -> p.value.isArray }.value.size() }).describedAs("${it.name} $date").isEqualTo(1)
            }
        }
    }

    @Test
    fun `there are no Body Battery reports on days -45 to -40 although the days have other data`() {
        val reports = json.readTree(stub.get(endpointsFor(rel(-46), rel(-39)).single { it.name == "body battery" }.path).text)
        assertThat(reports.toList().map { it.path("date").asString() }).containsExactly(*listOf(-46L, -39L).map { rel(it).toString() }.toTypedArray())

        val summaries = json.readTree(stub.get(endpointsFor(rel(-45), rel(-40)).first().path).text).path("data")
        assertThat(summaries.size()).describedAs("daily summaries still exist").isEqualTo(6)
        // So BODY_BATTERY at wake is missing for exactly these days.
        (-47L..-38L).forEach { assertThat(adr.bodyBatteryAtWake(rel(it)) == null).describedAs("BB at wake on day $it").isEqualTo(it in -45L..-40L) }
    }

    @Test
    fun `scattered days have null heart rate cells (D6) and the others do not`() {
        (-129L..0L).filter { !Scenarios.gap(it) }.forEach { r ->
            val body = stub.get("/wellness-service/wellness/dailyHeartRate?date=${rel(r)}").text
            assertThat(body.contains(",null]")).describedAs("null cell on day $r").isEqualTo(r in Scenarios.nullHeartRateCellDays)
        }
        assertThat(Scenarios.nullHeartRateCellDays).hasSizeGreaterThanOrEqualTo(5)
    }

    @Test
    fun `the basketball streak pushes the load ratio above 1_3 and the days before it are below`() {
        val streak = (-20L..-14L).associateWith { adr.loadRatio(rel(it)) }
        assertThat(streak.values).doesNotContainNull()
        assertThat(streak.getValue(-14L)).describedAs("ratio at the end of the streak").isGreaterThan(1.3)
        assertThat((-17L..-14L).map { streak.getValue(it) }).describedAs("ratios -17..-14").allSatisfy { assertThat(it).isGreaterThan(1.3) }
        // (Before -26 the 28-day window reaches into the gap week, where there is no load: the ratio is then inflated, as with Garmin.)
        assertThat((-26L..-21L).mapNotNull { adr.loadRatio(rel(it)) }).describedAs("ratios before the streak").allSatisfy { assertThat(it).isLessThanOrEqualTo(1.3) }
        // The loads are what pushes it: a streak day has the high daily load, Garmin-style.
        val streakLoad = json.readTree(stub.get(endpointsFor(rel(-17), rel(-17)).single { it.name == "activities" }.path).text)
        assertThat(streakLoad.single().path("activityName").asString()).isEqualTo("Stub basketball")
        assertThat(streakLoad.single().path("activityTrainingLoad").asDouble()).isGreaterThan(150.0)
    }

    @Test
    fun `the yoga week has high sleep scores, HRV above baseline, a low load and a READY readiness`() {
        (-10L..-4L).forEach { r ->
            val date = rel(r)
            assertThat(adr.sleepScore(date)).describedAs("sleep score on day $r").isGreaterThanOrEqualTo(85)
            val baseline = requireNotNull(adr.hrvBaseline28d(date))
            assertThat(requireNotNull(adr.hrvLastNight(date)).toDouble()).describedAs("HRV on day $r vs its 28-day baseline ${Adr0004.rounded(baseline)}").isGreaterThan(baseline + 8)
            assertThat(adr.loadRatio(date)).describedAs("load ratio on day $r").isLessThanOrEqualTo(1.3)
            val readiness = adr.readiness(date)
            assertThat(readiness.status).describedAs("status on day $r").isEqualTo(Adr0004.Status.OK)
            // Every factor is present, and HRV is above the SERVED balanced band, so its sub-score is exactly 100.
            assertThat(readiness.missing).describedAs("missing factors on day $r").isEmpty()
            assertThat(readiness.subScores.getValue(Adr0004.Factor.HRV)).describedAs("HRV sub-score on day $r").isEqualTo(100.0)
            assertThat(readiness.band).describedAs("band on day $r (score ${readiness.score})").isEqualTo(Adr0004.Band.READY)
        }
        val yogaNames = (-10L..-4L).map { json.readTree(stub.get(endpointsFor(rel(it), rel(it)).single { e -> e.name == "activities" }.path).text).single().path("activityName").asString() }
        assertThat(yogaNames).containsOnly("Stub yoga")
    }

    @Test
    fun `the start of history has no readiness because the baselines are not ready`() {
        (-129L..-122L).forEach { r ->
            val readiness = adr.readiness(rel(r))
            assertThat(readiness.status).describedAs("day $r, missing ${readiness.missing}, coverage ${readiness.coverage}").isEqualTo(Adr0004.Status.INSUFFICIENT_DATA)
            assertThat(readiness.score).isNull()
            // Exactly the factors the scenario withholds: HRV (no band), RESTING_HR (none served), LOAD (no history). Coverage 0.45.
            assertThat(readiness.missing).describedAs("day $r").containsExactlyInAnyOrder(Adr0004.Factor.HRV, Adr0004.Factor.RESTING_HR, Adr0004.Factor.LOAD)
            assertThat(readiness.coverage).describedAs("day $r").isEqualTo(0.45)
        }
        // The load history alone is not enough: it needs 28 days.
        assertThat(adr.loadRatio(rel(-129))).isNull()
        assertThat(adr.loadRatio(rel(-103))).describedAs("26 days after the first day").isNull()
        assertThat(adr.loadRatio(rel(-102))).describedAs("27 days after the first day").isNotNull()
        // Once the baselines exist a normal day has a score.
        assertThat(adr.readiness(rel(-81)).status).isEqualTo(Adr0004.Status.OK)
        assertThat(adr.readiness(rel(-3)).status).isEqualTo(Adr0004.Status.OK)
    }

    @Test
    fun `the history shows every readiness band, and TAKE_IT_EASY is exactly the end of the basketball streak`() {
        val history = (-129L..0L).associateWith { adr.readiness(rel(it)) }
        val ok = history.filterValues { it.status == Adr0004.Status.OK }
        assertThat(ok.values.map { it.band }.toSet()).containsExactlyInAnyOrder(Adr0004.Band.READY, Adr0004.Band.MODERATE, Adr0004.Band.TAKE_IT_EASY)
        // No rounding margin: the scenario intends TAKE_IT_EASY on these days and on no others.
        val takeItEasy = ok.filterValues { it.band == Adr0004.Band.TAKE_IT_EASY }
        assertThat(takeItEasy.keys).describedAs("TAKE_IT_EASY days with scores ${takeItEasy.mapValues { it.value.score }}").containsExactly(-15L, -14L)
        assertThat(takeItEasy.getValue(-15L).score).isEqualTo(EXPECTED_SCORE_DAY_MINUS_15)
        assertThat(takeItEasy.getValue(-14L).score).isEqualTo(EXPECTED_SCORE_DAY_MINUS_14)
        // The days without a score are the start of history and the gap week, and nothing else.
        val insufficient = history.filterValues { it.status == Adr0004.Status.INSUFFICIENT_DATA }.keys
        assertThat(insufficient).containsExactlyInAnyOrderElementsOf((-129L..-122L) + (-60L..-54L))
    }

    @Test
    fun `at the default seed too, TAKE_IT_EASY is exactly -15 and -14 pinned at 44 or lower`() {
        StubHarness(seed = DEFAULT_SEED).use { harness ->
            val oracle = Adr0004.fromServed(harness)
            val takeItEasy = (-129L..0L).associateWith { oracle.readiness(rel(it)) }
                .filterValues { it.status == Adr0004.Status.OK && it.band == Adr0004.Band.TAKE_IT_EASY }
            assertThat(takeItEasy.keys).describedAs("TAKE_IT_EASY days ${takeItEasy.mapValues { it.value.score }}").containsExactly(-15L, -14L)
            // Pinned at 44 or lower: the margin below the band edge (50) is what keeps the days stable across seeds and "today".
            assertThat(takeItEasy.getValue(-15L).score).isEqualTo(DEFAULT_SEED_SCORE_DAY_MINUS_15)
            assertThat(takeItEasy.getValue(-14L).score).isEqualTo(DEFAULT_SEED_SCORE_DAY_MINUS_14)
            assertThat(takeItEasy.getValue(-15L).score).isLessThanOrEqualTo(MATRIX_MAX_SCORE)
            assertThat(takeItEasy.getValue(-14L).score).isLessThanOrEqualTo(MATRIX_MAX_SCORE)
        }
    }

    @Test
    fun `across the default seed, seeds 1 to 20 and 14 values of today, -15 and -14 are TAKE_IT_EASY and -17 and -16 are not READY`() {
        val takeItEasyScores = mutableListOf<Int>()
        val dayMinus17Scores = mutableListOf<Int>()
        (listOf(DEFAULT_SEED) + (1L..20L)).forEach { seed ->
            (0L..13L).forEach { shift ->
                StubHarness(seed = seed, clock = MutableClock(NOW.plus(shift, ChronoUnit.DAYS))).use {
                    val oracle = Adr0004.fromServed(it)
                    val today = it.clock.instant().atZone(ZONE).toLocalDate()
                    val readiness = (-20L..-10L).associateWith { r -> oracle.readiness(today.plusDays(r)) }
                    val scores = readiness.mapValues { (_, r) -> "${r.band} ${r.score}" }
                    val label = "seed $seed, today $today, scores $scores"
                    assertThat(readiness.filterValues { r -> r.band == Adr0004.Band.TAKE_IT_EASY }.keys).describedAs("TAKE_IT_EASY days, $label").containsExactly(-15L, -14L)
                    // The design direction cites -17 as "load over 1.3, MODERATE or TAKE_IT_EASY": the streak's start must not look READY.
                    listOf(-17L, -16L).forEach { r -> assertThat(readiness.getValue(r).band).describedAs("band on day $r, $label").isNotEqualTo(Adr0004.Band.READY) }
                    takeItEasyScores += listOf(-15L, -14L).map { r -> requireNotNull(readiness.getValue(r).score) }
                    dayMinus17Scores += requireNotNull(readiness.getValue(-17L).score)
                }
            }
        }
        // The margin below the band edge (50) is the point: nowhere does a seed or a "today" get near it.
        assertThat(takeItEasyScores.max()).describedAs("highest TAKE_IT_EASY score on -15/-14 (lowest ${takeItEasyScores.min()})").isLessThanOrEqualTo(MATRIX_MAX_SCORE)
        assertThat(dayMinus17Scores.max()).describedAs("highest score on day -17 (lowest ${dayMinus17Scores.min()})").isLessThan(READY_MIN)
    }

    @Test
    fun `today's cumulative totals grow with the time of day and a past day does not change`() {
        fun totals(at: String): List<Number> {
            stub.clock.set(Instant.parse(at))
            val summary = json.readTree(stub.get(endpointsFor(TODAY, TODAY).first().path).text).path("data").single()
            return listOf(
                summary.at("/movement/steps/value").asInt(),
                summary.at("/intensityMinutes/moderate").asInt(),
                summary.at("/stress/restDurationInMillis").asInt(),
                summary.at("/bodyBattery/chargedValue").asInt(),
                summary.at("/bodyBattery/drainedValue").asInt(),
                summary.at("/calories/burnedActive").asInt(),
            )
        }
        fun yesterday() = stub.get(endpointsFor(TODAY.minusDays(1), TODAY.minusDays(1)).first().path).text

        val morning = totals("2026-11-19T07:00:00Z") // 08:00 local
        val yesterdayMorning = yesterday()
        val afternoon = totals("2026-11-19T14:00:00Z") // 15:00 local
        val evening = totals("2026-11-19T20:00:00Z") // 21:00 local

        morning.indices.forEach { i ->
            assertThat(afternoon[i].toInt()).describedAs("field $i afternoon vs morning").isGreaterThan(morning[i].toInt())
            assertThat(evening[i].toInt()).describedAs("field $i evening vs afternoon").isGreaterThanOrEqualTo(afternoon[i].toInt())
        }
        assertThat(yesterday()).describedAs("a complete day does not depend on the time of day").isEqualTo(yesterdayMorning)
        stub.clock.set(NOW)
    }

    @Test
    fun `sleep, HRV, resting heart rate and Body Battery at wake are complete on today at any time of day`() {
        listOf("2026-11-19T00:30:00Z", "2026-11-19T07:00:00Z", "2026-11-19T21:30:00Z").forEach { at ->
            stub.clock.set(Instant.parse(at))
            val adrNow = Adr0004.fromServed(stub)
            assertThat(adrNow.sleepScore(TODAY)).describedAs("sleep at $at").isNotNull()
            assertThat(adrNow.hrvLastNight(TODAY)).describedAs("HRV at $at").isNotNull()
            assertThat(adrNow.restingHr(TODAY)).describedAs("resting HR at $at").isNotNull()
            assertThat(adrNow.bodyBatteryAtWake(TODAY)).describedAs("BB at wake at $at").isNotNull()
            assertThat(adrNow.readiness(TODAY).status).describedAs("readiness at $at").isEqualTo(Adr0004.Status.OK)
        }
        stub.clock.set(NOW)
    }

    private companion object {
        // Pinned from the exact oracle at the test seed (re-pinned for ADR 0008 section 5: the Sunday dips raise the 7-day resting HR baseline and the new Tuesday strength and Friday hikes raise the chronic load, so the streak got a higher basketball load per minute and resting HR 62 to keep the load ratio above 1.3; the scores moved down within the same bounds).
        const val EXPECTED_SCORE_DAY_MINUS_15 = 35
        const val EXPECTED_SCORE_DAY_MINUS_14 = 36
        const val MATRIX_MAX_SCORE = 44
        const val READY_MIN = 75
        const val DEFAULT_SEED_SCORE_DAY_MINUS_15 = 36
        const val DEFAULT_SEED_SCORE_DAY_MINUS_14 = 37
    }
}
