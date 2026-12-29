package dev.opencoach.app.persistence

import dev.opencoach.core.energy.AnsweredQuestion
import dev.opencoach.core.energy.NewQuestion
import dev.opencoach.core.energy.QuestionKind
import dev.opencoach.core.energy.QuestionStatus
import dev.opencoach.core.energy.StoredQuestion
import dev.opencoach.core.energy.port.EnergyQuestionRepository
import dev.opencoach.core.journal.port.ClosedQuestionQueries
import dev.opencoach.core.journal.port.ClosedSpan
import dev.opencoach.core.model.UserId
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** `energy_question` of V73 (ADR 0034 section 20.8). Every statement names `user_id` itself (ADR 0019). Nothing here logs a value (section 2.4). */
@Repository
class JdbcEnergyQuestionRepository(private val jdbc: NamedParameterJdbcTemplate) : EnergyQuestionRepository {

    override fun lockWrites(userId: UserId) = lockEnergyWrites(jdbc, userId)

    override fun questionsOn(userId: UserId, date: LocalDate): List<StoredQuestion> = jdbc.query(
        """
        SELECT id, local_date, kind, start_at, end_at, before_level, after_level, status FROM energy_question
        WHERE user_id = :userId AND local_date = :date ORDER BY start_at, id
        """.trimIndent(),
        mapOf("userId" to userId.value, "date" to date),
    ) { rs, _ -> rs.toQuestion() }

    override fun find(userId: UserId, id: UUID): AnsweredQuestion? = jdbc.query(
        """
        SELECT id, local_date, kind, start_at, end_at, before_level, after_level, status, nothing_at FROM energy_question
        WHERE user_id = :userId AND id = :id
        """.trimIndent(),
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> AnsweredQuestion(rs.toQuestion(), rs.instantOrNull("nothing_at")) }.firstOrNull()

    override fun insert(userId: UserId, id: UUID, question: NewQuestion, at: Instant) {
        jdbc.update(
            """
            INSERT INTO energy_question (user_id, id, local_date, kind, start_at, end_at, before_level, after_level, status, shown_at, updated_at)
            VALUES (:userId, :id, :date, :kind, :start, :end, :before, :after, 'OPEN', :now, :now)
            ON CONFLICT DO NOTHING
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("id", id)
                .addValue("date", question.date)
                .addValue("kind", question.kind.name)
                .addValue("start", question.start.toUtc())
                .addValue("end", question.end.toUtc())
                .addValue("before", question.before, java.sql.Types.SMALLINT)
                .addValue("after", question.after, java.sql.Types.SMALLINT)
                .addValue("now", at.toUtc()),
        )
    }

    override fun setStatus(userId: UserId, id: UUID, status: QuestionStatus, nothingAt: Instant?, at: Instant) {
        jdbc.update(
            "UPDATE energy_question SET status = :status, nothing_at = CAST(:nothingAt AS timestamptz), updated_at = :now WHERE user_id = :userId AND id = :id",
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("id", id)
                .addValue("status", status.name)
                .addValue("nothingAt", nothingAt?.toUtc())
                .addValue("now", at.toUtc()),
        )
    }

    private fun ResultSet.toQuestion() = StoredQuestion(
        id = getObject("id", UUID::class.java),
        date = checkNotNull(localDateOrNull("local_date")),
        kind = QuestionKind.valueOf(getString("kind")),
        start = checkNotNull(instantOrNull("start_at")),
        end = checkNotNull(instantOrNull("end_at")),
        before = intOrNull("before_level"),
        after = intOrNull("after_level"),
        status = QuestionStatus.valueOf(getString("status")),
    )
}

/** What the diary sees of the questions (ADR 0034 section 20.6): the times of the closed ones, no kind and no answer. */
@Repository
class JdbcClosedQuestionQueries(private val jdbc: NamedParameterJdbcTemplate) : ClosedQuestionQueries {

    override fun closedSpans(userId: UserId, from: LocalDate, to: LocalDate): List<ClosedSpan> = jdbc.query(
        """
        SELECT start_at, end_at FROM energy_question
        WHERE user_id = :userId AND local_date BETWEEN :from AND :to AND status IN ('ANSWERED', 'NOTHING') ORDER BY start_at, id
        """.trimIndent(),
        mapOf("userId" to userId.value, "from" to from, "to" to to),
    ) { rs, _ -> ClosedSpan(checkNotNull(rs.instantOrNull("start_at")), checkNotNull(rs.instantOrNull("end_at"))) }
}
