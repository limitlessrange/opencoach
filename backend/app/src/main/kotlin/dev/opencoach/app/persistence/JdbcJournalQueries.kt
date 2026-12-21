package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.journal.port.HeartRateSample
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.journal.port.StoredBbEvent
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.databind.json.JsonMapper
import java.math.RoundingMode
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
     * ONE query: the stored `heartRateValues` array of each day, read here and not unpacked in SQL, which took Postgres
     * several times as long (BL-215, measured in docs/next-levels.md). The date window has a one-day margin each side
     * because `calendar_date` is local to the sync zone. An instant in two days' arrays counts once, the earlier day's.
     */
    override fun heartRateSamples(userId: UserId, from: Instant, to: Instant): List<HeartRateSample> =
        jdbc.sql(
            """
            SELECT h.raw -> 'heartRateValues' AS cells FROM daily_heart_rate h
            WHERE h.user_id = :userId AND h.calendar_date BETWEEN :fromDate AND :toDate ORDER BY h.calendar_date
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("fromDate", from.atOffset(ZoneOffset.UTC).toLocalDate().minusDays(1))
            .param("toDate", to.atOffset(ZoneOffset.UTC).toLocalDate().plusDays(1))
            .query { rs, _ -> rs.getString("cells")?.let { samplesOf(it, from, to) }.orEmpty() }
            .list()
            .flatten()
            .distinctBy { it.at }
            .sortedBy { it.at }

    /** Rows `[epochMs, bpm|null]` with from <= at < to; Garmin's epochs are whole milliseconds. A row that is not an array and a cell that is not a number are skipped. */
    private fun samplesOf(cells: String, from: Instant, to: Instant): List<HeartRateSample> {
        val rows = json.readTree(cells)
        if (!rows.isArray) return emptyList()
        return rows.mapNotNull { row ->
            if (!row.isArray) return@mapNotNull null
            val at = row.get(0)?.takeIf { it.isNumber }?.let { Instant.ofEpochMilli(it.longValue()) } ?: return@mapNotNull null
            val bpm = row.get(1)?.takeIf { it.isNumber } ?: return@mapNotNull null
            if (at >= from && at < to) HeartRateSample(at, bpm.decimalValue().setScale(0, RoundingMode.HALF_UP).toInt()) else null
        }
    }

    private companion object {
        val json: JsonMapper = JsonMapper.builder().build()
    }
}
