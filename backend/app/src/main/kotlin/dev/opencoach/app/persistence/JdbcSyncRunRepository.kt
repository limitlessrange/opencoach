package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.SyncRunRepository
import dev.opencoach.core.sync.SyncRun
import dev.opencoach.core.sync.SyncRunStatus
import dev.opencoach.core.sync.SyncTrigger
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Instant

/** Runs per user (the id stays the primary key); every statement names `user_id` explicitly (ADR 0019). */
@Repository
class JdbcSyncRunRepository(private val jdbc: NamedParameterJdbcTemplate) : SyncRunRepository {

    private val mapper = RowMapper { rs, _ ->
        SyncRun(
            id = rs.getLong("id"),
            trigger = SyncTrigger.valueOf(rs.getString("trigger")),
            startedAt = checkNotNull(rs.instantOrNull("started_at")),
            finishedAt = rs.instantOrNull("finished_at"),
            status = SyncRunStatus.valueOf(rs.getString("status")),
            error = rs.getString("error"),
        )
    }

    override fun start(userId: UserId, trigger: SyncTrigger, at: Instant): SyncRun {
        val id = jdbc.queryForObject(
            """
            INSERT INTO sync_run (user_id, trigger, status, started_at)
            VALUES (:userId, :trigger, 'RUNNING', :startedAt)
            RETURNING id
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("trigger", trigger.name)
                .addValue("startedAt", at.toUtc()),
            Long::class.java,
        )
        return SyncRun(id = checkNotNull(id), trigger = trigger, startedAt = at)
    }

    override fun finish(userId: UserId, runId: Long, status: SyncRunStatus, at: Instant, error: String?) {
        jdbc.update(
            """
            UPDATE sync_run SET status = :status, finished_at = :finishedAt, error = :error
            WHERE user_id = :userId AND id = :id
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("id", runId)
                .addValue("status", status.name)
                .addValue("finishedAt", at.toUtc())
                .addValue("error", error),
        )
    }

    override fun latest(userId: UserId): SyncRun? = jdbc.query(
        """
        SELECT id, trigger, status, started_at, finished_at, error
        FROM sync_run
        WHERE user_id = :userId
        ORDER BY started_at DESC, id DESC
        LIMIT 1
        """.trimIndent(),
        mapOf("userId" to userId.value),
        mapper,
    ).firstOrNull()

    override fun latestCompleted(userId: UserId): SyncRun? = jdbc.query(
        """
        SELECT id, trigger, status, started_at, finished_at, error
        FROM sync_run
        WHERE user_id = :userId AND status IN ('SUCCEEDED', 'PARTIAL') AND finished_at IS NOT NULL
        ORDER BY started_at DESC, id DESC
        LIMIT 1
        """.trimIndent(),
        mapOf("userId" to userId.value),
        mapper,
    ).firstOrNull()

    override fun failStaleRuns(userId: UserId, startedBefore: Instant, at: Instant, error: String): Int = jdbc.update(
        """
        UPDATE sync_run SET status = 'FAILED', finished_at = :finishedAt, error = :error
        WHERE user_id = :userId AND status = 'RUNNING' AND started_at < :startedBefore
        """.trimIndent(),
        MapSqlParameterSource()
            .addValue("userId", userId.value)
            .addValue("startedBefore", startedBefore.toUtc())
            .addValue("finishedAt", at.toUtc())
            .addValue("error", error),
    )
}
