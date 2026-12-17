package dev.opencoach.app.persistence

import dev.opencoach.core.feedback.FeedbackScreenshot
import dev.opencoach.core.feedback.port.FeedbackRepository
import dev.opencoach.core.model.UserId
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Types
import java.time.Instant
import java.util.UUID

/**
 * V45 `feedback` (ADR 0032 section 7). Every statement names `user_id` itself (ADR 0019); nothing here logs a row. [lockAndCountSince] takes
 * `pg_advisory_xact_lock(30e9 + userId)` (the namespaces so far: 21e9 to 29e9, see `JdbcNotificationLedger`), so two sends of one user count one
 * after the other. Only meaningful inside the caller's transaction.
 */
@Repository
class JdbcFeedbackRepository(private val jdbc: NamedParameterJdbcTemplate) : FeedbackRepository {

    override fun lockAndCountSince(userId: UserId, since: Instant): Int {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_BASE + userId.value))
        return checkNotNull(
            jdbc.queryForObject(
                "SELECT count(*) FROM feedback WHERE user_id = :userId AND created_at >= :since",
                mapOf("userId" to userId.value, "since" to since.toUtc()),
                Int::class.java,
            ),
        )
    }

    override fun insert(userId: UserId, id: UUID, createdAt: Instant, screenshot: FeedbackScreenshot?) {
        jdbc.update(
            "INSERT INTO feedback (user_id, id, created_at, issue_number, screenshot) VALUES (:userId, :id, :createdAt, NULL, :screenshot)",
            MapSqlParameterSource("userId", userId.value).addValue("id", id).addValue("createdAt", createdAt.toUtc())
                .addValue("screenshot", screenshot?.jpeg, Types.BINARY),
        )
    }

    override fun setIssueNumber(userId: UserId, id: UUID, number: Int) {
        jdbc.update(
            "UPDATE feedback SET issue_number = :number WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to id, "number" to number),
        )
    }

    override fun delete(userId: UserId, id: UUID) {
        jdbc.update("DELETE FROM feedback WHERE user_id = :userId AND id = :id", mapOf("userId" to userId.value, "id" to id))
    }

    override fun screenshot(userId: UserId, id: UUID): FeedbackScreenshot? = jdbc.query(
        "SELECT screenshot FROM feedback WHERE user_id = :userId AND id = :id AND screenshot IS NOT NULL",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> FeedbackScreenshot(rs.getBytes("screenshot")) }.firstOrNull()

    override fun deleteOlderThan(userId: UserId, cutoff: Instant): Int = jdbc.update(
        "DELETE FROM feedback WHERE user_id = :userId AND created_at < :cutoff",
        mapOf("userId" to userId.value, "cutoff" to cutoff.toUtc()),
    )

    companion object {
        /** Advisory-lock namespace of the feedback send (ADR 0032 section 7). */
        const val LOCK_BASE = 30_000_000_000L
    }
}
