package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.strength.StrengthActivity
import dev.opencoach.core.strength.StrengthSession
import dev.opencoach.core.strength.StrengthSet
import dev.opencoach.core.strength.StrengthStatus
import dev.opencoach.core.strength.StrengthStep
import dev.opencoach.core.strength.port.StrengthQueries
import dev.opencoach.core.sync.port.StrengthBackfillRepository
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional

/**
 * ADR 0015 section 2 and 3. The FIT bytes stay the raw record in `activity_file`; this stores the parsed steps and sets.
 * Saving is REPLACE per activity in one transaction (`@Transactional` on the write methods); [activities] reads one
 * consistent snapshot (read-only, REPEATABLE READ) so steps, sets and activities cannot disagree.
 */
@Repository
class JdbcStrengthRepository(private val jdbc: NamedParameterJdbcTemplate) : StrengthBackfillRepository, StrengthQueries {

    // The backfill (StrengthBackfillRepository) names `user_id` explicitly in every statement (ADR 0019).
    override fun pendingStrengthIds(userId: UserId, limit: Int): List<Long> = jdbc.queryForList(
        """
        SELECT activity_id FROM activity
        WHERE user_id = :userId AND strength_status = 'PENDING' AND file_status = 'DONE'
          AND EXISTS (SELECT 1 FROM activity_file f WHERE f.user_id = :userId AND f.activity_id = activity.activity_id)
        ORDER BY start_time DESC NULLS LAST, activity_id DESC
        LIMIT :limit
        """.trimIndent(),
        mapOf("userId" to userId.value, "limit" to limit),
        Long::class.javaObjectType,
    ).map { checkNotNull(it) }

    override fun fitBytes(userId: UserId, activityId: Long): ByteArray? = jdbc.query(
        "SELECT fit FROM activity_file WHERE user_id = :userId AND activity_id = :id",
        mapOf("userId" to userId.value, "id" to activityId),
    ) { rs, _ -> rs.getBytes("fit") }.firstOrNull()

    @Transactional
    override fun saveStrength(userId: UserId, activityId: Long, session: StrengthSession) =
        replace(userId, activityId, session, StrengthStatus.DONE)

    @Transactional
    override fun markStrength(userId: UserId, activityId: Long, status: StrengthStatus) {
        require(status == StrengthStatus.NONE || status == StrengthStatus.FAILED) { "markStrength is for NONE and FAILED" }
        replace(userId, activityId, StrengthSession(null, emptyList(), emptyList()), status)
    }

    private fun replace(userId: UserId, activityId: Long, session: StrengthSession, status: StrengthStatus) {
        val id = mapOf("userId" to userId.value, "activityId" to activityId)
        jdbc.update("DELETE FROM strength_workout_step WHERE user_id = :userId AND activity_id = :activityId", id)
        jdbc.update("DELETE FROM strength_set WHERE user_id = :userId AND activity_id = :activityId", id)
        if (session.steps.isNotEmpty()) {
            jdbc.batchUpdate(
                """
                INSERT INTO strength_workout_step
                    (user_id, activity_id, step_index, workout_name, duration_type, target_reps, category, exercise_name, weight_kg, rounds)
                VALUES (:userId, :activityId, :stepIndex, :workoutName, :durationType, :targetReps, :category, :exerciseName, :weightKg, :rounds)
                """.trimIndent(),
                session.steps.map {
                    MapSqlParameterSource()
                        .addValue("userId", userId.value)
                        .addValue("activityId", activityId)
                        .addValue("stepIndex", it.index)
                        .addValue("workoutName", session.workoutName)
                        .addValue("durationType", it.durationType)
                        .addValue("targetReps", it.targetReps)
                        .addValue("category", it.category)
                        .addValue("exerciseName", it.exerciseName)
                        .addValue("weightKg", it.weightKg)
                        .addValue("rounds", it.rounds)
                }.toTypedArray(),
            )
        }
        if (session.sets.isNotEmpty()) {
            jdbc.batchUpdate(
                """
                INSERT INTO strength_set
                    (user_id, activity_id, seq, start_time, category, exercise_name, reps, weight_kg, duration_seconds, step_index)
                VALUES (:userId, :activityId, :seq, :startTime, :category, :exerciseName, :reps, :weightKg, :durationSeconds, :stepIndex)
                """.trimIndent(),
                session.sets.map {
                    MapSqlParameterSource()
                        .addValue("userId", userId.value)
                        .addValue("activityId", activityId)
                        .addValue("seq", it.seq)
                        .addValue("startTime", it.startTime?.toUtc())
                        .addValue("category", it.category)
                        .addValue("exerciseName", it.exerciseName)
                        .addValue("reps", it.reps)
                        .addValue("weightKg", it.weightKg)
                        .addValue("durationSeconds", it.durationSeconds?.toFloat())
                        .addValue("stepIndex", it.stepIndex)
                }.toTypedArray(),
            )
        }
        jdbc.update(
            "UPDATE activity SET strength_status = :status WHERE user_id = :userId AND activity_id = :activityId",
            mapOf("userId" to userId.value, "activityId" to activityId, "status" to status.name),
        )
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun activities(userId: UserId): List<StrengthActivity> {
        val user = mapOf("userId" to userId.value)
        val steps = jdbc.query(
            """
            SELECT s.activity_id, s.step_index, s.workout_name, s.duration_type, s.target_reps, s.category, s.exercise_name,
                   s.weight_kg, s.rounds
            FROM strength_workout_step s JOIN activity a ON a.user_id = s.user_id AND a.activity_id = s.activity_id
            WHERE s.user_id = :userId AND a.strength_status = 'DONE'
            ORDER BY s.activity_id, s.step_index
            """.trimIndent(),
            user,
        ) { rs, _ ->
            Triple(
                rs.getLong("activity_id"),
                rs.getString("workout_name"),
                StrengthStep(
                    rs.getInt("step_index"), rs.getString("duration_type"), rs.intOrNull("target_reps"),
                    rs.getString("category"), rs.getString("exercise_name"), rs.getBigDecimal("weight_kg")?.toDouble(), rs.getInt("rounds"),
                ),
            )
        }.groupBy { it.first }
        val sets = jdbc.query(
            """
            SELECT s.activity_id, s.seq, s.start_time, s.category, s.exercise_name, s.reps, s.weight_kg, s.duration_seconds, s.step_index
            FROM strength_set s JOIN activity a ON a.user_id = s.user_id AND a.activity_id = s.activity_id
            WHERE s.user_id = :userId AND a.strength_status = 'DONE'
            ORDER BY s.activity_id, s.seq
            """.trimIndent(),
            user,
        ) { rs, _ ->
            rs.getLong("activity_id") to StrengthSet(
                rs.getInt("seq"), rs.instantOrNull("start_time"), rs.getString("category"), rs.getString("exercise_name"),
                rs.intOrNull("reps"), rs.getBigDecimal("weight_kg")?.toDouble(), rs.realOrNull("duration_seconds"), rs.intOrNull("step_index"),
            )
        }.groupBy({ it.first }, { it.second })
        return jdbc.query(
            // ADR 0048 R9: rows stored before the rule stay; a session with no set and no categorised step is left out here.
            """
            SELECT a.activity_id, a.start_time_local, a.start_time FROM activity a
            WHERE a.user_id = :userId AND a.strength_status = 'DONE'
              AND (EXISTS (SELECT 1 FROM strength_set s WHERE s.user_id = a.user_id AND s.activity_id = a.activity_id)
                   OR EXISTS (SELECT 1 FROM strength_workout_step w
                              WHERE w.user_id = a.user_id AND w.activity_id = a.activity_id AND w.category IS NOT NULL))
            ORDER BY a.activity_id
            """.trimIndent(),
            user,
        ) { rs, _ ->
            val id = rs.getLong("activity_id")
            StrengthActivity(
                id, rs.localDateTimeOrNull("start_time_local"), rs.instantOrNull("start_time"),
                StrengthSession(
                    workoutName = steps[id]?.firstNotNullOfOrNull { it.second },
                    steps = steps[id].orEmpty().map { it.third },
                    sets = sets[id].orEmpty(),
                ),
            )
        }
    }
}

/** A `real` column as the decimal the float prints as (0.1f is 0.1, not 0.10000000149). */
private fun java.sql.ResultSet.realOrNull(column: String): Double? {
    val value = getFloat(column)
    return if (wasNull()) null else value.toString().toDouble()
}
