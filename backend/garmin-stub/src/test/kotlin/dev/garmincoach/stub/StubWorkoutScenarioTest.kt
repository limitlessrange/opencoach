package dev.garmincoach.stub

import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.garmin.GarminClientConfig
import dev.garmincoach.garmin.GarminPersonalApiClient
import dev.garmincoach.garmin.fit.ActivityArchive
import dev.garmincoach.garmin.fit.FitHeartRateDecoder
import dev.garmincoach.garmin.fit.HeartRateSamplePoint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * ADR 0007 section 4: what the default scenario must contain for the workout response view. Everything is read through
 * the real client (what the stub SERVES) and judged by the definitions of ADR 0007 section 1.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.junit.jupiter.api.Tag("scenario")
class StubWorkoutScenarioTest {
    private val stub = StubHarness()
    private val client = GarminPersonalApiClient(
        GarminClientConfig(baseUrl = URI.create(stub.baseUrl), minRequestInterval = Duration.ZERO),
        ApiKeySupplier { "stub-key" },
        Clock.fixed(NOW, ZONE),
    )

    private class Session(val id: Long, val typeKey: String, val start: Instant, val end: Instant)

    private val sessions: List<Session> = client.searchActivities(TODAY.minusDays(Scenarios.WINDOW_DAYS - 1), TODAY, 0, 100).map {
        val dto = requireNotNull(it.dto)
        val start = LocalDateTime.parse(requireNotNull(dto.startTimeGMT), GMT).toInstant(ZoneOffset.UTC)
        Session(requireNotNull(dto.activityId), requireNotNull(dto.activityType?.typeKey), start, start.plusSeconds(requireNotNull(dto.duration).toLong()))
    }.sortedBy { it.start }

    /** sleep_end per wake date, as served. */
    private val sleepEnd: Map<LocalDate, Instant> = generateSequence(TODAY.minusDays(Scenarios.WINDOW_DAYS - 1)) { it.plusDays(SLEEP_CHUNK_DAYS) }
        .takeWhile { !it.isAfter(TODAY) }
        .flatMap { from -> client.sleepSummaries(from, minOf(from.plusDays(SLEEP_CHUNK_DAYS - 1), TODAY)) }
        .associate {
        LocalDate.parse(requireNotNull(it.dto.calendarDate)) to Instant.ofEpochMilli(requireNotNull(it.dto.sleepEndTimestampGMT))
    }

    private val fitCache = HashMap<Long, List<HeartRateSamplePoint>>()
    private fun series(id: Long) = fitCache.getOrPut(id) { FitHeartRateDecoder.decode(ActivityArchive.extractFit(client.downloadActivityFile(id))) }

    @AfterAll
    fun stopStub() = stub.close()

    private fun localDate(instant: Instant): LocalDate = instant.atZone(ZONE).toLocalDate()

    private fun wake(date: LocalDate): Instant = sleepEnd[date] ?: date.atTime(12, 0).atZone(ZONE).toInstant()

    /** ADR 0007 section 1: M1 = E when that date's sleep ends after the activity, else E + 1. */
    private fun morning1(session: Session): LocalDate {
        val e = localDate(session.end)
        return if (sleepEnd[e]?.isAfter(session.end) == true) e else e.plusDays(1)
    }

    private fun overlapsOf(session: Session): List<Session> {
        val window = session.end until wake(morning1(session).plusDays(1))
        return sessions.filter { it.id != session.id && it.start in window }
    }

    private infix fun Instant.until(end: Instant) = object {
        operator fun contains(t: Instant) = !t.isBefore(this@until) && t.isBefore(end)
    }

    @Test
    fun `one workout type has at least 10 sessions, each with a heart rate series`() {
        val byType = sessions.groupBy { it.typeKey }.mapValues { it.value.size }
        val (type, count) = byType.maxBy { it.value }
        assertThat(count).describedAs("sessions per type $byType").isGreaterThanOrEqualTo(10)
        sessions.filter { it.typeKey == type }.forEach { assertThat(series(it.id)).describedAs("HR series of ${it.id}").isNotEmpty() }
    }

    @Test
    fun `a session has another session starting inside its window up to morning 2's wake`() {
        val withOverlap = sessions.filter { overlapsOf(it).isNotEmpty() }
        assertThat(withOverlap).describedAs("sessions with an overlap").isNotEmpty()
        withOverlap.forEach { assertThat(series(it.id)).describedAs("HR series of ${it.id}").isNotEmpty() }
    }

    @Test
    fun `a session ends after midnight on a night whose wake is later, so morning 1 is the end date`() {
        val late = sessions.filter { localDate(it.end) != localDate(it.start) && morning1(it) == localDate(it.end) }
        assertThat(late).describedAs("sessions ending after midnight with M1 = E").isNotEmpty()
        late.forEach { assertThat(series(it.id)).describedAs("HR series of ${it.id}").isNotEmpty() }
        // The next day has a session of its own, which lands in the window: the overlap case is not only a weekday accident.
        assertThat(late.any { overlapsOf(it).isNotEmpty() }).isTrue()
    }

    @Test
    fun `a session's heart rate series runs at least 2 minutes past its end so both recovery drops exist`() {
        val drops = sessions.mapNotNull { session ->
            val samples = series(session.id)
            val atEnd = samples.lastOrNull { !it.timestamp.isAfter(session.end) } ?: return@mapNotNull null
            fun drop(seconds: Long): Int? =
                samples.firstOrNull { !it.timestamp.isBefore(session.end.plusSeconds(seconds)) && !it.timestamp.isAfter(session.end.plusSeconds(seconds + 15)) }
                    ?.let { atEnd.bpm - it.bpm }
            val d60 = drop(60)
            val d120 = drop(120)
            if (d60 != null && d120 != null) session to (d60 to d120) else null
        }
        assertThat(drops).describedAs("sessions with drop60s and drop120s").isNotEmpty()
        drops.forEach { (_, d) -> assertThat(d.first).isPositive(); assertThat(d.second).isGreaterThan(d.first) }
    }

    @Test
    fun `a session from yesterday evening leaves morning 2 in the future`() {
        val yesterdayEvening = sessions.filter { localDate(it.end) == TODAY.minusDays(1) && it.end.atZone(ZONE).hour >= 17 }
        assertThat(yesterdayEvening).describedAs("sessions ending yesterday evening").isNotEmpty()
        yesterdayEvening.forEach { assertThat(morning1(it).plusDays(1)).describedAs("morning 2 of ${it.id}").isAfter(TODAY) }
    }

    @Test
    fun `the heart rate zones include a DEFAULT row`() {
        val zones = client.heartRateZones().map { it.dto }
        val default = zones.single { it.sport?.value == "DEFAULT" }
        assertThat(listOf(default.zone1Floor, default.zone2Floor, default.zone3Floor, default.zone4Floor, default.zone5Floor)).doesNotContainNull().isSorted()
    }

    private companion object {
        const val SLEEP_CHUNK_DAYS = 28L
        val GMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}
