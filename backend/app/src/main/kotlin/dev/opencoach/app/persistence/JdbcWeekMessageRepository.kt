package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.planner.port.MessagePlan
import dev.opencoach.core.planner.port.WeekMessageKind
import dev.opencoach.core.planner.port.WeekMessageRepository
import dev.opencoach.core.planner.port.WeekMessageRow
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate

/** `week_message` of V71 (ADR 0051 section 7). Every statement names `user_id` itself (ADR 0019). */
@Repository
class JdbcWeekMessageRepository(private val jdbc: NamedParameterJdbcTemplate) : WeekMessageRepository {

    private val select = """
        SELECT m.week_start, m.kind, m.plan_id, m.made_at, m.tapped_at, p.status, p.source, p.updated_at
        FROM week_message m LEFT JOIN week_plan p ON p.user_id = m.user_id AND p.id = m.plan_id
    """.trimIndent()

    private fun row(rs: ResultSet) = WeekMessageRow(
        weekStart = checkNotNull(rs.localDateOrNull("week_start")),
        kind = WeekMessageKind.valueOf(rs.getString("kind")),
        plan = rs.longOrNull("plan_id")?.let { id ->
            MessagePlan(id, PlanStatus.valueOf(rs.getString("status")), rs.getString("source")?.let { PlanSource.valueOf(it) }, checkNotNull(rs.instantOrNull("updated_at")))
        },
        madeAt = checkNotNull(rs.instantOrNull("made_at")),
        tappedAt = rs.instantOrNull("tapped_at"),
    )

    override fun find(userId: UserId, weekStart: LocalDate): WeekMessageRow? = jdbc.query(
        "$select WHERE m.user_id = :userId AND m.week_start = :week",
        mapOf("userId" to userId.value, "week" to weekStart),
    ) { rs, _ -> row(rs) }.firstOrNull()

    override fun ofPlan(userId: UserId, planId: Long): WeekMessageRow? = jdbc.query(
        "$select WHERE m.user_id = :userId AND m.plan_id = :planId",
        mapOf("userId" to userId.value, "planId" to planId),
    ) { rs, _ -> row(rs) }.firstOrNull()

    override fun inRange(userId: UserId, from: LocalDate, to: LocalDate): List<WeekMessageRow> = jdbc.query(
        "$select WHERE m.user_id = :userId AND m.week_start BETWEEN :from AND :to ORDER BY m.week_start",
        mapOf("userId" to userId.value, "from" to from, "to" to to),
    ) { rs, _ -> row(rs) }

    override fun count(userId: UserId, kind: WeekMessageKind, weekStart: LocalDate, madeAfter: Instant): Int = jdbc.queryForObject(
        "SELECT count(*) FROM week_message WHERE user_id = :userId AND kind = :kind AND week_start < :week AND made_at > :after",
        mapOf("userId" to userId.value, "kind" to kind.name, "week" to weekStart, "after" to madeAfter.toUtc()),
        Int::class.java,
    ) ?: 0

    /** The row that does not count is `WeekMessage.counts` in SQL: a proposal whose plan never became a draft, so it has no `source`. */
    override fun save(userId: UserId, weekStart: LocalDate, kind: WeekMessageKind, planId: Long?, madeAt: Instant): Boolean = jdbc.update(
        """
        INSERT INTO week_message (user_id, week_start, kind, plan_id, made_at) VALUES (:userId, :week, :kind, :planId, :madeAt)
        ON CONFLICT (user_id, week_start) DO UPDATE SET kind = EXCLUDED.kind, plan_id = EXCLUDED.plan_id, made_at = EXCLUDED.made_at, tapped_at = NULL
        WHERE week_message.user_id = :userId AND week_message.kind = 'PROPOSAL'
          AND NOT EXISTS (SELECT 1 FROM week_plan p WHERE p.user_id = :userId AND p.id = week_message.plan_id AND p.source IS NOT NULL)
        """.trimIndent(),
        mapOf("userId" to userId.value, "week" to weekStart, "kind" to kind.name, "planId" to planId, "madeAt" to madeAt.toUtc()),
    ) > 0

    override fun made(userId: UserId, planId: Long, madeAt: Instant) {
        jdbc.update(
            "UPDATE week_message SET made_at = :madeAt WHERE user_id = :userId AND plan_id = :planId",
            mapOf("userId" to userId.value, "planId" to planId, "madeAt" to madeAt.toUtc()),
        )
    }

    override fun tapped(userId: UserId, planId: Long, at: Instant) {
        jdbc.update(
            "UPDATE week_message SET tapped_at = :at WHERE user_id = :userId AND plan_id = :planId AND tapped_at IS NULL",
            mapOf("userId" to userId.value, "planId" to planId, "at" to at.toUtc()),
        )
    }
}
