package dev.garmincoach.stub

import dev.garmincoach.garmin.contract.ContractSpec
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * ADR 0010 section 9: every Body Battery report the stub serves carries `bodyBatteryActivityEvent` (SLEEP per night,
 * ACTIVITY per activity, RECOVERY on most days), and scenario J4 puts the moments on yesterday. Read as served (HTTP).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StubBodyBatteryEventTest {
    private val stub = StubHarness()
    private val json = JsonMapper.builder().build()
    private val effective = ContractSpec.effective()

    @AfterAll
    fun stopStub() = stub.close()

    private class Event(val type: String, val start: Instant, val minutes: Long, val impact: Int)

    private val bbPath = "/wellness-service/wellness/bodyBattery/reports/daily"

    private fun reports(from: LocalDate, to: LocalDate): Map<LocalDate, List<Event>> =
        json.readTree(stub.get("$bbPath?startDate=$from&endDate=$to").text).associate { report ->
            LocalDate.parse(report.path("date").asString()) to report.path("bodyBatteryActivityEvent").toList().map { e ->
                Event(
                    e.path("eventType").asString(),
                    LocalDateTime.parse(e.path("eventStartTimeGmt").asString()).toInstant(ZoneOffset.UTC),
                    e.path("durationInMilliseconds").asLong() / 60_000,
                    e.path("bodyBatteryImpact").asInt(),
                )
            }
        }

    private val yesterday = TODAY.minusDays(1)

    private fun local(e: Event) = e.start.atZone(ZONE).toLocalTime()

    @Test
    fun `every report has a SLEEP event, every completed activity an ACTIVITY event, and most days a RECOVERY event`() {
        val from = TODAY.minusDays(Scenarios.WINDOW_DAYS - 1)
        val byDay = (0 until 3).flatMap { chunk ->
            val start = from.plusDays(chunk * 28L)
            reports(start, minOf(start.plusDays(27), TODAY)).entries
        }.associate { it.key to it.value }
        assertThat(byDay).isNotEmpty()

        byDay.forEach { (date, events) ->
            assertThat(events.count { it.type == "SLEEP" }).describedAs("SLEEP on $date").isEqualTo(1)
            val plan = requireNotNull(stub.days().day(date))
            assertThat(events.count { it.type == "ACTIVITY" }).describedAs("ACTIVITY on $date")
                .isEqualTo(stub.wellness().completedActivities(plan).size)
        }
        val recoveryDays = byDay.values.count { events -> events.any { it.type == "RECOVERY" } }
        assertThat(recoveryDays).isGreaterThan(byDay.size / 2).isLessThan(byDay.size)
        val impacts = byDay.values.flatten().filter { it.type == "RECOVERY" }.map { it.impact }.toSet()
        assertThat(impacts.size).describedAs("varied recovery impact").isGreaterThanOrEqualTo(4)
        assertThat(impacts).allMatch { it > 0 }
    }

    @Test
    fun `yesterday carries the J4 moments in local time, and no other RECOVERY`() {
        val events = requireNotNull(reports(yesterday, yesterday)[yesterday])

        fun of(type: String) = events.filter { it.type == type }
        assertThat(of("STRESS").map { Triple(local(it), it.minutes, it.impact) })
            .containsExactly(Triple(LocalTime.of(9, 30), 35L, -6))
        assertThat(of("RECOVERY").map { Triple(local(it), it.minutes, it.impact) })
            .containsExactlyInAnyOrder(Triple(LocalTime.of(15, 10), 50L, 12), Triple(LocalTime.of(11, 20), 8L, 2))
        assertThat(of("SLEEP")).hasSize(1)
    }

    @Test
    fun `yesterday's heart rate in the long RECOVERY window is clearly below the usual for that window`() {
        fun windowMean(date: LocalDate): Double {
            val rows = json.readTree(stub.get("/wellness-service/wellness/dailyHeartRate?date=$date").text).path("heartRateValues").toList()
            return rows.filter { inWindow(it) && !it.get(1).isNull }.map { it.get(1).asInt() }.average()
        }
        // Days without an activity in the window, outside the scenario weeks, so only the J4 drop differs.
        val plain = (2L..30L).map { TODAY.minusDays(it) }.filter { Scenarios.rhythmDay(stub.days().rel(it)) }.filter { d ->
            stub.wellness().completedActivities(requireNotNull(stub.days().day(d))).none { a ->
                val s = a.start.atZone(ZONE).toLocalTime()
                val e = a.end.atZone(ZONE).toLocalTime()
                s < Scenarios.momentRecoveryEnd && e > Scenarios.momentRecoveryStart
            }
        }
        assertThat(plain.size).isGreaterThanOrEqualTo(8)
        val delta = windowMean(yesterday) - plain.map(::windowMean).average()
        assertThat(delta).describedAs("J4 heart rate delta").isBetween(-16.0, -8.0)
    }

    private fun inWindow(row: JsonNode): Boolean {
        val local = Instant.ofEpochMilli(row.get(0).asLong()).atZone(ZONE).toLocalTime()
        return !local.isBefore(Scenarios.momentRecoveryStart) && local.isBefore(Scenarios.momentRecoveryEnd)
    }

    @Test
    fun `a served day with events conforms to the effective spec and is not vacuous`() {
        val body = stub.get("$bbPath?startDate=$yesterday&endDate=$yesterday").text
        assertThat(body).contains("bodyBatteryActivityEvent")
        assertThat(effective.violations(body, "/wellness-service/wellness/bodyBattery/reports/daily", bbPath)).isEmpty()
    }

    @Test
    fun `today's RECOVERY events only appear once they have ended`() {
        val now = stub.clock.instant()
        reports(TODAY, TODAY).getValue(TODAY).filter { it.type == "RECOVERY" }.forEach {
            assertThat(it.start.plusSeconds(it.minutes * 60)).isBeforeOrEqualTo(now)
        }
    }
}
