package dev.garmincoach.app.persistence

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.body.BodyActivity
import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyLogRow
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.BodySource
import dev.garmincoach.core.port.BodyLogRepository
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.LocalDate

/** ADR 0009 section 2. Local data, not a Garmin record: no `raw`. `created_at` is set once, on the first insert. */
@Repository
class JdbcBodyLogRepository(private val jdbc: JdbcClient) : BodyLogRepository {

    private val partsById = BodyPart.entries.associateBy { it.id }

    private val rowMapper = RowMapper { rs, _ ->
        BodyLogRow(
            date = checkNotNull(rs.localDateOrNull("calendar_date")),
            part = checkNotNull(partsById[rs.getString("part")]) { "Unknown body part in body_log" },
            kind = rs.getString("kind")?.let { BodyKind.valueOf(it) },
            severity = rs.getString("severity")?.let { BodySeverity.valueOf(it) },
            answer = rs.getString("answer")?.let { BodyAnswer.valueOf(it) },
            ratingTagActivityId = rs.longOrNull("rating_tag_activity_id"),
            answerTagActivityId = rs.longOrNull("answer_tag_activity_id"),
            source = BodySource.valueOf(rs.getString("source")),
            createdAt = checkNotNull(rs.instantOrNull("created_at")),
            updatedAt = checkNotNull(rs.instantOrNull("updated_at")),
        )
    }

    private val activityMapper = RowMapper { rs, _ ->
        BodyActivity(
            id = rs.getLong("activity_id"),
            typeKey = checkNotNull(rs.getString("type_key")),
            name = rs.getString("name"),
            startTime = checkNotNull(rs.instantOrNull("start_time")),
            startTimeLocal = checkNotNull(rs.localDateTimeOrNull("start_time_local")),
        )
    }

    override fun all(userId: UserId): List<BodyLogRow> =
        jdbc.sql("SELECT $ROW_COLUMNS FROM body_log WHERE user_id = :userId ORDER BY calendar_date")
            .param("userId", userId.value)
            .query(rowMapper).list()
            .sortedWith(compareBy({ it.date }, { it.part.ordinal }))

    override fun find(userId: UserId, date: LocalDate, part: BodyPart): BodyLogRow? =
        jdbc.sql("SELECT $ROW_COLUMNS FROM body_log WHERE user_id = :userId AND calendar_date = :date AND part = :part")
            .param("userId", userId.value)
            .param("date", date)
            .param("part", part.id)
            .query(rowMapper)
            .list()
            .firstOrNull()

    override fun upsert(userId: UserId, row: BodyLogRow) {
        jdbc.sql(
            """
            INSERT INTO body_log (user_id, calendar_date, part, kind, severity, answer, rating_tag_activity_id,
                                  answer_tag_activity_id, source, created_at, updated_at)
            VALUES (:userId, :date, :part, :kind, :severity, :answer, :ratingTag, :answerTag, :source, :createdAt, :updatedAt)
            ON CONFLICT (user_id, calendar_date, part) DO UPDATE SET
                kind = EXCLUDED.kind, severity = EXCLUDED.severity, answer = EXCLUDED.answer,
                rating_tag_activity_id = EXCLUDED.rating_tag_activity_id,
                answer_tag_activity_id = EXCLUDED.answer_tag_activity_id,
                source = EXCLUDED.source, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("date", row.date)
            .param("part", row.part.id)
            .param("kind", row.kind?.name)
            .param("severity", row.severity?.name)
            .param("answer", row.answer?.name)
            .param("ratingTag", row.ratingTagActivityId)
            .param("answerTag", row.answerTagActivityId)
            .param("source", row.source.name)
            .param("createdAt", row.createdAt.toUtc())
            .param("updatedAt", row.updatedAt.toUtc())
            .update()
    }

    override fun delete(userId: UserId, date: LocalDate, part: BodyPart) {
        jdbc.sql("DELETE FROM body_log WHERE user_id = :userId AND calendar_date = :date AND part = :part")
            .param("userId", userId.value)
            .param("date", date)
            .param("part", part.id)
            .update()
    }

    override fun activitiesByLocalDate(userId: UserId, from: LocalDate, to: LocalDate): List<BodyActivity> =
        jdbc.sql(
            """
            SELECT $ACTIVITY_COLUMNS FROM activity
            WHERE user_id = :userId AND type_key IS NOT NULL AND start_time IS NOT NULL AND start_time_local IS NOT NULL
              AND start_time_local::date BETWEEN :from AND :to
            ORDER BY start_time DESC, activity_id DESC
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("from", from)
            .param("to", to)
            .query(activityMapper)
            .list()

    override fun activity(userId: UserId, id: Long): BodyActivity? =
        jdbc.sql(
            """
            SELECT $ACTIVITY_COLUMNS FROM activity
            WHERE user_id = :userId AND activity_id = :id AND type_key IS NOT NULL AND start_time IS NOT NULL AND start_time_local IS NOT NULL
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("id", id)
            .query(activityMapper)
            .list()
            .firstOrNull()

    private companion object {
        const val ROW_COLUMNS = "calendar_date, part, kind, severity, answer, rating_tag_activity_id, " +
            "answer_tag_activity_id, source, created_at, updated_at"
        const val ACTIVITY_COLUMNS = "activity_id, name, type_key, start_time, start_time_local"
    }
}
