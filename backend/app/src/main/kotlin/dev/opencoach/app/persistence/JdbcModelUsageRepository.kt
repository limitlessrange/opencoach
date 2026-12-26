package dev.opencoach.app.persistence

import dev.opencoach.app.coach.cost.ModelUsageReads
import dev.opencoach.app.coach.cost.ModelUsageRow
import dev.opencoach.app.coach.model.ModelUsageRecorder
import dev.opencoach.app.scope.UserScope
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.shared.ModelUsage
import dev.opencoach.core.model.UserId
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant

/**
 * `coach_model_usage` of V59 (ADR 0043 sections 2, 3): counts only, never a prompt or a reply. Every statement names `user_id` itself (ADR 0019).
 * [record] runs as that user and in its OWN transaction (`REQUIRES_NEW`), so a rolled-back caller never loses a billed call; it also deletes the
 * user's rows older than [RETENTION]. Reads are for one user and run in the caller's [UserScope].
 */
@Repository
class JdbcModelUsageRepository(private val jdbc: NamedParameterJdbcTemplate, manager: PlatformTransactionManager) : ModelUsageRecorder, ModelUsageReads {

    private val own = TransactionTemplate(manager).apply { propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW }

    override fun record(userId: UserId, at: Instant, purpose: ModelPurpose, usage: ModelUsage) {
        UserScope.run(userId.value) {
            own.executeWithoutResult {
                jdbc.update(
                    "DELETE FROM coach_model_usage WHERE user_id = :userId AND recorded_at < :cutoff",
                    mapOf("userId" to userId.value, "cutoff" to at.minus(RETENTION).toUtc()),
                )
                jdbc.update(
                    """
                    INSERT INTO coach_model_usage (user_id, recorded_at, purpose, model, input_tokens, output_tokens, cached_tokens)
                    VALUES (:userId, :at, :purpose, :model, :input, :output, :cached)
                    """.trimIndent(),
                    mapOf(
                        "userId" to userId.value, "at" to at.toUtc(), "purpose" to purpose.name, "model" to usage.model,
                        "input" to usage.inputTokens, "output" to usage.outputTokens, "cached" to usage.cachedTokens,
                    ),
                )
            }
        }
    }

    /** The user's rows from [from] on (oldest first). */
    override fun since(userId: UserId, from: Instant): List<ModelUsageRow> = jdbc.query(
        """
        SELECT recorded_at, purpose, model, input_tokens, output_tokens, cached_tokens FROM coach_model_usage
        WHERE user_id = :userId AND recorded_at >= :from ORDER BY recorded_at, id
        """.trimIndent(),
        mapOf("userId" to userId.value, "from" to from.toUtc()),
    ) { rs, _ ->
        ModelUsageRow(
            recordedAt = rs.getTimestamp("recorded_at").toInstant(),
            purpose = ModelPurpose.valueOf(rs.getString("purpose")),
            model = rs.getString("model"),
            inputTokens = rs.getLong("input_tokens").takeUnless { rs.wasNull() },
            outputTokens = rs.getLong("output_tokens").takeUnless { rs.wasNull() },
            cachedTokens = rs.getLong("cached_tokens").takeUnless { rs.wasNull() },
        )
    }

    private companion object {
        val RETENTION: Duration = Duration.ofDays(90)
    }
}
