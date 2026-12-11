package dev.garmincoach.app.persistence

import dev.garmincoach.core.food.BodyActivity
import dev.garmincoach.core.food.BodyProfile
import dev.garmincoach.core.food.BodySex
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.BodyProfiles
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository

/**
 * `body_profile` of V47 (ADR 0033 sections 5.4, 8): one row per user. Every statement names `user_id` itself (ADR 0019) on top of the RLS
 * policy. Sensitive (section 7): nothing here logs, and no value is put into an exception message.
 */
@Repository
class JdbcBodyProfiles(private val jdbc: NamedParameterJdbcTemplate) : BodyProfiles {

    override fun find(userId: UserId): BodyProfile? = jdbc.query(
        "SELECT height_cm, birth_year, sex, activity, updated_at FROM body_profile WHERE user_id = :userId",
        mapOf("userId" to userId.value),
    ) { rs, _ ->
        BodyProfile(
            heightCm = rs.getInt("height_cm"),
            birthYear = rs.getInt("birth_year"),
            sex = BodySex.valueOf(rs.getString("sex")),
            activity = BodyActivity.valueOf(rs.getString("activity")),
            updatedAt = checkNotNull(rs.instantOrNull("updated_at")),
        )
    }.firstOrNull()

    override fun save(userId: UserId, profile: BodyProfile) {
        jdbc.update(
            """
            INSERT INTO body_profile (user_id, height_cm, birth_year, sex, activity, updated_at)
            VALUES (:userId, :height, :year, :sex, :activity, :at)
            ON CONFLICT (user_id) DO UPDATE SET height_cm = EXCLUDED.height_cm, birth_year = EXCLUDED.birth_year, sex = EXCLUDED.sex,
                                                activity = EXCLUDED.activity, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf(
                "userId" to userId.value, "height" to profile.heightCm, "year" to profile.birthYear, "sex" to profile.sex.name,
                "activity" to profile.activity.name, "at" to profile.updatedAt.toUtc(),
            ),
        )
    }

    override fun delete(userId: UserId) {
        jdbc.update("DELETE FROM body_profile WHERE user_id = :userId", mapOf("userId" to userId.value))
    }
}
