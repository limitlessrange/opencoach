package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.insights.port.InsightSession
import dev.opencoach.core.insights.port.InsightsQueries
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

/**
 * Plain-SQL read adapter for the effect cards (ADR 0008 section 1, I9): ONE query for all sessions. The last heart-rate
 * sample is only looked up for rows without a duration (the CASE guards the scalar subquery), never one query per row.
 */
@Repository
class JdbcInsightsQueries(private val jdbc: JdbcClient) : InsightsQueries {

    override fun sessions(userId: UserId): List<InsightSession> = jdbc.sql(
        """
        SELECT a.activity_id, a.type_key, a.start_time, a.start_time_local, a.duration_seconds,
               CASE WHEN a.duration_seconds IS NULL
                    THEN (SELECT max(h.ts) FROM activity_heart_rate_sample h
                          WHERE h.user_id = a.user_id AND h.activity_id = a.activity_id)
               END AS last_heart_rate
        FROM activity a
        WHERE a.user_id = :userId AND a.start_time IS NOT NULL
        ORDER BY a.start_time, a.activity_id
        """.trimIndent(),
    ).param("userId", userId.value).query { rs, _ ->
        InsightSession(
            id = rs.getLong("activity_id"),
            typeKey = rs.getString("type_key"),
            startTime = checkNotNull(rs.instantOrNull("start_time")) { "start_time filtered non-null" },
            startTimeLocal = rs.localDateTimeOrNull("start_time_local"),
            durationSeconds = rs.doubleOrNull("duration_seconds"),
            lastHeartRate = rs.instantOrNull("last_heart_rate"),
        )
    }.list()
}
