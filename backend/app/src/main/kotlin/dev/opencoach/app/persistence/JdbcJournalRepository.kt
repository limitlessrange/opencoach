package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.journal.DismissReason
import dev.opencoach.core.journal.EntrySource
import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.MomentState
import dev.opencoach.core.journal.MomentStatus
import dev.opencoach.core.journal.port.JournalRepository
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * ADR 0010 section 2. Local data, not a Garmin record: no `raw`. Timestamps are passed in (no `now()` in SQL). A moment
 * keeps the `created_at` of its first save through every later upsert (label, dismiss, delete).
 */
@Repository
class JdbcJournalRepository(private val jdbc: JdbcClient) : JournalRepository {

    private val partsById = BodyPart.entries.associateBy { it.id }

    private val entryMapper = RowMapper { rs, _ ->
        JournalEntry(
            date = checkNotNull(rs.localDateOrNull("calendar_date")),
            item = JournalItem.valueOf(rs.getString("item")),
            time = rs.getObject("time_local", LocalTime::class.java),
            parts = (rs.getArray("parts").array as Array<*>)
                .map { checkNotNull(partsById[it as String]) { "Unknown body part in journal_entry" } }
                .sortedBy { it.ordinal },
            source = EntrySource.valueOf(rs.getString("source")),
            momentId = rs.getString("moment_id"),
            createdAt = checkNotNull(rs.instantOrNull("created_at")),
            updatedAt = checkNotNull(rs.instantOrNull("updated_at")),
        )
    }

    private val momentMapper = RowMapper { rs, _ ->
        MomentState(
            id = rs.getString("moment_id"),
            date = checkNotNull(rs.localDateOrNull("calendar_date")),
            status = MomentStatus.valueOf(rs.getString("status")),
            item = rs.getString("item")?.let { JournalItem.valueOf(it) },
            reason = rs.getString("reason")?.let { DismissReason.valueOf(it) },
            createdAt = checkNotNull(rs.instantOrNull("created_at")),
            updatedAt = checkNotNull(rs.instantOrNull("updated_at")),
        )
    }

    override fun all(userId: UserId): List<JournalEntry> =
        jdbc.sql("SELECT $ENTRY_COLUMNS FROM journal_entry WHERE user_id = :userId")
            .param("userId", userId.value)
            .query(entryMapper).list().inOrder()

    override fun entriesIn(userId: UserId, from: LocalDate, to: LocalDate): List<JournalEntry> =
        jdbc.sql("SELECT $ENTRY_COLUMNS FROM journal_entry WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to")
            .param("userId", userId.value)
            .param("from", from)
            .param("to", to)
            .query(entryMapper)
            .list()
            .inOrder()

    override fun find(userId: UserId, date: LocalDate, item: JournalItem): JournalEntry? =
        jdbc.sql("SELECT $ENTRY_COLUMNS FROM journal_entry WHERE user_id = :userId AND calendar_date = :date AND item = :item")
            .param("userId", userId.value)
            .param("date", date)
            .param("item", item.name)
            .query(entryMapper)
            .list()
            .firstOrNull()

    /**
     * FOR UPDATE locks a row that exists; for an absent row it locks nothing, so two first marks of a day both found none and the
     * second upsert replaced the first one's parts (ADR 0048 R15). A per-user transaction-scoped advisory lock first closes that gap:
     * the second caller waits here until the first one's transaction ends, then reads (and locks) the row the first one made. A
     * per-user lock needs no table and no migration; it is coarser than per day, but marks are a few taps a day. Inside this method
     * the order is always lock, then row. That alone does not stop two callers from waiting for each other: a caller that already
     * holds the lock of another resource (a `exercise_done` row it deleted) before it asks for this one can deadlock with one that
     * holds this lock and wants that row. So a caller takes this lock as its FIRST statement (`BodyCoachService.markDone` and
     * `undoDone`, ADR 0048 R15), before it touches any other row of the same person.
     */
    override fun findForUpdate(userId: UserId, date: LocalDate, item: JournalItem): JournalEntry? {
        jdbc.sql("SELECT pg_advisory_xact_lock(:key)").param("key", AdvisoryLock.JOURNAL.key(userId)).query { _, _ -> Unit }.list()
        return selectForUpdate(userId, date, item)
    }

    private fun selectForUpdate(userId: UserId, date: LocalDate, item: JournalItem): JournalEntry? =
        jdbc.sql("SELECT $ENTRY_COLUMNS FROM journal_entry WHERE user_id = :userId AND calendar_date = :date AND item = :item FOR UPDATE")
            .param("userId", userId.value)
            .param("date", date)
            .param("item", item.name)
            .query(entryMapper)
            .list()
            .firstOrNull()

    override fun upsert(userId: UserId, entry: JournalEntry) {
        jdbc.sql(
            """
            INSERT INTO journal_entry (user_id, calendar_date, item, time_local, parts, source, moment_id, created_at, updated_at)
            VALUES (:userId, :date, :item, :time, :parts, :source, :momentId, :createdAt, :updatedAt)
            ON CONFLICT (user_id, calendar_date, item) DO UPDATE SET
                time_local = EXCLUDED.time_local, parts = EXCLUDED.parts, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        ).bind(userId, entry).update()
    }

    @Transactional
    override fun delete(userId: UserId, date: LocalDate, item: JournalItem, now: Instant): Boolean {
        val deleted = jdbc.sql(
            "DELETE FROM journal_entry WHERE user_id = :userId AND calendar_date = :date AND item = :item RETURNING moment_id",
        )
            .param("userId", userId.value)
            .param("date", date)
            .param("item", item.name)
            .query { rs, _ -> Deleted(rs.getString("moment_id")) }
            .list()
            .firstOrNull() ?: return false
        deleted.momentId?.let { momentId ->
            upsertMoment(
                userId,
                MomentState(momentId, date, MomentStatus.DISMISSED, item = null, reason = null, createdAt = now, updatedAt = now),
            )
        }
        return true
    }

    @Transactional
    override fun label(userId: UserId, entry: JournalEntry, state: MomentState) {
        jdbc.sql(
            """
            INSERT INTO journal_entry (user_id, calendar_date, item, time_local, parts, source, moment_id, created_at, updated_at)
            VALUES (:userId, :date, :item, :time, :parts, :source, :momentId, :createdAt, :updatedAt)
            ON CONFLICT (user_id, calendar_date, item) DO NOTHING
            """.trimIndent(),
        ).bind(userId, entry).update()
        upsertMoment(userId, state)
    }

    @Transactional
    override fun dismiss(userId: UserId, state: MomentState) = upsertMoment(userId, state)

    override fun momentStates(userId: UserId, from: LocalDate): List<MomentState> =
        jdbc.sql(
            """
            SELECT moment_id, calendar_date, status, item, reason, created_at, updated_at
            FROM journal_moment WHERE user_id = :userId AND calendar_date >= :from ORDER BY calendar_date, moment_id
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("from", from)
            .query(momentMapper)
            .list()

    private fun upsertMoment(userId: UserId, state: MomentState) {
        jdbc.sql(
            """
            INSERT INTO journal_moment (user_id, moment_id, calendar_date, status, item, reason, created_at, updated_at)
            VALUES (:userId, :id, :date, :status, :item, :reason, :createdAt, :updatedAt)
            ON CONFLICT (user_id, moment_id) DO UPDATE SET
                calendar_date = EXCLUDED.calendar_date, status = EXCLUDED.status, item = EXCLUDED.item,
                reason = EXCLUDED.reason, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        )
            .param("userId", userId.value)
            .param("id", state.id)
            .param("date", state.date)
            .param("status", state.status.name)
            .param("item", state.item?.name)
            .param("reason", state.reason?.name)
            .param("createdAt", state.createdAt.toUtc())
            .param("updatedAt", state.updatedAt.toUtc())
            .update()
    }

    private fun JdbcClient.StatementSpec.bind(userId: UserId, entry: JournalEntry): JdbcClient.StatementSpec =
        param("userId", userId.value)
            .param("date", entry.date)
            .param("item", entry.item.name)
            .param("time", entry.time?.truncatedTo(ChronoUnit.MINUTES))
            .param("parts", entry.parts.sortedBy { it.ordinal }.map { it.id }.toTypedArray())
            .param("source", entry.source.name)
            .param("momentId", entry.momentId)
            .param("createdAt", entry.createdAt.toUtc())
            .param("updatedAt", entry.updatedAt.toUtc())

    private fun List<JournalEntry>.inOrder() = sortedWith(compareBy({ it.date }, { it.item.ordinal }))


    private class Deleted(val momentId: String?)

    private companion object {
        const val ENTRY_COLUMNS = "calendar_date, item, time_local, parts, source, moment_id, created_at, updated_at"
    }
}
