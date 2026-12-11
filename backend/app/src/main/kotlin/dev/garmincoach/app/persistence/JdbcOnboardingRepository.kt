package dev.garmincoach.app.persistence

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.CompletedVia
import dev.garmincoach.core.onboarding.GarminAnswer
import dev.garmincoach.core.onboarding.OnboardingStep
import dev.garmincoach.core.onboarding.StoredOnboarding
import dev.garmincoach.core.port.OnboardingRepository
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Instant

/**
 * `user_onboarding` of V46 (ADR 0033 sections 2, 8). Every statement names `user_id` itself (ADR 0019). A completed row is never changed
 * by [saveStep] or [finish]: the guard is in the statement (`WHERE completed_at IS NULL`), so two racing calls cannot undo each other.
 */
@Repository
class JdbcOnboardingRepository(private val jdbc: NamedParameterJdbcTemplate) : OnboardingRepository {

    override fun find(userId: UserId): StoredOnboarding? = jdbc.query(
        "SELECT step, garmin_answer, completed_at, completed_via, updated_at FROM user_onboarding WHERE user_id = :userId",
        mapOf("userId" to userId.value),
    ) { rs, _ ->
        StoredOnboarding(
            step = OnboardingStep.valueOf(rs.getString("step")),
            garminAnswer = rs.getString("garmin_answer")?.let { GarminAnswer.valueOf(it) },
            completedAt = rs.instantOrNull("completed_at"),
            completedVia = rs.getString("completed_via")?.let { CompletedVia.valueOf(it) },
            updatedAt = checkNotNull(rs.instantOrNull("updated_at")),
        )
    }.firstOrNull()

    override fun saveStep(userId: UserId, step: OnboardingStep, at: Instant) {
        jdbc.update(
            """
            INSERT INTO user_onboarding (user_id, step, updated_at) VALUES (:userId, :step, :at)
            ON CONFLICT (user_id) DO UPDATE SET step = EXCLUDED.step, updated_at = EXCLUDED.updated_at
            WHERE user_onboarding.completed_at IS NULL
            """.trimIndent(),
            mapOf("userId" to userId.value, "step" to step.name, "at" to at.toUtc()),
        )
    }

    override fun saveGarminAnswer(userId: UserId, answer: GarminAnswer, at: Instant) {
        jdbc.update(
            """
            INSERT INTO user_onboarding (user_id, step, garmin_answer, updated_at) VALUES (:userId, 'WELCOME', :answer, :at)
            ON CONFLICT (user_id) DO UPDATE SET garmin_answer = EXCLUDED.garmin_answer, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf("userId" to userId.value, "answer" to answer.name, "at" to at.toUtc()),
        )
    }

    override fun finish(userId: UserId, via: CompletedVia, at: Instant) {
        jdbc.update(
            """
            INSERT INTO user_onboarding (user_id, step, completed_at, completed_via, updated_at) VALUES (:userId, 'COACH', :at, :via, :at)
            ON CONFLICT (user_id) DO UPDATE SET step = 'COACH', completed_at = EXCLUDED.completed_at, completed_via = EXCLUDED.completed_via,
                                                updated_at = EXCLUDED.updated_at
            WHERE user_onboarding.completed_at IS NULL
            """.trimIndent(),
            mapOf("userId" to userId.value, "via" to via.name, "at" to at.toUtc()),
        )
    }
}
