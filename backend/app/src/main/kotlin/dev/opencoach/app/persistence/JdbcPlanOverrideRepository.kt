package dev.opencoach.app.persistence

import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.OverrideKind
import dev.opencoach.core.planner.port.OverrideSession
import dev.opencoach.core.planner.port.PlanOverride
import dev.opencoach.core.planner.port.PlanOverrideRepository
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** `plan_override` of V32 (ADR 0025 A15). Every statement names `user_id` itself (ADR 0019). Writes delete the rows older than the retention date. */
@Repository
class JdbcPlanOverrideRepository(private val jdbc: NamedParameterJdbcTemplate) : PlanOverrideRepository {

    override fun inRange(userId: UserId, from: LocalDate, to: LocalDate): List<PlanOverride> = jdbc.query(
        "$SELECT WHERE user_id = :userId AND on_date BETWEEN :from AND :to ORDER BY on_date, id",
        mapOf("userId" to userId.value, "from" to from, "to" to to),
    ) { rs, _ -> row(rs) }

    override fun find(userId: UserId, id: Long): PlanOverride? = jdbc.query(
        "$SELECT WHERE user_id = :userId AND id = :id", mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> row(rs) }.firstOrNull()

    @Transactional
    override fun markFixed(userId: UserId, date: LocalDate, fixedStart: LocalTime, status: WorkoutStatus, now: Instant, retainFrom: LocalDate) {
        retain(userId, retainFrom)
        jdbc.update(
            """
            INSERT INTO plan_override (user_id, on_date, kind, fixed_start, status, created_at)
            VALUES (:userId, :date, 'FIXED_SKIPPED', :start, :status, :now)
            ON CONFLICT (user_id, on_date, fixed_start) WHERE kind = 'FIXED_SKIPPED' DO UPDATE SET status = EXCLUDED.status
            """.trimIndent(),
            mapOf("userId" to userId.value, "date" to date, "start" to fixedStart, "status" to status.name, "now" to now.toUtc()),
        )
    }

    override fun clearFixed(userId: UserId, date: LocalDate, fixedStart: LocalTime): Boolean = jdbc.update(
        "DELETE FROM plan_override WHERE user_id = :userId AND kind = 'FIXED_SKIPPED' AND on_date = :date AND fixed_start = :start",
        mapOf("userId" to userId.value, "date" to date, "start" to fixedStart),
    ) > 0

    @Transactional
    override fun addExtra(userId: UserId, date: LocalDate, session: OverrideSession, workoutId: Long?, now: Instant, retainFrom: LocalDate): PlanOverride {
        retain(userId, retainFrom)
        val id = checkNotNull(
            jdbc.queryForObject(
                """
                INSERT INTO plan_override (user_id, on_date, kind, status, session, workout_id, created_at)
                VALUES (:userId, :date, 'EXTRA', 'PLANNED', CAST(:session AS jsonb), :workoutId, :now) RETURNING id
                """.trimIndent(),
                mapOf("userId" to userId.value, "date" to date, "session" to json(session), "workoutId" to workoutId, "now" to now.toUtc()),
                Long::class.java,
            ),
        )
        return PlanOverride(id, date, OverrideKind.EXTRA, null, WorkoutStatus.PLANNED, session, workoutId)
    }

    override fun setExtraStatus(userId: UserId, id: Long, status: WorkoutStatus): Boolean = jdbc.update(
        "UPDATE plan_override SET status = :status WHERE user_id = :userId AND id = :id AND kind = 'EXTRA'",
        mapOf("userId" to userId.value, "id" to id, "status" to status.name),
    ) > 0

    private fun retain(userId: UserId, retainFrom: LocalDate) {
        jdbc.update("DELETE FROM plan_override WHERE user_id = :userId AND on_date < :retainFrom", mapOf("userId" to userId.value, "retainFrom" to retainFrom))
    }

    private fun json(s: OverrideSession): String = MiniJson.write(
        linkedMapOf("kind" to s.kind.name, "title" to s.title, "intensity" to s.intensity.name, "start" to s.start.toString(), "minutes" to s.minutes),
    )

    private fun session(text: String): OverrideSession {
        val m = checkNotNull(MiniJson.parse(text) as? Map<*, *>) { "plan_override.session is not an object" }
        return OverrideSession(
            PlannedKind.valueOf(m["kind"] as String), m["title"] as String, Intensity.valueOf(m["intensity"] as String),
            LocalTime.parse(m["start"] as String), (m["minutes"] as BigDecimal).toInt(),
        )
    }

    private fun row(rs: ResultSet) = PlanOverride(
        id = rs.getLong("id"),
        date = checkNotNull(rs.localDateOrNull("on_date")),
        kind = OverrideKind.valueOf(rs.getString("kind")),
        fixedStart = rs.getObject("fixed_start", LocalTime::class.java),
        status = WorkoutStatus.valueOf(rs.getString("status")),
        session = rs.getString("session")?.let(::session),
        workoutId = rs.longOrNull("workout_id"),
    )

    private companion object {
        const val SELECT = "SELECT id, on_date, kind, fixed_start, status, session, workout_id FROM plan_override"
    }
}
