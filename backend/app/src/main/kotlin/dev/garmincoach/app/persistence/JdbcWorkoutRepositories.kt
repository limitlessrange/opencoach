package dev.garmincoach.app.persistence

import dev.garmincoach.core.builder.Focus
import dev.garmincoach.core.builder.FocusStatus
import dev.garmincoach.core.builder.Workout
import dev.garmincoach.core.builder.WorkoutJson
import dev.garmincoach.core.builder.WorkoutKind
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.FocusRepository
import dev.garmincoach.core.port.WorkoutRepository
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant

/**
 * `workout_template` of V28 (ADR 0026 section 2). Every statement names `user_id` itself (ADR 0019). Steps are stored as one
 * JSON array in the form of [WorkoutJson]; the limits are core's. Deleting a workout clears `planned_workout.workout_id` and
 * nothing else by the foreign key of V28.
 */
@Repository
class JdbcWorkoutRepository(private val jdbc: NamedParameterJdbcTemplate) : WorkoutRepository {

    override fun list(userId: UserId): List<Workout> = jdbc.query(
        "$SELECT WHERE user_id = :userId ORDER BY created_at DESC, id DESC",
        mapOf("userId" to userId.value),
    ) { rs, _ -> workout(rs) }

    override fun find(userId: UserId, id: Long): Workout? = jdbc.query(
        "$SELECT WHERE user_id = :userId AND id = :id",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> workout(rs) }.firstOrNull()

    override fun lock(userId: UserId, id: Long): Workout? = jdbc.query(
        "$SELECT WHERE user_id = :userId AND id = :id FOR UPDATE",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> workout(rs) }.firstOrNull()

    override fun insert(userId: UserId, workout: Workout): Workout {
        val id = checkNotNull(
            jdbc.queryForObject(
                """
                INSERT INTO workout_template (user_id, name, kind, minutes, focus_id, steps, created_at, updated_at)
                VALUES (:userId, :name, :kind, :minutes, :focusId, CAST(:steps AS jsonb), :createdAt, :updatedAt)
                RETURNING id
                """.trimIndent(),
                params(userId, workout),
                Long::class.java,
            ),
        )
        return workout.copy(id = id)
    }

    override fun update(userId: UserId, workout: Workout): Boolean = jdbc.update(
        """
        UPDATE workout_template SET name = :name, kind = :kind, minutes = :minutes, focus_id = :focusId, steps = CAST(:steps AS jsonb), updated_at = :updatedAt
        WHERE user_id = :userId AND id = :id
        """.trimIndent(),
        params(userId, workout) + ("id" to workout.id),
    ) > 0

    override fun delete(userId: UserId, id: Long): Boolean =
        jdbc.update("DELETE FROM workout_template WHERE user_id = :userId AND id = :id", mapOf("userId" to userId.value, "id" to id)) > 0

    private fun params(userId: UserId, w: Workout): Map<String, Any?> = mapOf(
        "userId" to userId.value, "name" to w.name, "kind" to w.kind.name, "minutes" to w.minutes, "focusId" to w.focusId,
        "steps" to WorkoutJson.toJson(w.steps), "createdAt" to w.createdAt.toUtc(), "updatedAt" to w.updatedAt.toUtc(),
    )

    private fun workout(rs: ResultSet) = Workout(
        id = rs.getLong("id"),
        name = rs.getString("name"),
        kind = WorkoutKind.valueOf(rs.getString("kind")),
        minutes = rs.getInt("minutes"),
        focusId = rs.longOrNull("focus_id"),
        steps = WorkoutJson.stepsFromJson(rs.getString("steps")),
        createdAt = checkNotNull(rs.instantOrNull("created_at")),
        updatedAt = checkNotNull(rs.instantOrNull("updated_at")),
    )

    private companion object {
        const val SELECT = "SELECT id, name, kind, minutes, focus_id, CAST(steps AS text) AS steps, created_at, updated_at FROM workout_template"
    }
}

/** `coach_focus` of V28 (ADR 0026 section 3). Every statement names `user_id` itself (ADR 0019). */
@Repository
class JdbcFocusRepository(private val jdbc: NamedParameterJdbcTemplate) : FocusRepository {

    override fun list(userId: UserId): List<Focus> = jdbc.query(
        "$SELECT WHERE user_id = :userId ORDER BY (status = 'ACTIVE') DESC, CASE WHEN status = 'ACTIVE' THEN review_on END ASC, closed_at DESC NULLS LAST, id DESC",
        mapOf("userId" to userId.value),
    ) { rs, _ -> focus(rs) }

    override fun find(userId: UserId, id: Long): Focus? = jdbc.query(
        "$SELECT WHERE user_id = :userId AND id = :id",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> focus(rs) }.firstOrNull()

    override fun insert(userId: UserId, focus: Focus, actionId: Long?): Focus {
        val id = checkNotNull(
            jdbc.queryForObject(
                """
                INSERT INTO coach_focus (user_id, topic, conclusion, status, review_on, created_at, action_id)
                VALUES (:userId, :topic, :conclusion, 'ACTIVE', :reviewOn, :createdAt, :actionId)
                RETURNING id
                """.trimIndent(),
                mapOf(
                    "userId" to userId.value, "topic" to focus.topic, "conclusion" to focus.conclusion, "reviewOn" to focus.reviewOn,
                    "createdAt" to focus.createdAt.toUtc(), "actionId" to actionId,
                ),
                Long::class.java,
            ),
        )
        return focus.copy(id = id, status = FocusStatus.ACTIVE)
    }

    override fun byAction(userId: UserId, actionId: Long): Focus? = jdbc.query(
        "$SELECT WHERE user_id = :userId AND action_id = :actionId ORDER BY id DESC LIMIT 1",
        mapOf("userId" to userId.value, "actionId" to actionId),
    ) { rs, _ -> focus(rs) }.firstOrNull()

    override fun close(userId: UserId, id: Long, outcome: String?, now: Instant): Focus? {
        val closed = jdbc.update(
            "UPDATE coach_focus SET status = 'CLOSED', closed_at = :now, outcome = :outcome WHERE user_id = :userId AND id = :id AND status = 'ACTIVE'",
            mapOf("userId" to userId.value, "id" to id, "now" to now.toUtc(), "outcome" to outcome),
        )
        return if (closed == 0) null else find(userId, id)
    }

    private fun focus(rs: ResultSet) = Focus(
        id = rs.getLong("id"),
        topic = rs.getString("topic"),
        conclusion = rs.getString("conclusion"),
        status = FocusStatus.valueOf(rs.getString("status")),
        reviewOn = checkNotNull(rs.localDateOrNull("review_on")),
        createdAt = checkNotNull(rs.instantOrNull("created_at")),
        closedAt = rs.instantOrNull("closed_at"),
        outcome = rs.getString("outcome"),
    )

    private companion object {
        const val SELECT = "SELECT id, topic, conclusion, status, review_on, created_at, closed_at, outcome FROM coach_focus"
    }
}
