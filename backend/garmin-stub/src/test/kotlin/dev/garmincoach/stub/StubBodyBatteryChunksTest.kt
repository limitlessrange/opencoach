package dev.garmincoach.stub

import dev.garmincoach.garmin.contract.ContractSpec
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * ADR 0034 section 3.7: with `chunks=N` the stub serves, per interval of the day up to its now, the low and the high of a
 * deterministic smooth curve; without `chunks` the report is the unchanged short one. Read as served (HTTP).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StubBodyBatteryChunksTest {
    private val stub = StubHarness()
    private val json = JsonMapper.builder().build()
    private val effective = ContractSpec.effective()
    private val path = "/wellness-service/wellness/bodyBattery/reports/daily"

    @AfterAll
    fun stopStub() = stub.close()

    private class Point(val at: Instant, val level: Int)

    private fun points(harness: StubHarness, date: LocalDate, chunks: Int?): List<Point> {
        val query = "startDate=$date&endDate=$date" + if (chunks != null) "&chunks=$chunks" else ""
        val report = json.readTree(harness.get("$path?$query").text).single()
        return report.path("bodyBatteryValuesArray").toList().map { Point(Instant.ofEpochMilli(it.get(0).asLong()), it.get(1).asInt()) }
    }

    private fun latestValue(harness: StubHarness, date: LocalDate): Int {
        val body = json.readTree(harness.get("/usersummary-service/v2/dailysummaries?startDate=$date&endDate=$date").text)
        return body.path("data").single().path("bodyBattery").path("latestValue").asInt()
    }

    private val yesterday = TODAY.minusDays(1)

    @Test
    fun `with chunks the stub returns up to two points per interval up to now`() {
        val chunks = 96
        val now = stub.clock.instant()
        val dayStart = TODAY.atStartOfDay(ZONE).toInstant()
        val intervalMillis = Duration.ofDays(1).toMillis() / chunks

        val today = points(stub, TODAY, chunks)

        assertThat(today).isNotEmpty()
        assertThat(today.map { it.at }).isSorted().doesNotHaveDuplicates()
        assertThat(today.map { it.at }).allMatch { !it.isAfter(now) }
        val perInterval = today.groupBy { (it.at.toEpochMilli() - dayStart.toEpochMilli()) / intervalMillis }
        // The low and the high of an interval, plus the two explicit samples (end of sleep, wake sample) wherever they fall.
        val explicit = requireNotNull(stub.days().day(TODAY)).sleepEnd.let { setOf(it, it.plusSeconds(600)) }
        assertThat(perInterval.values).allMatch { pts -> pts.count { it.at !in explicit } in 1..2 || pts.all { it.at in explicit } }
        // Every interval up to now has a point (the day is complete up to the stub's now), and none after it.
        val lastInterval = (now.toEpochMilli() - dayStart.toEpochMilli()) / intervalMillis
        assertThat(perInterval.keys).containsExactlyElementsOf((0..lastInterval).toList())
        assertThat(today.size).isGreaterThan(lastInterval.toInt() * 3 / 2).isLessThanOrEqualTo(2 * (lastInterval.toInt() + 1) + 2)
        assertThat(today).allMatch { it.level in 0..100 }
    }

    @Test
    fun `a finished day has at most 2N points and more than the short report`() {
        val full = points(stub, yesterday, 96)
        // 2N, plus the end of sleep and the wake sample, which are always served.
        assertThat(full.size).isBetween(150, 194)
        assertThat(full.map { it.at }).isSorted().doesNotHaveDuplicates()
        assertThat(points(stub, yesterday, 288).size).isBetween(full.size, 578)
        assertThat(points(stub, yesterday, 1).size).isBetween(2, 4)
    }

    /** The rule of ADR 0004 section 1 as the app applies it: the nearest point in [wake - 30 min, wake + 60 min] to the end of sleep; a later point wins a tie. */
    private fun nearestToWake(pts: List<Point>, sleepEnd: Instant): Point? =
        pts.filter { !it.at.isBefore(sleepEnd.minus(Duration.ofMinutes(30))) && !it.at.isAfter(sleepEnd.plus(Duration.ofMinutes(60))) }
            .minWithOrNull(compareBy({ kotlin.math.abs(it.at.toEpochMilli() - sleepEnd.toEpochMilli()) }, { -it.at.toEpochMilli() }))

    @Test
    fun `the point ADR 0004 picks for Body Battery at wake carries the designed wake value`() {
        val window = (0 until Scenarios.WINDOW_DAYS).map { TODAY.minusDays(it) }
            .filterNot { Scenarios.noBodyBatteryReport(stub.days().rel(it)) }
            .filter { stub.days().day(it) != null }
        assertThat(window).hasSizeGreaterThan(100)
        for (date in window) {
            val day = requireNotNull(stub.days().day(date))
            for (chunks in listOf(24, 96, 288)) {
                val pts = points(stub, date, chunks)
                val picked = nearestToWake(pts, day.sleepEnd)
                assertThat(picked?.level).describedAs("picked level on $date with chunks=$chunks").isEqualTo(day.bodyBatteryWake)
                // Flat from the end of sleep to the wake sample, never above the wake value before it.
                pts.filter { it.at >= day.sleepEnd.minus(Duration.ofMinutes(30)) && it.at < day.sleepEnd }
                    .forEach { assertThat(it.level).isLessThanOrEqualTo(day.bodyBatteryWake) }
                pts.filter { it.at >= day.sleepEnd && it.at <= day.sleepEnd.plusSeconds(600) }
                    .forEach { assertThat(it.level).describedAs("$date chunks=$chunks").isEqualTo(day.bodyBatteryWake) }
            }
        }
    }

    @Test
    fun `the wake value stays the wake sample's value`() {
        val window = (0 until Scenarios.WINDOW_DAYS).map { TODAY.minusDays(it) }
            .filterNot { Scenarios.noBodyBatteryReport(stub.days().rel(it)) }
            .filter { stub.days().day(it) != null }
        assertThat(window).hasSizeGreaterThan(100)
        for (date in window) {
            val day = requireNotNull(stub.days().day(date))
            val wake = day.sleepEnd.plusSeconds(600)
            for (chunks in listOf(24, 96, 288)) {
                val atWake = points(stub, date, chunks).filter { it.at == wake }
                assertThat(atWake).describedAs("wake sample on $date with chunks=$chunks").hasSize(1)
                assertThat(atWake.single().level).describedAs("wake value on $date with chunks=$chunks").isEqualTo(day.bodyBatteryWake)
            }
            // The same sample the short report carries.
            assertThat(points(stub, date, null).single { it.at == wake }.level).isEqualTo(day.bodyBatteryWake)
        }
    }

    @Test
    fun `the wake sample is kept when the stub's now is a few minutes after it`() {
        val day = requireNotNull(stub.days().day(TODAY))
        val wake = day.sleepEnd.plusSeconds(600)
        for (minutes in listOf(1L, 3L, 9L)) {
            StubHarness(clock = MutableClock(wake.plusSeconds(minutes * 60))).use { harness ->
                val atWake = points(harness, TODAY, 96).filter { it.at == wake }
                assertThat(atWake).describedAs("wake sample $minutes min before now").hasSize(1)
                assertThat(atWake.single().level).isEqualTo(day.bodyBatteryWake)
            }
        }
    }

    @Test
    fun `without chunks the stub output is unchanged`() {
        val day = requireNotNull(stub.days().day(yesterday))
        val short = points(stub, yesterday, null)

        assertThat(short.size).isEqualTo(7)
        assertThat(short.take(2).map { it.at to it.level })
            .containsExactly(day.sleepStart to day.bodyBatteryMin + 12, day.sleepEnd.plusSeconds(600) to day.bodyBatteryWake)
        // Today: the same short report up to now.
        assertThat(points(stub, TODAY, null).size).isLessThanOrEqualTo(7)
    }

    @Test
    fun `today's latestValue equals the curve's last point`() {
        for (time in listOf("2026-11-19T09:00:00Z", "2026-11-19T10:00:00Z", "2026-11-19T13:30:00Z", "2026-11-19T19:45:00Z")) {
            StubHarness(clock = MutableClock(Instant.parse(time))).use { harness ->
                val latest = latestValue(harness, TODAY)
                for (chunks in listOf(24, 96, 288)) {
                    val last = points(harness, TODAY, chunks).last()
                    assertThat(last.level).describedAs("last point at $time with chunks=$chunks").isEqualTo(latest)
                }
            }
        }
    }

    @Test
    fun `the curve is not a straight line, and the same request gives the same curve`() {
        val a = points(stub, yesterday, 96)
        assertThat(points(stub, yesterday, 96).map { it.at to it.level }).isEqualTo(a.map { it.at to it.level })
        val afterWake = a.filter { it.at > requireNotNull(stub.days().day(yesterday)).sleepEnd.plusSeconds(600) }.map { it.level }
        assertThat(afterWake.zipWithNext().count { (x, y) -> y < x }).describedAs("the day declines").isGreaterThanOrEqualTo(8)
        // A straight decline never climbs; the dips' recovery after a workout and a nap do, on some days.
        val climbingDays = (1L..20L).map { TODAY.minusDays(it) }.count { date ->
            val wake = requireNotNull(stub.days().day(date)).sleepEnd.plusSeconds(600)
            points(stub, date, 96).filter { it.at > wake }.zipWithNext().any { (x, y) -> y.level - x.level >= 3 }
        }
        assertThat(climbingDays).describedAs("days whose curve climbs again after wake").isGreaterThanOrEqualTo(1)
    }

    @Test
    fun `an invalid chunks is a 400`() {
        for (bad in listOf("0", "289", "-3", "many")) {
            assertThat(stub.get("$path?startDate=$yesterday&endDate=$yesterday&chunks=$bad").status).describedAs(bad).isEqualTo(400)
        }
    }

    @Test
    fun `a chunked report conforms to the effective spec`() {
        val body = stub.get("$path?startDate=$yesterday&endDate=$TODAY&chunks=96").text
        assertThat(effective.violations(body, "/wellness-service/wellness/bodyBattery/reports/daily", path)).isEmpty()
    }
}
