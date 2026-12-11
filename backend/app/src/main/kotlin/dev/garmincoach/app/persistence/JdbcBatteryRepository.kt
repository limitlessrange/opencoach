package dev.garmincoach.app.persistence

import dev.garmincoach.core.energy.BatteryItem
import dev.garmincoach.core.energy.StoredBatteryDay
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.BatteryRepository
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.LocalDate

/**
 * The ONE lock of the Energie writes and the wipe (ADR 0035 section 5, EB3): the person's `energy_settings` row `FOR UPDATE`. A service takes it BEFORE
 * it reads the consent, so a write that queued behind a wipe sees, once the wipe has committed, that the consent row is gone and answers 409. Without a
 * settings row there is nothing to lock (and no consent: the service answers 409 right after).
 */
internal fun lockEnergyWrites(jdbc: NamedParameterJdbcTemplate, userId: UserId) {
    jdbc.query("SELECT user_id FROM energy_settings WHERE user_id = :userId FOR UPDATE", mapOf("userId" to userId.value)) { _, _ -> }
}

/** The day row of [date] with its answers (ADR 0035 section 5.1), or null without a day row. Shared by the writer and `JdbcEnergyQueries`. */
internal fun readBatteryDay(jdbc: NamedParameterJdbcTemplate, userId: UserId, date: LocalDate): StoredBatteryDay? {
    val params = mapOf("userId" to userId.value, "date" to date)
    val day = jdbc.query(
        "SELECT over_limit, updated_at FROM energy_battery_day WHERE user_id = :userId AND calendar_date = :date",
        params,
    ) { rs, _ -> rs.booleanOrNull("over_limit") to checkNotNull(rs.instantOrNull("updated_at")) }.firstOrNull() ?: return null
    val answers = jdbc.query(
        "SELECT item, answer FROM energy_battery_answer WHERE user_id = :userId AND calendar_date = :date ORDER BY item",
        params,
    ) { rs, _ -> BatteryItem.valueOf(rs.getString("item")) to rs.getInt("answer") }.toMap()
    return StoredBatteryDay(day.first, day.second, answers)
}

/**
 * `energy_battery_day` and `energy_battery_answer` of V53 (ADR 0035 section 5.1). Every statement names `user_id` itself (ADR 0019); the answers' foreign key
 * is composite, so an answer cannot hang on another person's day. Writes are idempotent upserts on the natural key. Nothing here logs a value.
 */
@Repository
class JdbcBatteryRepository(private val jdbc: NamedParameterJdbcTemplate) : BatteryRepository {

    /** The same lock as the log writes and the wipe ([lockEnergyWrites]); the service takes it before it checks the consent. */
    override fun lockWrites(userId: UserId) = lockEnergyWrites(jdbc, userId)

    override fun find(userId: UserId, date: LocalDate): StoredBatteryDay? = readBatteryDay(jdbc, userId, date)

    override fun upsertDay(userId: UserId, date: LocalDate, overLimit: Boolean?, at: Instant) {
        jdbc.update(
            """
            INSERT INTO energy_battery_day (user_id, calendar_date, over_limit, created_at, updated_at)
            VALUES (:userId, :date, :overLimit, :at, :at)
            ON CONFLICT (user_id, calendar_date) DO UPDATE SET over_limit = EXCLUDED.over_limit, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf("userId" to userId.value, "date" to date, "overLimit" to overLimit, "at" to at.toUtc()),
        )
    }

    override fun upsertAnswer(userId: UserId, date: LocalDate, item: BatteryItem, answer: Int, at: Instant) {
        jdbc.update(
            """
            INSERT INTO energy_battery_answer (user_id, calendar_date, item, answer, answered_at)
            VALUES (:userId, :date, :item, :answer, :at)
            ON CONFLICT (user_id, calendar_date, item) DO UPDATE SET answer = EXCLUDED.answer, answered_at = EXCLUDED.answered_at
            """.trimIndent(),
            mapOf("userId" to userId.value, "date" to date, "item" to item.name, "answer" to answer, "at" to at.toUtc()),
        )
    }

    override fun deleteAnswer(userId: UserId, date: LocalDate, item: BatteryItem) {
        jdbc.update(
            "DELETE FROM energy_battery_answer WHERE user_id = :userId AND calendar_date = :date AND item = :item",
            mapOf("userId" to userId.value, "date" to date, "item" to item.name),
        )
    }

    override fun deleteDay(userId: UserId, date: LocalDate) {
        jdbc.update("DELETE FROM energy_battery_day WHERE user_id = :userId AND calendar_date = :date", mapOf("userId" to userId.value, "date" to date))
    }
}
