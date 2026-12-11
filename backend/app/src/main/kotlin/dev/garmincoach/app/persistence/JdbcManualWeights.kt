package dev.garmincoach.app.persistence

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.ManualWeights
import dev.garmincoach.core.weight.ManualWeighIn
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** V47 `manual_weigh_in` (ADR 0033 section 5.3): plain SQL, every statement names the user. Never touches `weight_entry`. */
@Repository
class JdbcManualWeights(private val jdbc: NamedParameterJdbcTemplate) : ManualWeights {

    override fun upsert(userId: UserId, weigh: ManualWeighIn) {
        jdbc.update(
            """
            INSERT INTO manual_weigh_in (user_id, calendar_date, weight_kg, entered_at)
            VALUES (:userId, :date, :kg, :enteredAt)
            ON CONFLICT (user_id, calendar_date) DO UPDATE SET weight_kg = EXCLUDED.weight_kg, entered_at = EXCLUDED.entered_at
            """.trimIndent(),
            mapOf("userId" to userId.value, "date" to weigh.date, "kg" to weigh.weightKg.toBigDecimalOneDecimal(), "enteredAt" to OffsetDateTime.ofInstant(weigh.enteredAt, ZoneOffset.UTC)),
        )
    }

    override fun delete(userId: UserId, date: LocalDate) {
        jdbc.update("DELETE FROM manual_weigh_in WHERE user_id = :userId AND calendar_date = :date", mapOf("userId" to userId.value, "date" to date))
    }

    override fun readings(userId: UserId, from: LocalDate, to: LocalDate): List<ManualWeighIn> = jdbc.query(
        "SELECT calendar_date, weight_kg, entered_at FROM manual_weigh_in WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to ORDER BY calendar_date",
        mapOf("userId" to userId.value, "from" to from, "to" to to),
        ::row,
    )

    override fun latest(userId: UserId, upTo: LocalDate): ManualWeighIn? = jdbc.query(
        "SELECT calendar_date, weight_kg, entered_at FROM manual_weigh_in WHERE user_id = :userId AND calendar_date <= :upTo ORDER BY calendar_date DESC LIMIT 1",
        mapOf("userId" to userId.value, "upTo" to upTo),
        ::row,
    ).firstOrNull()

    @Suppress("UnusedParameter")
    private fun row(rs: ResultSet, rowNum: Int) = ManualWeighIn(
        date = checkNotNull(rs.localDateOrNull("calendar_date")),
        weightKg = checkNotNull(rs.getBigDecimal("weight_kg")).toDouble(),
        enteredAt = checkNotNull(rs.getObject("entered_at", OffsetDateTime::class.java)).toInstant(),
    )

    private fun Double.toBigDecimalOneDecimal() = java.math.BigDecimal.valueOf(this).setScale(1, java.math.RoundingMode.HALF_UP)
}
