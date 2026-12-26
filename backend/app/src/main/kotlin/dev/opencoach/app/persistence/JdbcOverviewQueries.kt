package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.ActivityFileStatus
import dev.opencoach.core.model.HeartRateSample
import dev.opencoach.core.history.port.ActivityOverview
import dev.opencoach.core.history.port.DailyOverview
import dev.opencoach.core.history.port.OverviewQueries
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository

@Repository
class JdbcOverviewQueries(private val jdbc: NamedParameterJdbcTemplate) : OverviewQueries {

    override fun recentDays(userId: UserId, limit: Int): List<DailyOverview> = jdbc.query(
        """
        WITH days AS (
            SELECT calendar_date FROM daily_summary WHERE user_id = :userId
            UNION SELECT calendar_date FROM sleep WHERE user_id = :userId
            UNION SELECT calendar_date FROM hrv WHERE user_id = :userId
            UNION SELECT calendar_date FROM body_battery WHERE user_id = :userId
        )
        SELECT d.calendar_date,
               ds.resting_heart_rate,
               ds.steps,
               ds.stress_avg,
               COALESCE(ds.body_battery_max, bb.highest) AS body_battery_max,
               COALESCE(ds.body_battery_min, bb.lowest)  AS body_battery_min,
               s.score_overall                           AS sleep_score,
               s.sleep_seconds,
               h.last_night_avg                          AS hrv_last_night_avg,
               h.status                                  AS hrv_status
        FROM days d
        LEFT JOIN daily_summary ds ON ds.user_id = :userId AND ds.calendar_date = d.calendar_date
        LEFT JOIN sleep s          ON s.user_id = :userId AND s.calendar_date  = d.calendar_date
        LEFT JOIN hrv h            ON h.user_id = :userId AND h.calendar_date  = d.calendar_date
        LEFT JOIN body_battery bb  ON bb.user_id = :userId AND bb.calendar_date = d.calendar_date
        ORDER BY d.calendar_date DESC
        LIMIT :limit
        """.trimIndent(),
        mapOf("userId" to userId.value, "limit" to limit),
    ) { rs, _ ->
        DailyOverview(
            date = checkNotNull(rs.localDateOrNull("calendar_date")),
            restingHeartRate = rs.intOrNull("resting_heart_rate"),
            steps = rs.intOrNull("steps"),
            stressAvg = rs.intOrNull("stress_avg"),
            bodyBatteryMax = rs.intOrNull("body_battery_max"),
            bodyBatteryMin = rs.intOrNull("body_battery_min"),
            sleepScore = rs.intOrNull("sleep_score"),
            sleepSeconds = rs.intOrNull("sleep_seconds"),
            hrvLastNightAvg = rs.intOrNull("hrv_last_night_avg"),
            hrvStatus = rs.getString("hrv_status"),
        )
    }

    override fun recentActivities(userId: UserId, limit: Int): List<ActivityOverview> = jdbc.query(
        """
        SELECT a.activity_id, a.name, a.type_key, a.start_time_local, a.duration_seconds,
               a.average_heart_rate, a.max_heart_rate, a.training_load, a.file_status,
               (SELECT count(*) FROM activity_heart_rate_sample hr
                WHERE hr.user_id = a.user_id AND hr.activity_id = a.activity_id)
                   AS heart_rate_sample_count
        FROM activity a
        WHERE a.user_id = :userId
        ORDER BY a.start_time DESC NULLS LAST, a.activity_id DESC
        LIMIT :limit
        """.trimIndent(),
        mapOf("userId" to userId.value, "limit" to limit),
    ) { rs, _ ->
        ActivityOverview(
            activityId = rs.getLong("activity_id"),
            name = rs.getString("name"),
            typeKey = rs.getString("type_key"),
            startTimeLocal = rs.localDateTimeOrNull("start_time_local"),
            durationSeconds = rs.doubleOrNull("duration_seconds"),
            averageHeartRate = rs.doubleOrNull("average_heart_rate"),
            maxHeartRate = rs.doubleOrNull("max_heart_rate"),
            trainingLoad = rs.doubleOrNull("training_load"),
            fileStatus = ActivityFileStatus.valueOf(rs.getString("file_status")),
            heartRateSampleCount = rs.getInt("heart_rate_sample_count"),
        )
    }

    override fun activityHeartRate(userId: UserId, activityId: Long): List<HeartRateSample> =
        activityHeartRateSamples(jdbc, userId, activityId)
}
