package dev.opencoach.app.persistence

import dev.opencoach.app.account.ChatsPreview
import dev.opencoach.app.account.HistoryDate
import dev.opencoach.app.account.HistoryPreview
import dev.opencoach.app.account.OwnRetentionStore
import dev.opencoach.app.account.OwnTable
import dev.opencoach.app.account.OwnTables
import dev.opencoach.app.account.PartlyPurged
import dev.opencoach.app.account.Purged
import dev.opencoach.app.account.Retention
import dev.opencoach.app.account.RetentionChange
import dev.opencoach.app.account.RetentionChoice
import dev.opencoach.app.account.RetentionPut
import dev.opencoach.app.account.StoredRetention
import dev.opencoach.core.body.BodyEpisodes
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.model.UserId
import dev.opencoach.core.body.port.BodyLogRepository
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * V62 `data_retention` and the deletes of the nightly job (ADR 0049 section 2). Every statement names `user_id` itself (ADR 0019), and none is built from
 * anything but the table list in `OwnTables` (never from a request). The callers run in the person's `UserScope`. A table is one transaction; an
 * activity goes 200 to a transaction, so a person with years of workouts never holds one long lock. Nothing here logs a row.
 */
@Repository
class JdbcOwnRetention(
    private val jdbc: NamedParameterJdbcTemplate,
    private val bodyLog: BodyLogRepository,
    manager: PlatformTransactionManager,
) : OwnRetentionStore {

    private val tx = TransactionTemplate(manager)

    override fun read(userId: Long): StoredRetention? = jdbc.query(
        "SELECT history_months, chat_months, updated_at FROM data_retention WHERE user_id = :userId",
        mapOf("userId" to userId),
    ) { rs, _ -> StoredRetention(RetentionChoice(rs.intOrNull("history_months"), rs.intOrNull("chat_months")), checkNotNull(rs.instantOrNull("updated_at"))) }
        .firstOrNull()

    override fun put(userId: Long, change: RetentionChange, confirmed: Boolean, now: Instant): RetentionPut = checkNotNull(
        tx.execute {
            lock(userId)
            val stored = read(userId)
            val before = stored?.choice ?: RetentionChoice.EVERYTHING
            // A key that was not sent keeps what is stored NOW, so it is never "shorter" and never asks for the yes.
            val choice = change.over(before)
            when {
                !confirmed && choice.needsConfirmationOver(before) -> RetentionPut.ConfirmRequired
                choice == before -> RetentionPut.Saved(choice)
                else -> {
                    jdbc.update(
                        """
                        INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (:userId, :history, :chats, :now)
                        ON CONFLICT (user_id) DO UPDATE SET history_months = EXCLUDED.history_months, chat_months = EXCLUDED.chat_months, updated_at = EXCLUDED.updated_at
                        """.trimIndent(),
                        mapOf("userId" to userId, "history" to choice.history, "chats" to choice.chats, "now" to now.toUtc()),
                    )
                    RetentionPut.Saved(choice)
                }
            }
        },
    )

    override fun previewHistory(userId: Long, keepFrom: LocalDate, today: LocalDate, zone: ZoneId): HistoryPreview {
        val params = mapOf("userId" to userId, "keepFrom" to keepFrom, "cutoff" to cutoff(keepFrom, zone).toUtc())
        val days = historyDays(userId, keepFrom, today, zone)
        val activities = checkNotNull(
            jdbc.queryForObject("SELECT count(*) FROM activity WHERE user_id = :userId AND $ACTIVITY_BEFORE", params, Int::class.java),
        )
        val manual = checkNotNull(
            jdbc.queryForObject("SELECT count(*) FROM manual_workout WHERE user_id = :userId AND workout_date < :keepFrom", params, Int::class.java),
        )
        return HistoryPreview(keepFrom, days, activities + manual)
    }

    override fun previewChats(userId: Long, keepFrom: LocalDate, zone: ZoneId): ChatsPreview = ChatsPreview(
        keepFrom,
        checkNotNull(
            jdbc.queryForObject(
                "SELECT count(*) FROM coach_message WHERE user_id = :userId AND created_at < :cutoff",
                mapOf("userId" to userId, "cutoff" to cutoff(keepFrom, zone).toUtc()), Int::class.java,
            ),
        ),
    )

    override fun purge(userId: Long, began: StoredRetention, table: OwnTable, keepFrom: LocalDate, today: LocalDate, zone: ZoneId): Purged {
        val params = mapOf("userId" to userId, "keepFrom" to keepFrom, "cutoff" to cutoff(keepFrom, zone).toUtc())
        return when (val retention = table.retention) {
            is Retention.Chats -> once(userId, began) { jdbc.update("DELETE FROM ${table.name} WHERE user_id = :userId AND ${retention.column} < :cutoff", params) }
            is Retention.History -> when (val date = retention.date) {
                is HistoryDate.Day -> once(userId, began) { jdbc.update("DELETE FROM ${table.name} WHERE user_id = :userId AND ${date.column} < :keepFrom", params) }
                is HistoryDate.Moment -> once(userId, began) { jdbc.update("DELETE FROM ${table.name} WHERE user_id = :userId AND ${date.column} < :cutoff", params) }
                HistoryDate.WholeWeek -> once(userId, began) { jdbc.update("DELETE FROM week_plan WHERE user_id = :userId AND week_start + 6 < :keepFrom", params) }
                HistoryDate.ActivityStart -> purgeActivities(userId, began, params)
                HistoryDate.OpenSpot -> purgeBodyLog(userId, began, keepFrom, today)
            }
            else -> error("Table ${table.name} has no retention rule to run: ${table.retention}")
        }
    }

    /**
     * One delete transaction: it takes the lock of the PUT and reads the row again, and deletes nothing when the row is no longer the one the run began
     * with (the person turned the choice back or changed it). Returns the rows removed, or null for "turned back".
     */
    private fun guarded(userId: Long, began: StoredRetention, block: () -> Int): Int? = tx.execute {
        lock(userId)
        if (read(userId) != began) null else block()
    }

    private fun once(userId: Long, began: StoredRetention, block: () -> Int): Purged = guarded(userId, began, block)?.let { Purged(it) } ?: Purged(0, turnedBack = true)

    /** 200 activities to a transaction; their file, heart rate, route, sets and feel go by `ON DELETE CASCADE`. An activity without any start stays. */
    private fun purgeActivities(userId: Long, began: StoredRetention, params: Map<String, Any>): Purged {
        var total = 0
        try {
            while (true) {
                val batch = guarded(userId, began) {
                    jdbc.update(
                        """
                        DELETE FROM activity WHERE user_id = :userId AND activity_id IN (
                            SELECT activity_id FROM activity WHERE user_id = :userId AND $ACTIVITY_BEFORE ORDER BY activity_id LIMIT $ACTIVITY_BATCH
                        )
                        """.trimIndent(),
                        params,
                    )
                } ?: return Purged(total, turnedBack = true)
                total += batch
                if (batch < ACTIVITY_BATCH) return Purged(total)
            }
        } catch (e: RuntimeException) {
            // The batches before this one are committed: say how many, so the run's count and its log are true.
            throw if (total > 0) PartlyPurged(total, e) else e
        }
    }

    /** The parts whose spot is open today, with its `since`. `BodyEpisodes` decides, with the rows as they are now. */
    private fun openSpots(userId: Long, today: LocalDate): Map<BodyPart, LocalDate> {
        val rows = bodyLog.all(UserId(userId)).groupBy { it.part }
        return rows.mapNotNull { (part, partRows) -> BodyEpisodes.of(partRows, today).openToday?.let { part to it.since } }.toMap()
    }

    /**
     * A part whose spot is still open keeps its rows from `since` on, however old; its older rows (of earlier, closed episodes) go like the rest.
     * The open spots are read inside the delete transaction, after the lock, so a spot that opens meanwhile is not lost.
     */
    private fun purgeBodyLog(userId: Long, began: StoredRetention, keepFrom: LocalDate, today: LocalDate): Purged = once(userId, began) {
        val open = openSpots(userId, today)
        val closed = BodyPart.entries.filter { it !in open }.map { it.id }
        var removed = 0
        if (closed.isNotEmpty()) {
            removed += jdbc.update(
                "DELETE FROM body_log WHERE user_id = :userId AND calendar_date < :keepFrom AND part IN (:parts)",
                mapOf("userId" to userId, "keepFrom" to keepFrom, "parts" to closed),
            )
        }
        for ((part, since) in open) {
            removed += jdbc.update(
                "DELETE FROM body_log WHERE user_id = :userId AND part = :part AND calendar_date < :limit",
                mapOf("userId" to userId, "part" to part.id, "limit" to minOf(keepFrom, since)),
            )
        }
        removed
    }

    /**
     * Different days before [keepFrom] on which any history table that goes by a day holds something the job would remove (ADR 0049 section 2.5), taken
     * from `OwnTables`, so a new table joins by itself. Not the server's own bookkeeping, and not the workouts (they are counted apart); `body_log` by the open-spot rule.
     */
    private fun historyDays(userId: Long, keepFrom: LocalDate, today: LocalDate, zone: ZoneId): Int {
        val params = mapOf("userId" to userId, "keepFrom" to keepFrom, "cutoff" to cutoff(keepFrom, zone).toUtc(), "zone" to zone.id)
        val selects = OwnTables.EXPORTED.filter { it.name !in NOT_COUNTED_AS_DAYS }.mapNotNull { table ->
            val history = table.retention as? Retention.History ?: return@mapNotNull null
            when (val date = history.date) {
                is HistoryDate.Day -> "SELECT ${date.column}::date AS d FROM ${table.name} WHERE user_id = :userId AND ${date.column} < :keepFrom"
                is HistoryDate.Moment ->
                    "SELECT (${date.column} AT TIME ZONE :zone)::date AS d FROM ${table.name} WHERE user_id = :userId AND ${date.column} < :cutoff"
                HistoryDate.WholeWeek -> "SELECT week_start AS d FROM week_plan WHERE user_id = :userId AND week_start + 6 < :keepFrom"
                HistoryDate.ActivityStart, HistoryDate.OpenSpot -> null
            }
        }
        val days = jdbc.queryForList(selects.joinToString(" UNION ", "SELECT d FROM (", ") days"), params, java.sql.Date::class.java)
            .filterNotNull().mapTo(HashSet()) { it.toLocalDate() }
        val open = openSpots(userId, today)
        val closed = BodyPart.entries.filter { it !in open }.map { it.id }
        if (closed.isNotEmpty()) {
            jdbc.queryForList(
                "SELECT calendar_date FROM body_log WHERE user_id = :userId AND calendar_date < :keepFrom AND part IN (:parts)",
                mapOf("userId" to userId, "keepFrom" to keepFrom, "parts" to closed), java.sql.Date::class.java,
            ).filterNotNull().mapTo(days) { it.toLocalDate() }
        }
        for ((part, since) in open) {
            jdbc.queryForList(
                "SELECT calendar_date FROM body_log WHERE user_id = :userId AND part = :part AND calendar_date < :limit",
                mapOf("userId" to userId, "part" to part.id, "limit" to minOf(keepFrom, since)), java.sql.Date::class.java,
            ).filterNotNull().mapTo(days) { it.toLocalDate() }
        }
        return days.size
    }

    private fun lock(userId: Long) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to AdvisoryLock.RETENTION.key(userId)))
    }

    private fun cutoff(keepFrom: LocalDate, zone: ZoneId): Instant = keepFrom.atStartOfDay(zone).toInstant()

    private companion object {
        /** The server's own bookkeeping and the workouts (counted as `workouts`): a day with only these does not count as a day of the person's data. */
        val NOT_COUNTED_AS_DAYS = setOf("sync_run", "notification_sent", "activity", "manual_workout")
        const val ACTIVITY_BATCH = 200

        /** An activity's day: `start_time_local::date`, else `start_time` in the zone (the cut-off); with neither it is not before anything. */
        const val ACTIVITY_BEFORE = "(start_time_local::date < :keepFrom OR (start_time_local IS NULL AND start_time < :cutoff))"
    }
}
