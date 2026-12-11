package dev.garmincoach.app.persistence

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.Evidence
import dev.garmincoach.core.port.FunctionEvidence
import dev.garmincoach.core.port.SyncStateRepository
import dev.garmincoach.core.sync.SyncStream
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.LocalDate

/**
 * The evidence of ADR 0033 section 3.2, derived on every call and never stored. `weight_entry` rows only come from Garmin (manual weigh-ins
 * arrive in their own table with batch O2, `manual_weigh_in`, and never count here), `garmin_food_day` is Garmin's own food log. `known`: positive evidence at once; "none" only when the stream's
 * [dev.garmincoach.core.sync.SyncState] covers the window (`oldestSyncedDate <= windowStart`) or its backfill is complete (`backfillComplete`).
 */
@Repository
class JdbcFunctionEvidence(
    private val jdbc: NamedParameterJdbcTemplate,
    private val syncState: SyncStateRepository,
) : FunctionEvidence {

    override fun foodDays28(userId: UserId, today: LocalDate): Evidence {
        val from = today.minusDays(FOOD_WINDOW_DAYS)
        val days = count(
            "SELECT count(DISTINCT calendar_date) FROM garmin_food_day WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to AND kcal > 0",
            userId, from, today.minusDays(1),
        )
        return Evidence(days, known = days > 0 || covers(userId, SyncStream.FOOD_LOG, from))
    }

    override fun weighIns90(userId: UserId, today: LocalDate): Evidence {
        val from = today.minusDays(WEIGHT_WINDOW_DAYS)
        val days = count(
            "SELECT count(DISTINCT calendar_date) FROM weight_entry WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to",
            userId, from, today,
        )
        return Evidence(days, known = days > 0 || covers(userId, SyncStream.WEIGHT, from))
    }

    private fun count(sql: String, userId: UserId, from: LocalDate, to: LocalDate): Int =
        checkNotNull(jdbc.queryForObject(sql, mapOf("userId" to userId.value, "from" to from, "to" to to), Int::class.java))

    private fun covers(userId: UserId, stream: SyncStream, windowStart: LocalDate): Boolean {
        val state = syncState.find(userId, stream) ?: return false
        return state.backfillComplete || state.oldestSyncedDate?.let { !it.isAfter(windowStart) } == true
    }

    private companion object {
        const val FOOD_WINDOW_DAYS = 28L
        const val WEIGHT_WINDOW_DAYS = 90L
    }
}
