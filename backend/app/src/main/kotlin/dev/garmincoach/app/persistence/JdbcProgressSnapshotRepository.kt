package dev.garmincoach.app.persistence

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.model.ProgressSnapshot
import dev.garmincoach.core.port.ProgressSnapshotRepository
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.LocalDate

/** Snapshots per user; every statement names `user_id` explicitly (ADR 0019). */
@Repository
class JdbcProgressSnapshotRepository(private val jdbc: NamedParameterJdbcTemplate) : ProgressSnapshotRepository {

    private val mapper = RowMapper { rs, _ ->
        ProgressSnapshot(
            date = checkNotNull(rs.localDateOrNull("calendar_date")),
            observedAt = checkNotNull(rs.instantOrNull("observed_at")),
            steps = rs.intOrNull("steps"),
            intensityModerate = rs.intOrNull("intensity_moderate"),
            intensityVigorous = rs.intOrNull("intensity_vigorous"),
            stressAvg = rs.intOrNull("stress_avg"),
            bodyBatteryCharged = rs.intOrNull("body_battery_charged"),
            bodyBatteryDrained = rs.intOrNull("body_battery_drained"),
            bodyBatteryLatest = rs.intOrNull("body_battery_latest"),
        )
    }

    override fun latest(userId: UserId, date: LocalDate): ProgressSnapshot? = jdbc.query(
        """
        SELECT calendar_date, observed_at, steps, intensity_moderate, intensity_vigorous,
               stress_avg, body_battery_charged, body_battery_drained, body_battery_latest
        FROM daily_progress WHERE user_id = :userId AND calendar_date = :date ORDER BY observed_at DESC LIMIT 1
        """.trimIndent(),
        mapOf("userId" to userId.value, "date" to date),
        mapper,
    ).firstOrNull()

    override fun insert(userId: UserId, snapshot: ProgressSnapshot): Boolean =
        jdbc.update(
            """
            INSERT INTO daily_progress (
                user_id, calendar_date, observed_at, steps, intensity_moderate, intensity_vigorous,
                stress_avg, body_battery_charged, body_battery_drained, body_battery_latest)
            VALUES (
                :userId, :date, :observedAt, :steps, :intensityModerate, :intensityVigorous,
                :stressAvg, :bbCharged, :bbDrained, :bbLatest)
            ON CONFLICT (user_id, calendar_date, observed_at) DO NOTHING
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("date", snapshot.date)
                .addValue("observedAt", snapshot.observedAt.toUtc())
                .addValue("steps", snapshot.steps)
                .addValue("intensityModerate", snapshot.intensityModerate)
                .addValue("intensityVigorous", snapshot.intensityVigorous)
                .addValue("stressAvg", snapshot.stressAvg)
                .addValue("bbCharged", snapshot.bodyBatteryCharged)
                .addValue("bbDrained", snapshot.bodyBatteryDrained)
                .addValue("bbLatest", snapshot.bodyBatteryLatest),
        ) == 1
}
