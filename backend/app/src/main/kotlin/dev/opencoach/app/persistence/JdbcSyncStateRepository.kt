package dev.opencoach.app.persistence

import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.RefusedDay
import dev.opencoach.core.sync.SyncState
import dev.opencoach.core.sync.SyncStream
import dev.opencoach.core.sync.port.SyncStateRepository
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/** One row per user and stream; every statement names `user_id` explicitly (ADR 0019). */
@Repository
class JdbcSyncStateRepository(private val jdbc: NamedParameterJdbcTemplate) : SyncStateRepository {

    private val columns =
        "stream, oldest_synced_date, newest_synced_date, backfill_completed_at, last_attempt_at, last_success_at, last_error, refused_days, refused_since"

    private val mapper = RowMapper { rs, _ ->
        SyncState(
            stream = SyncStream.valueOf(rs.getString("stream")),
            oldestSyncedDate = rs.localDateOrNull("oldest_synced_date"),
            newestSyncedDate = rs.localDateOrNull("newest_synced_date"),
            backfillCompletedAt = rs.instantOrNull("backfill_completed_at"),
            lastAttemptAt = rs.instantOrNull("last_attempt_at"),
            lastSuccessAt = rs.instantOrNull("last_success_at"),
            lastError = rs.getString("last_error"),
            refusedDays = refusedDays(rs.getString("refused_days")),
            refusedSince = rs.instantOrNull("refused_since"),
        )
    }

    /** `[{date, attempts, lastAttemptAt}]` of V68. This class is the only writer, so a value it cannot read is a fault and throws. */
    private fun refusedDays(json: String): List<RefusedDay> = (MiniJson.parse(json) as List<*>).map { entry ->
        val day = entry as Map<*, *>
        RefusedDay(LocalDate.parse(day["date"] as String), (day["attempts"] as BigDecimal).toInt(), Instant.parse(day["lastAttemptAt"] as String))
    }

    private fun refusedDaysJson(days: List<RefusedDay>): String =
        MiniJson.write(days.map { linkedMapOf("date" to "${it.date}", "attempts" to it.attempts, "lastAttemptAt" to "${it.lastAttemptAt}") })

    override fun find(userId: UserId, stream: SyncStream): SyncState? =
        jdbc.query(
            "SELECT $columns FROM sync_state WHERE user_id = :userId AND stream = :stream",
            mapOf("userId" to userId.value, "stream" to stream.name),
            mapper,
        ).firstOrNull()

    override fun findAll(userId: UserId): List<SyncState> =
        jdbc.query("SELECT $columns FROM sync_state WHERE user_id = :userId ORDER BY stream", mapOf("userId" to userId.value), mapper)

    override fun save(userId: UserId, state: SyncState) {
        jdbc.update(
            """
            INSERT INTO sync_state (
                user_id, stream, oldest_synced_date, newest_synced_date, backfill_completed_at,
                last_attempt_at, last_success_at, last_error, refused_days, refused_since)
            VALUES (
                :userId, :stream, :oldest, :newest, :backfillCompletedAt,
                :lastAttemptAt, :lastSuccessAt, :lastError, CAST(:refusedDays AS jsonb), :refusedSince)
            ON CONFLICT (user_id,stream) DO UPDATE SET
                oldest_synced_date = EXCLUDED.oldest_synced_date,
                newest_synced_date = EXCLUDED.newest_synced_date,
                backfill_completed_at = EXCLUDED.backfill_completed_at,
                last_attempt_at = EXCLUDED.last_attempt_at,
                last_success_at = EXCLUDED.last_success_at,
                last_error = EXCLUDED.last_error,
                refused_days = EXCLUDED.refused_days,
                refused_since = EXCLUDED.refused_since
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("stream", state.stream.name)
                .addValue("oldest", state.oldestSyncedDate)
                .addValue("newest", state.newestSyncedDate)
                .addValue("backfillCompletedAt", state.backfillCompletedAt?.toUtc())
                .addValue("lastAttemptAt", state.lastAttemptAt?.toUtc())
                .addValue("lastSuccessAt", state.lastSuccessAt?.toUtc())
                .addValue("lastError", state.lastError)
                .addValue("refusedDays", refusedDaysJson(state.refusedDays))
                .addValue("refusedSince", state.refusedSince?.toUtc()),
        )
    }
}
