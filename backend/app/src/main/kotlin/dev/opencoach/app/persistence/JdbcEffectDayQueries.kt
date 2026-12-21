package dev.opencoach.app.persistence

import dev.opencoach.core.insights.port.EffectDay
import dev.opencoach.core.insights.port.EffectDayQueries
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository

/**
 * Plain-SQL read adapter for the effect cards (ADR 0008 I9). One statement, only the columns the cards use, never
 * `raw`. Each table is cut down to the user and the range first, then the three are joined on the date.
 */
@Repository
class JdbcEffectDayQueries(private val jdbc: NamedParameterJdbcTemplate) : EffectDayQueries {

    override fun days(userId: UserId, range: DateRange): List<EffectDay> = jdbc.query(
        """
        SELECT calendar_date, h.last_night_avg, ds.resting_heart_rate, s.score_overall, s.sleep_seconds, s.sleep_end, ds.stress_avg
        FROM (SELECT calendar_date, resting_heart_rate, stress_avg
              FROM daily_summary
              WHERE user_id = :userId AND calendar_date BETWEEN :start AND :end) ds
        FULL JOIN (SELECT calendar_date, score_overall, sleep_seconds, sleep_end
                   FROM sleep
                   WHERE user_id = :userId AND calendar_date BETWEEN :start AND :end) s USING (calendar_date)
        FULL JOIN (SELECT calendar_date, last_night_avg
                   FROM hrv
                   WHERE user_id = :userId AND calendar_date BETWEEN :start AND :end) h USING (calendar_date)
        ORDER BY calendar_date
        """.trimIndent(),
        mapOf("userId" to userId.value, "start" to range.start, "end" to range.end),
    ) { rs, _ ->
        EffectDay(
            date = checkNotNull(rs.localDateOrNull("calendar_date")),
            hrvLastNight = rs.intOrNull("last_night_avg"),
            restingHeartRate = rs.intOrNull("resting_heart_rate"),
            sleepScore = rs.intOrNull("score_overall"),
            sleepSeconds = rs.intOrNull("sleep_seconds"),
            sleepEnd = rs.instantOrNull("sleep_end"),
            stressAvg = rs.intOrNull("stress_avg"),
        )
    }
}
