package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.ProgressSnapshot
import dev.opencoach.core.sync.port.ProgressSnapshotRepository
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
            stressRestSeconds = rs.intOrNull("stress_rest_seconds"),
            stressLowSeconds = rs.intOrNull("stress_low_seconds"),
            stressMediumSeconds = rs.intOrNull("stress_medium_seconds"),
            stressHighSeconds = rs.intOrNull("stress_high_seconds"),
        )
    }

    override fun latest(userId: UserId, date: LocalDate): ProgressSnapshot? = jdbc.query(
        """
        SELECT calendar_date, observed_at, steps, intensity_moderate, intensity_vigorous,
               stress_avg, body_battery_charged, body_battery_drained, body_battery_latest,
               stress_rest_seconds, stress_low_seconds, stress_medium_seconds, stress_high_seconds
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
                stress_avg, body_battery_charged, body_battery_drained, body_battery_latest,
                stress_rest_seconds, stress_low_seconds, stress_medium_seconds, stress_high_seconds)
            VALUES (
                :userId, :date, :observedAt, :steps, :intensityModerate, :intensityVigorous,
                :stressAvg, :bbCharged, :bbDrained, :bbLatest,
                :stressRest, :stressLow, :stressMedium, :stressHigh)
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
                .addValue("bbLatest", snapshot.bodyBatteryLatest)
                .addValue("stressRest", snapshot.stressRestSeconds)
                .addValue("stressLow", snapshot.stressLowSeconds)
                .addValue("stressMedium", snapshot.stressMediumSeconds)
                .addValue("stressHigh", snapshot.stressHighSeconds),
        ) == 1
}
