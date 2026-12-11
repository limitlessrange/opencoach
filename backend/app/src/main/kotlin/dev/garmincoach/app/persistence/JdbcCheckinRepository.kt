package dev.garmincoach.app.persistence

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.checkin.CheckIn
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.port.CheckinRepository
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.LocalDate

/**
 * ADR 0008 section 3, ADR 0009 section 3 (energy only; V6 `soreness`/`areas` are history, written NULL/'{}', never
 * read). Local data, not a Garmin record: no `raw` column. `created_at` is set once, on the first insert.
 */
@Repository
class JdbcCheckinRepository(private val jdbc: JdbcClient) : CheckinRepository {

    private val mapper = RowMapper { rs, _ ->
        CheckIn(
            date = checkNotNull(rs.localDateOrNull("calendar_date")),
            energy = checkNotNull(rs.intOrNull("energy")),
            updatedAt = checkNotNull(rs.instantOrNull("updated_at")),
        )
    }

    override fun upsert(userId: UserId, checkIn: CheckIn) {
        val at = checkIn.updatedAt.toUtc()
        jdbc.sql(
            """
            INSERT INTO morning_checkin (user_id, calendar_date, energy, soreness, areas, created_at, updated_at)
            VALUES (:userId, :date, :energy, NULL, '{}', :at, :at)
            ON CONFLICT (user_id, calendar_date) DO UPDATE SET energy = EXCLUDED.energy, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("date", checkIn.date)
            .param("energy", checkIn.energy)
            .param("at", at)
            .update()
    }

    override fun find(userId: UserId, date: LocalDate): CheckIn? =
        jdbc.sql("SELECT calendar_date, energy, updated_at FROM morning_checkin WHERE user_id = :userId AND calendar_date = :date")
            .param("userId", userId.value)
            .param("date", date)
            .query(mapper)
            .list()
            .firstOrNull()

    override fun range(userId: UserId, range: DateRange): List<CheckIn> =
        jdbc.sql(
            """
            SELECT calendar_date, energy, updated_at FROM morning_checkin
            WHERE user_id = :userId AND calendar_date BETWEEN :start AND :end ORDER BY calendar_date
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("start", range.start)
            .param("end", range.end)
            .query(mapper)
            .list()
}
