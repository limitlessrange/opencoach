package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import dev.opencoach.core.weight.port.WeightSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.LocalDate
import java.time.OffsetDateTime

@Repository
class JdbcWeightQueries(private val jdbc: NamedParameterJdbcTemplate) : WeightQueries {

    // ADR 0036 section 2: body_fat_pct and muscle_mass (grams) come from weight_entry only; a manual weigh-in has neither.
    override fun readings(userId: UserId, from: LocalDate, to: LocalDate): List<WeightReading> = jdbc.query(
        """
        SELECT timestamp_gmt, calendar_date, weight_kg, source, body_fat_pct, muscle_mass, body_water_pct FROM (
            SELECT timestamp_gmt, calendar_date, weight_kg, 'GARMIN' AS source, body_fat_pct, muscle_mass, body_water_pct FROM weight_entry
            WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to
            UNION ALL
            SELECT entered_at, calendar_date, weight_kg, 'MANUAL' AS source, NULL::numeric AS body_fat_pct, NULL::numeric AS muscle_mass,
                NULL::numeric AS body_water_pct FROM manual_weigh_in
            WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to
        ) w
        ORDER BY calendar_date, timestamp_gmt
        """.trimIndent(),
        mapOf("userId" to userId.value, "from" to from, "to" to to),
        ::reading,
    )

    override fun latest(userId: UserId, upTo: LocalDate): WeightReading? = jdbc.query(
        """
        SELECT timestamp_gmt, calendar_date, weight_kg, source, body_fat_pct, muscle_mass, body_water_pct FROM (
            SELECT timestamp_gmt, calendar_date, weight_kg, 'GARMIN' AS source, body_fat_pct, muscle_mass, body_water_pct FROM weight_entry
            WHERE user_id = :userId AND calendar_date <= :upTo
            UNION ALL
            SELECT entered_at, calendar_date, weight_kg, 'MANUAL' AS source, NULL::numeric AS body_fat_pct, NULL::numeric AS muscle_mass,
                NULL::numeric AS body_water_pct FROM manual_weigh_in
            WHERE user_id = :userId AND calendar_date <= :upTo
        ) w
        ORDER BY calendar_date DESC, (source = 'GARMIN') DESC, timestamp_gmt DESC
        LIMIT 1
        """.trimIndent(),
        mapOf("userId" to userId.value, "upTo" to upTo),
        ::reading,
    ).firstOrNull()

    @Suppress("UnusedParameter")
    private fun reading(rs: java.sql.ResultSet, rowNum: Int) = WeightReading(
        timestamp = checkNotNull(rs.getObject("timestamp_gmt", OffsetDateTime::class.java)).toInstant(),
        date = checkNotNull(rs.localDateOrNull("calendar_date")),
        weightKg = checkNotNull(rs.getBigDecimal("weight_kg")).toDouble(),
        source = WeightSource.valueOf(checkNotNull(rs.getString("source"))),
        fatPct = rs.getBigDecimal("body_fat_pct")?.toDouble(),
        muscleGrams = rs.getBigDecimal("muscle_mass")?.toDouble(),
        waterPct = rs.getBigDecimal("body_water_pct")?.toDouble(),
    )

    override fun garminGoalGrams(userId: UserId): Double? = jdbc.query(
        "SELECT goal_grams FROM weight_goal WHERE user_id = :userId",
        mapOf("userId" to userId.value),
    ) { rs, _ -> rs.getBigDecimal("goal_grams")?.toDouble() }.firstOrNull()
}
