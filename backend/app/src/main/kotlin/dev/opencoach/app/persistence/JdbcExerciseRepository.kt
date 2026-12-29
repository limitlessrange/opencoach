package dev.opencoach.app.persistence

import dev.opencoach.core.energy.Battery
import dev.opencoach.core.energy.ExerciseAndSwitch
import dev.opencoach.core.energy.ExerciseState
import dev.opencoach.core.energy.StoredExercise
import dev.opencoach.core.energy.port.ExerciseRepository
import dev.opencoach.core.model.UserId
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.LocalDate

/**
 * `energy_exercise` of V75 (ADR 0035 section 12.8): one row per person, the last offer; the new one writes over the old one. Every statement names `user_id`
 * itself (ADR 0019). Health data: nothing here logs a value (section 12.9).
 */
@Repository
class JdbcExerciseRepository(private val jdbc: NamedParameterJdbcTemplate) : ExerciseRepository {

    override fun find(userId: UserId): StoredExercise? = jdbc.query(
        "SELECT offered_on, part, number, state FROM energy_exercise WHERE user_id = :userId",
        mapOf("userId" to userId.value),
    ) { rs, _ ->
        StoredExercise(
            offeredOn = rs.getObject("offered_on", LocalDate::class.java),
            part = Battery.valueOf(rs.getString("part")),
            number = rs.getInt("number"),
            state = ExerciseState.valueOf(rs.getString("state")),
        )
    }.firstOrNull()

    /** One statement: the row and the person's switch (a missing settings row counts as on, as the column default does). */
    override fun findWithSwitch(userId: UserId): ExerciseAndSwitch? = jdbc.query(
        """
        SELECT e.offered_on, e.part, e.number, e.state, s.exercises
        FROM energy_exercise e LEFT JOIN energy_settings s ON s.user_id = e.user_id
        WHERE e.user_id = :userId
        """.trimIndent(),
        mapOf("userId" to userId.value),
    ) { rs, _ ->
        ExerciseAndSwitch(
            row = StoredExercise(
                offeredOn = rs.getObject("offered_on", LocalDate::class.java),
                part = Battery.valueOf(rs.getString("part")),
                number = rs.getInt("number"),
                state = ExerciseState.valueOf(rs.getString("state")),
            ),
            switchOn = rs.getObject("exercises") as Boolean? ?: true,
        )
    }.firstOrNull()

    override fun save(userId: UserId, row: StoredExercise, at: Instant) {
        jdbc.update(
            """
            INSERT INTO energy_exercise (user_id, offered_on, part, number, state, updated_at)
            VALUES (:userId, :offeredOn, :part, :number, :state, :at)
            ON CONFLICT (user_id) DO UPDATE SET offered_on = EXCLUDED.offered_on, part = EXCLUDED.part, number = EXCLUDED.number,
                state = EXCLUDED.state, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf("userId" to userId.value, "offeredOn" to row.offeredOn, "part" to row.part.name, "number" to row.number, "state" to row.state.name, "at" to at.toUtc()),
        )
    }
}
