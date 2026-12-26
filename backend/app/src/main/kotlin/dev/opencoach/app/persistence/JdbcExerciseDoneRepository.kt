package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.bodycoach.port.ExerciseDone
import dev.opencoach.core.bodycoach.port.ExerciseDoneRepository
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.LocalDate

/** ADR 0016 section 3: today's done marks. Local data, not a Garmin record: no `raw`. Timestamps are passed in. */
@Repository
class JdbcExerciseDoneRepository(private val jdbc: JdbcClient) : ExerciseDoneRepository {

    private val mapper = RowMapper { rs, _ ->
        ExerciseDone(
            date = checkNotNull(rs.localDateOrNull("calendar_date")),
            exerciseId = rs.getString("exercise_id"),
            part = rs.getString("part"),
            createdJournal = rs.getBoolean("created_journal"),
            createdAt = checkNotNull(rs.instantOrNull("created_at")),
        )
    }

    override fun on(userId: UserId, date: LocalDate): List<ExerciseDone> =
        jdbc.sql("SELECT $COLUMNS FROM exercise_done WHERE user_id = :userId AND calendar_date = :date ORDER BY created_at, exercise_id, part")
            .param("userId", userId.value)
            .param("date", date)
            .query(mapper)
            .list()

    override fun find(userId: UserId, date: LocalDate, exerciseId: String, part: String): ExerciseDone? =
        jdbc.sql("SELECT $COLUMNS FROM exercise_done WHERE user_id = :userId AND calendar_date = :date AND exercise_id = :exercise AND part = :part")
            .param("userId", userId.value)
            .param("date", date)
            .param("exercise", exerciseId)
            .param("part", part)
            .query(mapper)
            .list()
            .firstOrNull()

    override fun upsert(userId: UserId, done: ExerciseDone) {
        jdbc.sql(
            """
            INSERT INTO exercise_done (user_id, calendar_date, exercise_id, part, created_journal, created_at)
            VALUES (:userId, :date, :exercise, :part, :createdJournal, :createdAt)
            ON CONFLICT (user_id, calendar_date, exercise_id, part) DO UPDATE SET
                created_journal = EXCLUDED.created_journal, created_at = EXCLUDED.created_at
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("date", done.date)
            .param("exercise", done.exerciseId)
            .param("part", done.part)
            .param("createdJournal", done.createdJournal)
            .param("createdAt", done.createdAt.toUtc())
            .update()
    }

    override fun delete(userId: UserId, date: LocalDate, exerciseId: String, part: String): Boolean =
        jdbc.sql("DELETE FROM exercise_done WHERE user_id = :userId AND calendar_date = :date AND exercise_id = :exercise AND part = :part")
            .param("userId", userId.value)
            .param("date", date)
            .param("exercise", exerciseId)
            .param("part", part)
            .update() > 0

    private companion object {
        const val COLUMNS = "calendar_date, exercise_id, part, created_journal, created_at"
    }
}
