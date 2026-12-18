package dev.opencoach.app.persistence

import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.core.owner.*
import dev.opencoach.app.support.bodyBattery
import dev.opencoach.core.model.BodyBatteryEvent
import dev.opencoach.core.journal.port.HeartRateSample
import dev.opencoach.core.journal.port.StoredBbEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** ADR 0010 sections 3, 4 and J7: the Garmin-side reads of the journal. */
@PersistenceTest
class JdbcJournalQueriesTest @Autowired constructor(
    private val queries: JdbcJournalQueries,
    private val wellness: JdbcWellnessRepository,
    private val jdbc: JdbcTemplate,
) {
    private val day = LocalDate.of(2026, 11, 21)

    private fun at(time: String) = Instant.parse("2026-11-21T${time}Z")

    private fun event(type: String, time: String, impact: Int? = 5, duration: Long? = 600) = BodyBatteryEvent(type, at(time), duration, impact, "ignored", "ignored")

    private fun stored(date: LocalDate, type: String, time: String, impact: Int? = 5, duration: Long? = 600) = StoredBbEvent(date, type, at(time), duration, impact)

    @Test
    fun `body battery events in the inclusive range come ascending by start then type, with nullable duration and impact`() {
        wellness.upsertBodyBattery(testUser(), 
            listOf(
                bodyBattery(day, events = listOf(event("STRESS", "09:30:00", impact = -6), event("RECOVERY", "09:30:00", impact = null, duration = null), event("SLEEP", "00:10:00", impact = 50))),
                bodyBattery(day.plusDays(1), events = listOf(event("RECOVERY", "13:00:00"))),
                bodyBattery(day.plusDays(2), events = listOf(event("RECOVERY", "14:00:00"))),
            ),
        )

        val events = queries.bodyBatteryEvents(testUser(), day, day.plusDays(1))

        assertThat(events).containsExactly(
            stored(day, "SLEEP", "00:10:00", impact = 50),
            stored(day, "RECOVERY", "09:30:00", impact = null, duration = null),
            stored(day, "STRESS", "09:30:00", impact = -6),
            stored(day.plusDays(1), "RECOVERY", "13:00:00"),
        )
        assertThat(queries.bodyBatteryEvents(testUser(), day.minusDays(5), day.minusDays(1))).isEmpty()
    }

    @Test
    fun `bodyBatteryDays tells a day with a report but no events from a day without a report`() {
        wellness.upsertBodyBattery(testUser(), listOf(bodyBattery(day), bodyBattery(day.plusDays(1)), bodyBattery(day.plusDays(5))))

        assertThat(queries.bodyBatteryDays(testUser(), day, day.plusDays(2))).containsExactlyInAnyOrder(day, day.plusDays(1))
        assertThat(queries.bodyBatteryDays(testUser(), day.plusDays(2), day.plusDays(3))).isEmpty()
    }

    private fun heartRate(date: LocalDate, rawValues: String) = jdbc.update(
        "INSERT INTO daily_heart_rate (user_id, calendar_date, raw, synced_at) VALUES (?, ?, ?::jsonb, now()) ON CONFLICT (user_id, calendar_date) DO UPDATE SET raw = EXCLUDED.raw",
        testUser().value, date, """{"heartRateValues":$rawValues}""",
    )

    private fun ms(time: String) = at(time).toEpochMilli()

    @Test
    fun `heart rate samples skip null cells and rows that are not arrays, and honour from inclusive and to exclusive`() {
        heartRate(
            day,
            "[[${ms("10:00:00")},60],[${ms("10:02:00")},null],[${ms("10:04:00")},\"x\"],[\"y\",70],[${ms("10:06:00")}],5,null," +
                "[${ms("10:08:00")},64.5],[${ms("10:10:00")},66],[${ms("10:12:00")},68]]",
        )

        val samples = queries.heartRateSamples(testUser(), at("10:00:00"), at("10:12:00"))

        assertThat(samples).containsExactly(
            HeartRateSample(at("10:00:00"), 60),
            HeartRateSample(at("10:08:00"), 65), // rounded half up like V4
            HeartRateSample(at("10:10:00"), 66),
        )
    }

    @Test
    fun `heart rate samples reach across the dates of the window with a day margin and come ascending`() {
        // A sample at 23:30 UTC belongs to the NEXT local date in a zone east of UTC: it sits in the later row.
        heartRate(day.plusDays(1), "[[${ms("23:30:00")},61],[${Instant.parse("2026-11-22T00:30:00Z").toEpochMilli()},62]]")
        heartRate(day, "[[${ms("22:00:00")},59]]")
        heartRate(day.plusDays(9), "[[${Instant.parse("2026-11-30T12:00:00Z").toEpochMilli()},99]]")

        val samples = queries.heartRateSamples(testUser(), at("21:00:00"), Instant.parse("2026-11-22T01:00:00Z"))

        assertThat(samples).containsExactly(
            HeartRateSample(at("22:00:00"), 59),
            HeartRateSample(at("23:30:00"), 61),
            HeartRateSample(Instant.parse("2026-11-22T00:30:00Z"), 62),
        )
    }

    @Test
    fun `heart rate samples tolerate a row without heartRateValues or with a non-array value`() {
        jdbc.update("INSERT INTO daily_heart_rate (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{}'::jsonb, now())", testUser().value, day.minusDays(1))
        jdbc.update(
            "INSERT INTO daily_heart_rate (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{\"heartRateValues\":\"oops\"}'::jsonb, now())",
            testUser().value, day,
        )
        heartRate(day.plusDays(1), "[[${Instant.parse("2026-11-22T10:00:00Z").toEpochMilli()},70]]")

        assertThat(queries.heartRateSamples(testUser(), at("00:00:00"), Instant.parse("2026-11-22T23:00:00Z")))
            .containsExactly(HeartRateSample(Instant.parse("2026-11-22T10:00:00Z"), 70))
    }

    @Test
    fun `an instant that two days hold comes once, with the earlier day's value`() {
        heartRate(day.plusDays(1), "[[${ms("23:00:00")},62],[${ms("22:58:00")},64]]")
        heartRate(day, "[[${ms("23:00:00")},61]]")

        val samples = queries.heartRateSamples(testUser(), at("22:00:00"), at("23:30:00"))

        assertThat(samples).containsExactly(HeartRateSample(at("22:58:00"), 64), HeartRateSample(at("23:00:00"), 61))
    }

    @Test
    fun `bounds between two milliseconds are not rounded`() {
        heartRate(day, "[[${ms("10:00:00")},60],[${ms("10:02:00")},61]]")
        val halfMilli = Duration.ofNanos(500_000)

        val samples = queries.heartRateSamples(testUser(), at("10:00:00").plus(halfMilli), at("10:02:00").plus(halfMilli))

        assertThat(samples).containsExactly(HeartRateSample(at("10:02:00"), 61))
    }

    @Test
    fun `heart rate samples are the ones Postgres itself reads from the same arrays`() {
        // The query this read replaced (BL-215), as the reference: 17 days with a sample every 2 minutes, gaps, halves and junk.
        val random = java.util.Random(215)
        for (back in 0L..16L) {
            val start = day.minusDays(back).atStartOfDay(java.time.ZoneId.of("Europe/Amsterdam")).toInstant().toEpochMilli()
            heartRate(
                day.minusDays(back),
                (0 until 720).joinToString(",", "[", "]") { i ->
                    val bpm = when (random.nextInt(12)) { 0 -> "null"; 1 -> "\"x\""; 2 -> "${50 + random.nextInt(60)}.5"; else -> "${50 + random.nextInt(60)}" }
                    if (random.nextInt(50) == 0) "null" else "[${start + i * 120_000L},$bpm]"
                },
            )
        }
        val from = at("15:11:00").minusSeconds(14 * 86_400L)
        val to = at("16:03:00")
        val reference = jdbc.query(
            """
            WITH cells AS MATERIALIZED (
                SELECT to_timestamp((e.value ->> 0)::numeric / 1000) AS at, round((e.value ->> 1)::numeric)::integer AS bpm
                FROM daily_heart_rate h CROSS JOIN LATERAL jsonb_array_elements(h.raw -> 'heartRateValues') AS e(value)
                WHERE h.user_id = ? AND jsonb_typeof(e.value) = 'array' AND jsonb_typeof(e.value -> 1) = 'number'
            )
            SELECT at, bpm FROM cells WHERE at >= ? AND at < ? ORDER BY at
            """.trimIndent(),
            { rs, _ -> HeartRateSample(rs.getTimestamp("at").toInstant(), rs.getInt("bpm")) },
            testUser().value, java.sql.Timestamp.from(from), java.sql.Timestamp.from(to),
        )

        assertThat(reference).hasSizeGreaterThan(5_000)
        assertThat(queries.heartRateSamples(testUser(), from, to)).isEqualTo(reference)
    }
}
