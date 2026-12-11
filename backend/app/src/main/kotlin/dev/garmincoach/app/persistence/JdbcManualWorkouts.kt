package dev.garmincoach.app.persistence

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.port.ManualWorkouts
import dev.garmincoach.core.workout.ManualWorkout
import dev.garmincoach.core.workout.ManualWorkoutDraft
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate

/** `manual_workout` of V47 (ADR 0033 sections 5.5, 8). Every statement names `user_id` itself (ADR 0019); never touches `activity`. */
@Repository
class JdbcManualWorkouts(private val jdbc: NamedParameterJdbcTemplate) : ManualWorkouts {

    override fun insert(userId: UserId, draft: ManualWorkoutDraft, at: Instant): ManualWorkout = checkNotNull(
        jdbc.query(
            """
            INSERT INTO manual_workout (user_id, workout_date, kind, title, minutes, intensity, distance_km, plan_item, created_at, updated_at)
            VALUES (:userId, :date, :kind, :title, :minutes, :intensity, :distanceKm, :planItem, :at, :at)
            RETURNING $COLUMNS
            """.trimIndent(),
            params(userId, draft).addValue("planItem", draft.planItem).addValue("at", at.toUtc()),
        ) { rs, _ -> row(rs) }.firstOrNull(),
    ) { "the insert returned no row" }

    override fun update(userId: UserId, id: Long, draft: ManualWorkoutDraft, at: Instant): ManualWorkout? = jdbc.query(
        """
        UPDATE manual_workout SET workout_date = :date, kind = :kind, title = :title, minutes = :minutes, intensity = :intensity,
               distance_km = :distanceKm, updated_at = :at
        WHERE user_id = :userId AND id = :id
        RETURNING $COLUMNS
        """.trimIndent(),
        params(userId, draft).addValue("id", id).addValue("at", at.toUtc()),
    ) { rs, _ -> row(rs) }.firstOrNull()

    override fun unlink(userId: UserId, id: Long) {
        jdbc.update("UPDATE manual_workout SET plan_item = NULL WHERE user_id = :userId AND id = :id", mapOf("userId" to userId.value, "id" to id))
    }

    override fun delete(userId: UserId, id: Long): ManualWorkout? = jdbc.query(
        "DELETE FROM manual_workout WHERE user_id = :userId AND id = :id RETURNING $COLUMNS",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> row(rs) }.firstOrNull()

    override fun find(userId: UserId, id: Long): ManualWorkout? = jdbc.query(
        "SELECT $COLUMNS FROM manual_workout WHERE user_id = :userId AND id = :id",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> row(rs) }.firstOrNull()

    override fun list(userId: UserId, from: LocalDate, to: LocalDate, limit: Int): List<ManualWorkout> = jdbc.query(
        """
        SELECT $COLUMNS FROM manual_workout
        WHERE user_id = :userId AND workout_date BETWEEN :from AND :to
        ORDER BY workout_date DESC, id DESC LIMIT :limit
        """.trimIndent(),
        mapOf("userId" to userId.value, "from" to from, "to" to to, "limit" to limit),
    ) { rs, _ -> row(rs) }

    private fun params(userId: UserId, d: ManualWorkoutDraft) = MapSqlParameterSource()
        .addValue("userId", userId.value).addValue("date", d.date).addValue("kind", d.kind.name).addValue("title", d.title)
        .addValue("minutes", d.minutes).addValue("intensity", d.intensity.name).addValue("distanceKm", d.distanceKm)

    private fun row(rs: ResultSet) = ManualWorkout(
        id = rs.getLong("id"),
        date = checkNotNull(rs.localDateOrNull("workout_date")),
        kind = PlannedKind.valueOf(rs.getString("kind")),
        title = rs.getString("title"),
        minutes = rs.getInt("minutes"),
        intensity = Intensity.valueOf(rs.getString("intensity")),
        distanceKm = rs.getBigDecimal("distance_km")?.toDouble(),
        planItem = rs.longOrNull("plan_item"),
        createdAt = checkNotNull(rs.instantOrNull("created_at")),
        updatedAt = checkNotNull(rs.instantOrNull("updated_at")),
    )

    private companion object {
        const val COLUMNS = "id, workout_date, kind, title, minutes, intensity, distance_km, plan_item, created_at, updated_at"
    }
}
