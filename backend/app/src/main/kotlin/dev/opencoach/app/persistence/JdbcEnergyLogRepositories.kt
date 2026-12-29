package dev.opencoach.app.persistence

import dev.opencoach.core.energy.CategoryIcon
import dev.opencoach.core.energy.EnergyMoment
import dev.opencoach.core.energy.FatigueCheck
import dev.opencoach.core.energy.FixedCategory
import dev.opencoach.core.energy.OwnCategory
import dev.opencoach.core.model.UserId
import dev.opencoach.core.energy.port.EnergyCategoryRepository
import dev.opencoach.core.energy.port.EnergyMomentRepository
import dev.opencoach.core.energy.port.FatigueCheckRepository
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * `energy_category` of V51 (ADR 0034 sections 4.4, 9). Every statement names `user_id` itself (ADR 0019); the foreign key of `energy_moment` is
 * composite, so a moment cannot use another person's category. Nothing here logs a value (section 2.4).
 */
@Repository
class JdbcEnergyCategoryRepository(private val jdbc: NamedParameterJdbcTemplate) : EnergyCategoryRepository {

    /** The person's writes one at a time, and the wipe's lock ([lockEnergyWrites]); the service takes it before it checks the consent. */
    override fun lockWrites(userId: UserId) = lockEnergyWrites(jdbc, userId)

    override fun listActive(userId: UserId): List<OwnCategory> = jdbc.query(
        "SELECT id, name, icon, archived_at FROM energy_category WHERE user_id = :userId AND archived_at IS NULL ORDER BY created_at, id",
        mapOf("userId" to userId.value),
    ) { rs, _ -> rs.toCategory() }

    override fun find(userId: UserId, id: Long): OwnCategory? = jdbc.query(
        "SELECT id, name, icon, archived_at FROM energy_category WHERE user_id = :userId AND id = :id",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> rs.toCategory() }.firstOrNull()

    override fun activeNameExists(userId: UserId, name: String, exceptId: Long?): Boolean = jdbc.queryForObject(
        """
        SELECT EXISTS (SELECT 1 FROM energy_category WHERE user_id = :userId AND archived_at IS NULL AND lower(name) = lower(:name) AND (CAST(:exceptId AS bigint) IS NULL OR id <> :exceptId))
        """.trimIndent(),
        MapSqlParameterSource().addValue("userId", userId.value).addValue("name", name).addValue("exceptId", exceptId, java.sql.Types.BIGINT),
        Boolean::class.java,
    ) == true

    override fun insert(userId: UserId, name: String, icon: CategoryIcon, at: Instant): OwnCategory {
        val id = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO energy_category (user_id, name, icon, created_at, updated_at) VALUES (:userId, :name, :icon, :at, :at) RETURNING id",
                mapOf("userId" to userId.value, "name" to name, "icon" to icon.name, "at" to at.toUtc()),
                Long::class.java,
            ),
        )
        return OwnCategory(id, name, icon, archived = false)
    }

    override fun update(userId: UserId, id: Long, name: String, icon: CategoryIcon, at: Instant): Boolean = jdbc.update(
        "UPDATE energy_category SET name = :name, icon = :icon, updated_at = :at WHERE user_id = :userId AND id = :id",
        mapOf("userId" to userId.value, "id" to id, "name" to name, "icon" to icon.name, "at" to at.toUtc()),
    ) > 0

    override fun usedByMoments(userId: UserId, id: Long): Boolean = jdbc.queryForObject(
        "SELECT EXISTS (SELECT 1 FROM energy_moment WHERE user_id = :userId AND own_category = :id)",
        mapOf("userId" to userId.value, "id" to id),
        Boolean::class.java,
    ) == true

    override fun archive(userId: UserId, id: Long, at: Instant) {
        jdbc.update(
            "UPDATE energy_category SET archived_at = COALESCE(archived_at, :at), updated_at = :at WHERE user_id = :userId AND id = :id AND archived_at IS NULL",
            mapOf("userId" to userId.value, "id" to id, "at" to at.toUtc()),
        )
    }

    override fun delete(userId: UserId, id: Long) {
        jdbc.update("DELETE FROM energy_category WHERE user_id = :userId AND id = :id", mapOf("userId" to userId.value, "id" to id))
    }

    private fun ResultSet.toCategory() =
        OwnCategory(getLong("id"), getString("name"), CategoryIcon.valueOf(getString("icon")), instantOrNull("archived_at") != null)
}

/** `energy_moment` of V51 (ADR 0034 sections 4, 9): create-or-update on `(user_id, id)`. Nothing here logs a value (section 2.4). */
@Repository
class JdbcEnergyMomentRepository(private val jdbc: NamedParameterJdbcTemplate) : EnergyMomentRepository {

    override fun find(userId: UserId, id: UUID): EnergyMoment? = jdbc.query(
        "SELECT id, local_date, at, category, own_category, minutes, question FROM energy_moment WHERE user_id = :userId AND id = :id",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ ->
        EnergyMoment(
            id = rs.getObject("id", UUID::class.java),
            category = rs.getString("category")?.let { FixedCategory.valueOf(it) },
            ownCategory = rs.getLong("own_category").takeUnless { rs.wasNull() },
            at = checkNotNull(rs.instantOrNull("at")),
            localDate = rs.getObject("local_date", LocalDate::class.java),
            minutes = rs.getInt("minutes").takeUnless { rs.wasNull() },
            question = rs.getObject("question", UUID::class.java),
        )
    }.firstOrNull()

    override fun upsert(userId: UserId, moment: EnergyMoment, at: Instant) {
        jdbc.update(
            """
            INSERT INTO energy_moment (user_id, id, local_date, at, category, own_category, minutes, question, created_at, updated_at)
            VALUES (:userId, :id, :localDate, :momentAt, :category, :ownCategory, :minutes, :question, :now, :now)
            ON CONFLICT (user_id, id) DO UPDATE SET
                local_date = EXCLUDED.local_date, at = EXCLUDED.at, category = EXCLUDED.category, own_category = EXCLUDED.own_category,
                minutes = EXCLUDED.minutes, question = EXCLUDED.question, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("id", moment.id)
                .addValue("localDate", moment.localDate)
                .addValue("momentAt", moment.at.toUtc())
                .addValue("category", moment.category?.name)
                .addValue("ownCategory", moment.ownCategory)
                .addValue("minutes", moment.minutes)
                .addValue("question", moment.question, java.sql.Types.OTHER)
                .addValue("now", at.toUtc()),
        )
    }

    override fun delete(userId: UserId, id: UUID) {
        jdbc.update("DELETE FROM energy_moment WHERE user_id = :userId AND id = :id", mapOf("userId" to userId.value, "id" to id))
    }

    override fun namesQuestion(userId: UserId, question: UUID): Boolean = jdbc.queryForObject(
        "SELECT EXISTS (SELECT 1 FROM energy_moment WHERE user_id = :userId AND question = :question)",
        mapOf("userId" to userId.value, "question" to question),
        Boolean::class.java,
    ) == true
}

/** `fatigue_check` of V51 (ADR 0034 sections 5, 9): one row per `(user_id, calendar_date)`, the last answer wins. Nothing here logs a value. */
@Repository
class JdbcFatigueCheckRepository(private val jdbc: NamedParameterJdbcTemplate) : FatigueCheckRepository {

    override fun upsert(userId: UserId, check: FatigueCheck) {
        jdbc.update(
            """
            INSERT INTO fatigue_check (user_id, calendar_date, level, over_limit, answered_at, updated_at)
            VALUES (:userId, :date, :level, :overLimit, :at, :at)
            ON CONFLICT (user_id, calendar_date) DO UPDATE SET
                level = EXCLUDED.level, over_limit = EXCLUDED.over_limit, answered_at = EXCLUDED.answered_at, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("date", check.date)
                .addValue("level", check.level)
                .addValue("overLimit", check.overLimit)
                .addValue("at", check.answeredAt.toUtc()),
        )
    }

    override fun delete(userId: UserId, date: LocalDate) {
        jdbc.update("DELETE FROM fatigue_check WHERE user_id = :userId AND calendar_date = :date", mapOf("userId" to userId.value, "date" to date))
    }
}
