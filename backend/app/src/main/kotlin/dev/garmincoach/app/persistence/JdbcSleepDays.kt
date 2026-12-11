package dev.garmincoach.app.persistence

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.SleepDays
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.LocalDate

/** Read-only count behind `backfill.daysWithData` (ADR 0033 section 4). The statement names the user itself (ADR 0019). */
@Repository
class JdbcSleepDays(private val jdbc: NamedParameterJdbcTemplate) : SleepDays {
    override fun daysWithData(userId: UserId, from: LocalDate, to: LocalDate): Int = checkNotNull(
        jdbc.queryForObject(
            "SELECT count(DISTINCT calendar_date) FROM sleep WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to",
            mapOf("userId" to userId.value, "from" to from, "to" to to),
            Int::class.java,
        ),
    )
}
