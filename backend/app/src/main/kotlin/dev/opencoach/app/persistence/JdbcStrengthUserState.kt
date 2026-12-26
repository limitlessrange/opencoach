package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.strength.port.StrengthAdviceStateRepository
import dev.opencoach.core.strength.port.StrengthPinRepository
import dev.opencoach.core.strength.port.StrengthSettingsRepository
import dev.opencoach.core.strength.AdviceDecision
import dev.opencoach.core.strength.ExerciseSettingValues
import dev.opencoach.core.strength.Pin
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

/** ADR 0015 section 2: the user's own rep range per exercise. Local data, not a Garmin record: no `raw`. */
@Repository
class JdbcStrengthSettingsRepository(private val jdbc: JdbcClient) : StrengthSettingsRepository {

    override fun all(userId: UserId): Map<String, ExerciseSettingValues> =
        jdbc.sql("SELECT exercise_key, rep_low, rep_high, sets, step_kg FROM strength_exercise_setting WHERE user_id = :userId")
            .param("userId", userId.value)
            .query { rs, _ ->
                rs.getString("exercise_key") to
                    ExerciseSettingValues(rs.getInt("rep_low"), rs.getInt("rep_high"), rs.getInt("sets"), rs.getDouble("step_kg"))
            }
            .list()
            .toMap()

    override fun save(userId: UserId, exerciseKey: String, values: ExerciseSettingValues, at: Instant) {
        jdbc.sql(
            """
            INSERT INTO strength_exercise_setting (user_id, exercise_key, rep_low, rep_high, sets, step_kg, updated_at)
            VALUES (:userId, :key, :repLow, :repHigh, :sets, :stepKg, :at)
            ON CONFLICT (user_id, exercise_key) DO UPDATE SET
                rep_low = EXCLUDED.rep_low, rep_high = EXCLUDED.rep_high, sets = EXCLUDED.sets,
                step_kg = EXCLUDED.step_kg, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("key", exerciseKey)
            .param("repLow", values.repLow)
            .param("repHigh", values.repHigh)
            .param("sets", values.sets)
            .param("stepKg", values.stepKg)
            .param("at", at.toUtc())
            .update()
    }

    override fun delete(userId: UserId, exerciseKey: String) {
        jdbc.sql("DELETE FROM strength_exercise_setting WHERE user_id = :userId AND exercise_key = :key")
            .param("userId", userId.value)
            .param("key", exerciseKey)
            .update()
    }
}

/** ADR 0015 section 2: DONE / DISMISSED per advice id; the latest decision replaces the earlier one. */
@Repository
class JdbcStrengthAdviceStateRepository(private val jdbc: JdbcClient) : StrengthAdviceStateRepository {

    override fun all(userId: UserId): Map<String, AdviceDecision> =
        jdbc.sql("SELECT advice_id, state FROM strength_advice_state WHERE user_id = :userId")
            .param("userId", userId.value)
            .query { rs, _ -> rs.getString("advice_id") to AdviceDecision.valueOf(rs.getString("state")) }
            .list()
            .toMap()

    override fun save(userId: UserId, adviceId: String, decision: AdviceDecision, at: Instant) {
        jdbc.sql(
            """
            INSERT INTO strength_advice_state (user_id, advice_id, state, decided_at) VALUES (:userId, :id, :state, :at)
            ON CONFLICT (user_id, advice_id) DO UPDATE SET state = EXCLUDED.state, decided_at = EXCLUDED.decided_at
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("id", adviceId)
            .param("state", decision.name)
            .param("at", at.toUtc())
            .update()
    }

    override fun delete(userId: UserId, adviceId: String) {
        jdbc.sql("DELETE FROM strength_advice_state WHERE user_id = :userId AND advice_id = :id")
            .param("userId", userId.value)
            .param("id", adviceId)
            .update()
    }
}

/** ADR 0015 K15: the pinned exercises, `user_id` in every statement (ADR 0019). The order of [pins] is `pinned_at`, then the key. */
@Repository
class JdbcStrengthPinRepository(private val jdbc: JdbcClient) : StrengthPinRepository {

    override fun pins(userId: UserId): List<Pin> =
        jdbc.sql("SELECT exercise_key, pinned_at FROM strength_pin WHERE user_id = :userId ORDER BY pinned_at, exercise_key")
            .param("userId", userId.value)
            .query { rs, _ -> Pin(rs.getString("exercise_key"), checkNotNull(rs.instantOrNull("pinned_at"))) }
            .list()

    override fun pin(userId: UserId, exerciseKey: String, at: Instant) {
        jdbc.sql("INSERT INTO strength_pin (user_id, exercise_key, pinned_at) VALUES (:userId, :key, :at) ON CONFLICT (user_id, exercise_key) DO NOTHING")
            .param("userId", userId.value)
            .param("key", exerciseKey)
            .param("at", at.toUtc())
            .update()
    }

    override fun unpin(userId: UserId, exerciseKey: String) {
        jdbc.sql("DELETE FROM strength_pin WHERE user_id = :userId AND exercise_key = :key")
            .param("userId", userId.value)
            .param("key", exerciseKey)
            .update()
    }

    override fun count(userId: UserId): Int =
        jdbc.sql("SELECT count(*) FROM strength_pin WHERE user_id = :userId").param("userId", userId.value).query(Int::class.java).single()
}
