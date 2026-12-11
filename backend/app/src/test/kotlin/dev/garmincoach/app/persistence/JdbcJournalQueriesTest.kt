package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.core.owner.*
import dev.garmincoach.app.support.bodyBattery
import dev.garmincoach.core.model.BodyBatteryEvent
import dev.garmincoach.core.port.HeartRateSample
import dev.garmincoach.core.port.StoredBbEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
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
}
