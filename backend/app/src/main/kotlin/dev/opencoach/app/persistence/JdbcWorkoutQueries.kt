package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.HeartRateSample
import dev.opencoach.core.model.HeartRateZoneRow
import dev.opencoach.core.model.RoutePoint
import dev.opencoach.core.workout.port.WorkoutQueries
import dev.opencoach.core.workout.TypeCount
import dev.opencoach.core.workout.WorkoutActivity
import dev.opencoach.core.workout.WorkoutCursor
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate

/** Plain-SQL read adapter for the workout response view (ADR 0007 section 2). No logic beyond filtering and ordering. */
@Repository
class JdbcWorkoutQueries(private val jdbc: NamedParameterJdbcTemplate) : WorkoutQueries {

    override fun activity(userId: UserId, id: Long): WorkoutActivity? = jdbc.query(
        "$SELECT_ACTIVITY WHERE a.user_id = :userId AND a.activity_id = :id AND a.start_time IS NOT NULL",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> rs.toWorkoutActivity() }.firstOrNull()

    override fun activities(userId: UserId, type: String?, before: WorkoutCursor?, limit: Int): List<WorkoutActivity> = jdbc.query(
        """
        $SELECT_ACTIVITY
        WHERE a.user_id = :userId AND a.start_time IS NOT NULL
          AND (CAST(:type AS text) IS NULL OR a.type_key = :type)
          AND (CAST(:before AS timestamptz) IS NULL OR a.start_time < :before
               OR (CAST(:beforeId AS bigint) IS NOT NULL AND a.start_time = :before AND a.activity_id < :beforeId))
        ORDER BY a.start_time DESC, a.activity_id DESC
        LIMIT :limit
        """.trimIndent(),
        MapSqlParameterSource().addValue("userId", userId.value).addValue("type", type)
            .addValue("before", before?.startTime?.toUtc()).addValue("beforeId", before?.id).addValue("limit", limit),
    ) { rs, _ -> rs.toWorkoutActivity() }

    override fun typeCounts(userId: UserId): List<TypeCount> = jdbc.query(
        """
        SELECT type_key, count(*) AS n FROM activity
        WHERE user_id = :userId AND start_time IS NOT NULL AND type_key IS NOT NULL
        GROUP BY type_key ORDER BY n DESC, type_key
        """.trimIndent(),
        mapOf("userId" to userId.value),
    ) { rs, _ -> TypeCount(checkNotNull(rs.getString("type_key")), rs.getInt("n")) }

    override fun earlierOfType(userId: UserId, typeKey: String, before: Instant, beforeId: Long, limit: Int): List<WorkoutActivity> = jdbc.query(
        """
        $SELECT_ACTIVITY
        WHERE a.user_id = :userId AND a.type_key = :type
          AND a.start_time <= :before
          AND (a.start_time < :before OR (a.start_time = :before AND a.activity_id < :beforeId))
        ORDER BY a.start_time DESC, a.activity_id DESC
        LIMIT :limit
        """.trimIndent(),
        MapSqlParameterSource().addValue("userId", userId.value).addValue("type", typeKey)
            .addValue("before", before.toUtc()).addValue("beforeId", beforeId).addValue("limit", limit),
    ) { rs, _ -> rs.toWorkoutActivity() }

    override fun startingBetween(userId: UserId, from: Instant, toExclusive: Instant): List<WorkoutActivity> = jdbc.query(
        """
        $SELECT_ACTIVITY
        WHERE a.user_id = :userId AND a.start_time >= :from AND a.start_time < :to
        ORDER BY a.start_time, a.activity_id
        """.trimIndent(),
        MapSqlParameterSource().addValue("userId", userId.value).addValue("from", from.toUtc()).addValue("to", toExclusive.toUtc()),
    ) { rs, _ -> rs.toWorkoutActivity() }

    override fun startingOnLocalDate(userId: UserId, date: LocalDate): List<WorkoutActivity> = jdbc.query(
        """
        $SELECT_ACTIVITY
        WHERE a.user_id = :userId AND a.start_time IS NOT NULL AND a.start_time_local::date = :date
        ORDER BY a.start_time, a.activity_id
        """.trimIndent(),
        mapOf("userId" to userId.value, "date" to date),
    ) { rs, _ -> rs.toWorkoutActivity() }

    override fun latestChangeOn(userId: UserId, date: LocalDate, from: Instant, toExclusive: Instant): Instant? = jdbc.query(
        """
        SELECT max(GREATEST(a.first_synced_at, f.updated_at)) AS latest
        FROM activity a
        LEFT JOIN activity_feel f ON f.user_id = a.user_id AND f.activity_id = a.activity_id
        WHERE a.user_id = :userId
          AND (a.start_time_local::date = :date OR (a.start_time_local IS NULL AND a.start_time >= :from AND a.start_time < :to))
        """.trimIndent(),
        MapSqlParameterSource().addValue("userId", userId.value).addValue("date", date)
            .addValue("from", from.toUtc()).addValue("to", toExclusive.toUtc()),
    ) { rs, _ -> rs.instantOrNull("latest") }.firstOrNull()

    override fun heartRate(userId: UserId, activityId: Long): List<HeartRateSample> =
        activityHeartRateSamples(jdbc, userId, activityId)

    override fun lastHeartRateTimestamps(userId: UserId, activityIds: Collection<Long>): Map<Long, Instant> {
        if (activityIds.isEmpty()) return emptyMap()
        return jdbc.query(
            """
            SELECT activity_id, max(ts) AS last_ts FROM activity_heart_rate_sample
            WHERE user_id = :userId AND activity_id IN (:ids) GROUP BY activity_id
            """.trimIndent(),
            mapOf("userId" to userId.value, "ids" to activityIds),
        ) { rs, _ -> rs.getLong("activity_id") to checkNotNull(rs.instantOrNull("last_ts")) }.toMap()
    }

    override fun routePoints(userId: UserId, activityId: Long): List<RoutePoint> = jdbc.query(
        "SELECT ts, lat, lon, bpm, speed_mps FROM activity_route_point WHERE user_id = :userId AND activity_id = :id ORDER BY seq",
        mapOf("userId" to userId.value, "id" to activityId),
    ) { rs, _ ->
        RoutePoint(
            timestamp = checkNotNull(rs.instantOrNull("ts")),
            lat = rs.getDouble("lat"),
            lon = rs.getDouble("lon"),
            bpm = rs.intOrNull("bpm"),
            speedMps = rs.getFloat("speed_mps").takeUnless { rs.wasNull() }?.toDouble(),
        )
    }

    override fun heartRateZones(userId: UserId, sport: String): HeartRateZoneRow? = jdbc.query(
        """
        SELECT sport, zone1_floor, zone2_floor, zone3_floor, zone4_floor, zone5_floor FROM heart_rate_zones
        WHERE user_id = :userId AND sport = :sport
        """.trimIndent(),
        mapOf("userId" to userId.value, "sport" to sport),
    ) { rs, _ ->
        HeartRateZoneRow(
            rs.getString("sport"),
            (1..ZONES).map { rs.intOrNull("zone${it}_floor") },
        )
    }.firstOrNull()

    override fun sleepEnds(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, Instant> = jdbc.query(
        "SELECT calendar_date, sleep_end FROM sleep WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to AND sleep_end IS NOT NULL",
        mapOf("userId" to userId.value, "from" to from, "to" to to),
    ) { rs, _ -> checkNotNull(rs.localDateOrNull("calendar_date")) to checkNotNull(rs.instantOrNull("sleep_end")) }.toMap()


    private fun ResultSet.toWorkoutActivity() = WorkoutActivity(
        id = getLong("activity_id"),
        name = getString("name"),
        typeKey = getString("type_key"),
        startTime = checkNotNull(instantOrNull("start_time")),
        startTimeLocal = localDateTimeOrNull("start_time_local"),
        durationSeconds = doubleOrNull("duration_seconds"),
        distanceMeters = doubleOrNull("distance_meters"),
        averageHeartRate = doubleOrNull("average_heart_rate"),
        maxHeartRate = doubleOrNull("max_heart_rate"),
        calories = doubleOrNull("calories"),
        aerobicTrainingEffect = doubleOrNull("aerobic_training_effect"),
        anaerobicTrainingEffect = doubleOrNull("anaerobic_training_effect"),
        trainingEffectLabel = getString("training_effect_label"),
        trainingLoad = doubleOrNull("training_load"),
        bodyBatteryDifference = doubleOrNull("body_battery_difference"),
        recoveryHeartRate = intOrNull("recovery_heart_rate"),
        hrTimeInZoneSeconds = getArray("hr_time_in_zone_seconds")?.let { array ->
            (array.array as Array<*>).map { it as Double? }
        },
        hasHeartRate = getBoolean("has_heart_rate"),
        hasRoute = getBoolean("has_route"),
    )

    private companion object {
        const val ZONES = 5
        const val SELECT_ACTIVITY = """
            SELECT a.activity_id, a.name, a.type_key, a.start_time, a.start_time_local, a.duration_seconds,
                   a.distance_meters, a.average_heart_rate, a.max_heart_rate, a.calories,
                   a.aerobic_training_effect, a.anaerobic_training_effect, a.training_effect_label,
                   a.training_load, a.body_battery_difference, a.recovery_heart_rate, a.hr_time_in_zone_seconds,
                   EXISTS (SELECT 1 FROM activity_heart_rate_sample hr
                           WHERE hr.user_id = a.user_id AND hr.activity_id = a.activity_id) AS has_heart_rate,
                   a.route_status = 'DONE' AS has_route
            FROM activity a"""
    }
}
