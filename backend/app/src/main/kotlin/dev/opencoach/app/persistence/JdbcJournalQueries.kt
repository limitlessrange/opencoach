package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.journal.port.HeartRateSample
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.journal.port.StoredBbEvent
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Plain-SQL read adapter for the journal's Garmin-side inputs (ADR 0010 sections 3, 4, 5 and J7). */
@Repository
class JdbcJournalQueries(private val jdbc: JdbcClient) : JournalQueries {

    override fun bodyBatteryEvents(userId: UserId, from: LocalDate, to: LocalDate): List<StoredBbEvent> =
        jdbc.sql(
            """
            SELECT calendar_date, event_type, start_utc, duration_s, impact FROM body_battery_event
            WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to ORDER BY start_utc, event_type, calendar_date
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("from", from)
            .param("to", to)
            .query { rs, _ ->
                StoredBbEvent(
                    date = checkNotNull(rs.localDateOrNull("calendar_date")),
                    type = rs.getString("event_type"),
                    start = checkNotNull(rs.instantOrNull("start_utc")),
                    durationSeconds = rs.longOrNull("duration_s"),
                    impact = rs.intOrNull("impact"),
                )
            }.list()

    override fun bodyBatteryDays(userId: UserId, from: LocalDate, to: LocalDate): Set<LocalDate> =
        jdbc.sql("SELECT calendar_date FROM body_battery WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to")
            .param("userId", userId.value)
            .param("from", from)
            .param("to", to)
            .query { rs, _ -> checkNotNull(rs.localDateOrNull("calendar_date")) }
            .list()
            .toSet()

    /**
     * ONE query over the stored `heartRateValues` rows `[epochMs, bpm|null]`. Every cast is guarded as in V4: a row that
     * is not an array and a cell that is not a number are skipped. The guards live in a MATERIALIZED CTE so the planner
     * cannot evaluate the time filter's cast before them. The date window has a one-day margin each side because
     * `calendar_date` is local to the sync zone.
     */
    override fun heartRateSamples(userId: UserId, from: Instant, to: Instant): List<HeartRateSample> =
        jdbc.sql(
            """
            WITH cells AS MATERIALIZED (
                SELECT to_timestamp((e.value ->> 0)::numeric / 1000) AS at, round((e.value ->> 1)::numeric)::integer AS bpm
                FROM daily_heart_rate h
                CROSS JOIN LATERAL jsonb_array_elements(
                    CASE WHEN jsonb_typeof(h.raw -> 'heartRateValues') = 'array'
                         THEN h.raw -> 'heartRateValues' ELSE '[]'::jsonb END) AS e(value)
                WHERE h.user_id = :userId AND h.calendar_date BETWEEN :fromDate AND :toDate
                  AND jsonb_typeof(e.value) = 'array'
                  AND jsonb_typeof(e.value -> 0) = 'number'
                  AND jsonb_typeof(e.value -> 1) = 'number'
            )
            SELECT DISTINCT ON (at) at, bpm FROM cells WHERE at >= :from AND at < :to ORDER BY at
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("fromDate", from.atOffset(ZoneOffset.UTC).toLocalDate().minusDays(1))
            .param("toDate", to.atOffset(ZoneOffset.UTC).toLocalDate().plusDays(1))
            .param("from", from.toUtc())
            .param("to", to.toUtc())
            .query { rs, _ -> HeartRateSample(checkNotNull(rs.instantOrNull("at")), rs.getInt("bpm")) }
            .list()
}
