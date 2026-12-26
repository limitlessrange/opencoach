package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.Vo2MaxSport
import dev.opencoach.core.fitness.port.FitnessAgePoint
import dev.opencoach.core.status.port.ProgressPoint
import dev.opencoach.core.status.port.StatusQueries
import dev.opencoach.core.status.port.StatusSession
import dev.opencoach.core.fitness.port.Vo2Point
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.LocalDate

/** Plain-SQL read adapter of `GET /api/status` (ADR 0014 section 6): one query per method, no arithmetic. */
@Repository
class JdbcStatusQueries(private val jdbc: JdbcClient) : StatusQueries {

    override fun sleepArrivals(userId: UserId, range: DateRange): Map<LocalDate, Instant> = jdbc.sql(
        """
        SELECT calendar_date, first_synced_at FROM sleep
        WHERE user_id = :userId AND first_synced_at IS NOT NULL AND calendar_date BETWEEN :start AND :end
        """.trimIndent(),
    ).param("userId", userId.value).param("start", range.start).param("end", range.end)
        .query { rs, _ -> checkNotNull(rs.localDateOrNull("calendar_date")) to checkNotNull(rs.instantOrNull("first_synced_at")) }
        .list().toMap()

    override fun vo2Max(userId: UserId, range: DateRange): List<Vo2Point> = jdbc.sql(
        """
        SELECT calendar_date, sport, value, precise_value FROM vo2_max
        WHERE user_id = :userId AND calendar_date BETWEEN :start AND :end ORDER BY calendar_date, sport
        """.trimIndent(),
    ).param("userId", userId.value).param("start", range.start).param("end", range.end)
        .query { rs, _ ->
            Vo2Point(
                date = checkNotNull(rs.localDateOrNull("calendar_date")),
                sport = Vo2MaxSport.valueOf(rs.getString("sport")),
                value = rs.doubleOrNull("value"),
                preciseValue = rs.doubleOrNull("precise_value"),
            )
        }.list()

    override fun fitnessAge(userId: UserId, range: DateRange): List<FitnessAgePoint> = jdbc.sql(
        """
        SELECT calendar_date, fitness_age, chronological_age, achievable_fitness_age FROM fitness_age
        WHERE user_id = :userId AND calendar_date BETWEEN :start AND :end ORDER BY calendar_date
        """.trimIndent(),
    ).param("userId", userId.value).param("start", range.start).param("end", range.end)
        .query { rs, _ ->
            FitnessAgePoint(
                date = checkNotNull(rs.localDateOrNull("calendar_date")),
                fitnessAge = rs.doubleOrNull("fitness_age"),
                chronologicalAge = rs.intOrNull("chronological_age"),
                achievableFitnessAge = rs.doubleOrNull("achievable_fitness_age"),
            )
        }.list()

    /** The last heart-rate sample is only looked up for rows without a duration (as in [JdbcInsightsQueries]). */
    override fun sessions(userId: UserId, range: DateRange): List<StatusSession> = jdbc.sql(
        """
        SELECT a.activity_id, a.type_key, a.name, a.start_time, a.start_time_local, a.duration_seconds,
               a.aerobic_training_effect, a.anaerobic_training_effect, a.training_load, a.training_effect_label,
               a.distance_meters,
               CASE WHEN a.duration_seconds IS NULL
                    THEN (SELECT max(h.ts) FROM activity_heart_rate_sample h
                          WHERE h.user_id = a.user_id AND h.activity_id = a.activity_id)
               END AS last_heart_rate
        FROM activity a
        WHERE a.user_id = :userId AND a.start_time IS NOT NULL AND a.start_time_local IS NOT NULL
          AND a.start_time_local >= :start AND a.start_time_local < :endExclusive
        ORDER BY a.start_time, a.activity_id
        """.trimIndent(),
    ).param("userId", userId.value).param("start", range.start.atStartOfDay()).param("endExclusive", range.end.plusDays(1).atStartOfDay())
        .query { rs, _ ->
            StatusSession(
                id = rs.getLong("activity_id"),
                typeKey = rs.getString("type_key"),
                name = rs.getString("name"),
                startTime = checkNotNull(rs.instantOrNull("start_time")),
                startTimeLocal = checkNotNull(rs.localDateTimeOrNull("start_time_local")),
                durationSeconds = rs.doubleOrNull("duration_seconds"),
                lastHeartRate = rs.instantOrNull("last_heart_rate"),
                aerobicTrainingEffect = rs.doubleOrNull("aerobic_training_effect"),
                anaerobicTrainingEffect = rs.doubleOrNull("anaerobic_training_effect"),
                trainingLoad = rs.doubleOrNull("training_load"),
                trainingEffectLabel = rs.getString("training_effect_label"),
                distanceMeters = rs.doubleOrNull("distance_meters"),
            )
        }.list()

    override fun progressSnapshots(userId: UserId, range: DateRange): List<ProgressPoint> = jdbc.sql(
        """
        SELECT calendar_date, observed_at, stress_avg FROM daily_progress
        WHERE user_id = :userId AND stress_avg IS NOT NULL AND calendar_date BETWEEN :start AND :end ORDER BY observed_at
        """.trimIndent(),
    ).param("userId", userId.value).param("start", range.start).param("end", range.end)
        .query { rs, _ ->
            ProgressPoint(checkNotNull(rs.localDateOrNull("calendar_date")), checkNotNull(rs.instantOrNull("observed_at")), rs.getInt("stress_avg"))
        }.list()
}
