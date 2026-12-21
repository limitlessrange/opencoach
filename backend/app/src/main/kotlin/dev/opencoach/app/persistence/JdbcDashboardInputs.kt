package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.DayInputs
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.model.DateRange
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.LocalDate

/** Plain-SQL read adapter for the daily dashboard (ADR 0004 section 3). No arithmetic: core does that. */
@Repository
class JdbcDashboardInputs(private val jdbc: NamedParameterJdbcTemplate) : DashboardInputs {

    override fun days(userId: UserId, range: DateRange): List<DayInputs> = jdbc.query(
        """
        WITH days AS (
            SELECT calendar_date FROM daily_summary WHERE user_id = :userId
            UNION SELECT calendar_date FROM sleep WHERE user_id = :userId
            UNION SELECT calendar_date FROM hrv WHERE user_id = :userId
            UNION SELECT calendar_date FROM body_battery WHERE user_id = :userId
        )
        SELECT d.calendar_date,
               s.score_overall, s.sleep_seconds, s.score_qualifier,
               s.deep_sleep_seconds, s.light_sleep_seconds, s.rem_sleep_seconds, s.awake_sleep_seconds,
               s.sleep_need_minutes, s.sleep_need_baseline_minutes, s.sleep_end,
               s.raw ->> 'sleepScoreFeedback' AS sleep_score_feedback, s.raw ->> 'sleepScoreInsight' AS sleep_score_insight,
               h.last_night_avg, h.weekly_avg, h.status,
               h.baseline_low_upper, h.baseline_balanced_low, h.baseline_balanced_upper,
               ds.resting_heart_rate,
               bb.charged, bb.drained, bb.highest, bb.lowest,
               ds.stress_avg, ds.stress_max,
               ds.stress_rest_seconds, ds.stress_low_seconds, ds.stress_medium_seconds, ds.stress_high_seconds,
               ds.steps, ds.step_goal,
               ds.intensity_minutes_moderate, ds.intensity_minutes_vigorous, ds.intensity_minutes_goal
        FROM days d
        LEFT JOIN daily_summary ds ON ds.user_id = :userId AND ds.calendar_date = d.calendar_date
        LEFT JOIN sleep s          ON s.user_id = :userId AND s.calendar_date  = d.calendar_date
        LEFT JOIN hrv h            ON h.user_id = :userId AND h.calendar_date  = d.calendar_date
        LEFT JOIN body_battery bb  ON bb.user_id = :userId AND bb.calendar_date = d.calendar_date
        WHERE d.calendar_date BETWEEN :start AND :end
        ORDER BY d.calendar_date
        """.trimIndent(),
        mapOf("userId" to userId.value, "start" to range.start, "end" to range.end),
    ) { rs, _ ->
        DayInputs(
            date = checkNotNull(rs.localDateOrNull("calendar_date")),
            sleepScore = rs.intOrNull("score_overall"),
            sleepSeconds = rs.intOrNull("sleep_seconds"),
            sleepQualifier = rs.getString("score_qualifier"),
            deepSleepSeconds = rs.intOrNull("deep_sleep_seconds"),
            lightSleepSeconds = rs.intOrNull("light_sleep_seconds"),
            remSleepSeconds = rs.intOrNull("rem_sleep_seconds"),
            awakeSleepSeconds = rs.intOrNull("awake_sleep_seconds"),
            sleepNeedMinutes = rs.intOrNull("sleep_need_minutes"),
            sleepNeedBaselineMinutes = rs.intOrNull("sleep_need_baseline_minutes"),
            sleepEnd = rs.instantOrNull("sleep_end"),
            hrvLastNight = rs.intOrNull("last_night_avg"),
            hrvWeeklyAvg = rs.intOrNull("weekly_avg"),
            hrvStatus = rs.getString("status"),
            hrvLowUpper = rs.intOrNull("baseline_low_upper"),
            hrvBalancedLow = rs.intOrNull("baseline_balanced_low"),
            hrvBalancedUpper = rs.intOrNull("baseline_balanced_upper"),
            restingHeartRate = rs.intOrNull("resting_heart_rate"),
            bodyBatteryCharged = rs.intOrNull("charged"),
            bodyBatteryDrained = rs.intOrNull("drained"),
            bodyBatteryHighest = rs.intOrNull("highest"),
            bodyBatteryLowest = rs.intOrNull("lowest"),
            stressAvg = rs.intOrNull("stress_avg"),
            stressMax = rs.intOrNull("stress_max"),
            stressRestSeconds = rs.intOrNull("stress_rest_seconds"),
            stressLowSeconds = rs.intOrNull("stress_low_seconds"),
            stressMediumSeconds = rs.intOrNull("stress_medium_seconds"),
            stressHighSeconds = rs.intOrNull("stress_high_seconds"),
            steps = rs.intOrNull("steps"),
            stepGoal = rs.intOrNull("step_goal"),
            intensityMinutesModerate = rs.intOrNull("intensity_minutes_moderate"),
            intensityMinutesVigorous = rs.intOrNull("intensity_minutes_vigorous"),
            intensityMinutesGoal = rs.intOrNull("intensity_minutes_goal"),
            sleepScoreFeedback = rs.getString("sleep_score_feedback"),
            sleepScoreInsight = rs.getString("sleep_score_insight"),
        )
    }

    /**
     * One query for all windows. Each window is joined per calendar date, so the primary key (user, date, time) finds its
     * samples: a filter on the time alone reads everything the user has. The dates have a one-day margin on each side
     * because `calendar_date` is local to the sync zone. DISTINCT: two windows may overlap.
     */
    override fun bodyBatterySamples(userId: UserId, windows: List<ClosedRange<Instant>>): List<BodyBatterySample> {
        val perDate = windows.flatMap { window ->
            val first = window.start.toUtc().toLocalDate().minusDays(1)
            val last = window.endInclusive.toUtc().toLocalDate().plusDays(1)
            DateRange(first, last).dates().map { it to window }
        }
        return jdbc.query(
            """
            SELECT DISTINCT s.ts, s.calendar_date, s.level
            FROM unnest(CAST(:dates AS date[]), CAST(:from AS timestamptz[]), CAST(:to AS timestamptz[])) AS w(calendar_date, from_ts, to_ts)
            JOIN body_battery_sample s
              ON s.user_id = :userId AND s.calendar_date = w.calendar_date AND s.ts BETWEEN w.from_ts AND w.to_ts
            ORDER BY s.ts, s.calendar_date
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("dates", perDate.map { (date, _) -> date.toString() }.toTypedArray())
                .addValue("from", perDate.map { (_, window) -> window.start.toString() }.toTypedArray())
                .addValue("to", perDate.map { (_, window) -> window.endInclusive.toString() }.toTypedArray()),
        ) { rs, _ ->
            BodyBatterySample(timestamp = checkNotNull(rs.instantOrNull("ts")), level = rs.getInt("level"))
        }
    }

    override fun dailyTrainingLoad(userId: UserId, range: DateRange): Map<LocalDate, Double> = jdbc.query(
        """
        SELECT start_time_local::date AS day, sum(training_load) AS load
        FROM activity
        WHERE user_id = :userId AND training_load IS NOT NULL AND start_time_local::date BETWEEN :start AND :end
        GROUP BY 1
        """.trimIndent(),
        mapOf("userId" to userId.value, "start" to range.start, "end" to range.end),
    ) { rs, _ -> checkNotNull(rs.localDateOrNull("day")) to rs.getDouble("load") }.toMap()

    override fun firstStoredDay(userId: UserId): LocalDate? = jdbc.query(
        """
        SELECT min(calendar_date) AS first_day FROM (
            SELECT calendar_date FROM daily_summary WHERE user_id = :userId
            UNION ALL SELECT calendar_date FROM sleep WHERE user_id = :userId
            UNION ALL SELECT calendar_date FROM hrv WHERE user_id = :userId
            UNION ALL SELECT calendar_date FROM body_battery WHERE user_id = :userId
        ) all_days
        """.trimIndent(),
        mapOf("userId" to userId.value),
    ) { rs, _ -> rs.localDateOrNull("first_day") }.firstOrNull()

    override fun lastSyncedAt(userId: UserId): Instant? = jdbc.query(
        "SELECT max(finished_at) AS last_synced FROM sync_run WHERE user_id = :userId AND status IN ('SUCCEEDED', 'PARTIAL')",
        mapOf("userId" to userId.value),
    ) { rs, _ -> rs.instantOrNull("last_synced") }.firstOrNull()
}
