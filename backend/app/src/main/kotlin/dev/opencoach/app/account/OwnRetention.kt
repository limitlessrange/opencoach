package dev.opencoach.app.account

import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The two choices of a person (ADR 0049 section 2.1): months of history (12, 24, 60) and of coach chats (3, 12); null = keep everything. */
data class RetentionChoice(val history: Int?, val chats: Int?) {
    companion object {
        val HISTORY_MONTHS = setOf(12, 24, 60)
        val CHAT_MONTHS = setOf(3, 12)
        val EVERYTHING = RetentionChoice(null, null)

        /** True when [history] and [chats] are values the ADR allows (null is always allowed). */
        fun valid(history: Int?, chats: Int?) = (history == null || history in HISTORY_MONTHS) && (chats == null || chats in CHAT_MONTHS)
    }

    /** A period that became shorter (from "everything" or from a larger number) than [stored] needs the person's yes (section 2.5). */
    fun needsConfirmationOver(stored: RetentionChoice): Boolean = shorter(stored.history, history) || shorter(stored.chats, chats)

    private fun shorter(before: Int?, after: Int?) = after != null && (before == null || after < before)
}

/** One key of a PUT: absent leaves the stored choice as it is, a number or an explicit null (keep everything) replaces it (ADR 0049 section 2.5). */
sealed interface PartChange {
    data object Unchanged : PartChange

    data class Months(val months: Int?) : PartChange

    fun over(stored: Int?): Int? = when (this) {
        Unchanged -> stored
        is Months -> months
    }
}

/** What a PUT sent. A page sends only the group the person tapped, so one confirmation never covers the other group. */
data class RetentionChange(val history: PartChange, val chats: PartChange) {
    val sendsNothing: Boolean get() = history == PartChange.Unchanged && chats == PartChange.Unchanged

    fun over(stored: RetentionChoice) = RetentionChoice(history.over(stored.history), chats.over(stored.chats))
}

/** The stored row. [updatedAt] is what the one-hour rule of the job reads. */
data class StoredRetention(val choice: RetentionChoice, val updatedAt: Instant)

/** What a choice would remove today (section 2.5); numbers of now, the job may find one day more. */
data class HistoryPreview(val keepFrom: LocalDate, val days: Int, val workouts: Int)
data class ChatsPreview(val keepFrom: LocalDate, val messages: Int)
data class RetentionPreview(val history: HistoryPreview?, val chats: ChatsPreview?)

sealed interface RetentionPut {
    data class Saved(val choice: RetentionChoice) : RetentionPut

    /** A period became shorter and `confirmed` was not true; nothing was written. */
    data object ConfirmRequired : RetentionPut
}

/**
 * The first day kept: `today - months` in the server's zone, with `LocalDate.minusMonths` (29 February: the 28th of the year before).
 * Everything before it goes, and the day moves on every night (section 2.1).
 */
object FirstDayKept {
    fun of(today: LocalDate, months: Int): LocalDate = today.minusMonths(months.toLong())
}

/**
 * The reads and writes of [OwnRetention] (the adapter is `persistence/JdbcOwnRetention`). Every call is for one user and every statement names `user_id`.
 */
interface OwnRetentionStore {
    /** The stored row, or null when there is none. A failed read throws: the job then deletes nothing. */
    fun read(userId: Long): StoredRetention?

    /**
     * Inside one transaction that first takes the person's lock, reads the row stored AT THAT MOMENT, applies [change] to it (a key that was not sent
     * keeps the stored value, so two parallel PUTs of different groups both survive) and judges [confirmed] on the keys that were sent only. An unchanged
     * choice writes nothing, so `updated_at` stays.
     */
    fun put(userId: Long, change: RetentionChange, confirmed: Boolean, now: Instant): RetentionPut

    fun previewHistory(userId: Long, keepFrom: LocalDate, today: LocalDate, zone: ZoneId): HistoryPreview

    fun previewChats(userId: Long, keepFrom: LocalDate, zone: ZoneId): ChatsPreview

    /**
     * Deletes the rows of [table] (a table with [Retention.History] or [Retention.Chats]) that lie before [keepFrom], each statement naming [userId],
     * in transactions of its own (an activity: 200 rows to a transaction). Returns the number of rows of that table removed (children by cascade are not counted).
     * Every one of those transactions first takes the lock of the PUT and reads the row again: when it differs from [began] (the row the run started with, as
     * read by [read]) nothing more is deleted and the result says [Purged.turnedBack] (section 2.4).
     */
    fun purge(userId: Long, began: StoredRetention, table: OwnTable, keepFrom: LocalDate, today: LocalDate, zone: ZoneId): Purged
}

/** What [OwnRetentionStore.purge] did for one table: [removed] rows, and [turnedBack] when the person's choice changed meanwhile, so the run must stop. */
data class Purged(val removed: Int, val turnedBack: Boolean = false)

/**
 * ADR 0049 section 2: the choices of a person and the nightly job's rules. This is the only code that deletes stored health data by itself, so it fails
 * closed: no row, a null choice, a row less than an hour old, or a failed read all delete nothing.
 */
class OwnRetention(
    private val store: OwnRetentionStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    fun choice(userId: Long): RetentionChoice = store.read(userId)?.choice ?: RetentionChoice.EVERYTHING

    fun put(userId: Long, change: RetentionChange, confirmed: Boolean): RetentionPut = store.put(userId, change, confirmed, clock.instant())

    /** [history] and [chats] are the months asked about, null = not asked. */
    fun preview(userId: Long, history: Int?, chats: Int?): RetentionPreview {
        val today = today()
        return RetentionPreview(
            history = history?.let { store.previewHistory(userId, FirstDayKept.of(today, it), today, zone) },
            chats = chats?.let { store.previewChats(userId, FirstDayKept.of(today, it), zone) },
        )
    }

    /**
     * The night's work for one person. Returns the rows removed (children by cascade not counted). Throws when the row cannot be read (nothing is deleted
     * then) or when a table failed after the others were done; the caller logs it and goes on to the next person, and the next night finishes the job.
     */
    fun purge(userId: Long): Int {
        val stored = store.read(userId) ?: return 0
        if (stored.updatedAt.isAfter(clock.instant().minus(MIN_AGE))) return 0
        val today = today()
        val groups = listOfNotNull(
            stored.choice.history?.let { FirstDayKept.of(today, it) to OwnTables.EXPORTED.filter { t -> t.retention is Retention.History } },
            stored.choice.chats?.let { FirstDayKept.of(today, it) to OwnTables.EXPORTED.filter { t -> t.retention is Retention.Chats } },
        )
        var removed = 0
        var failed = 0
        var turnedBack = false
        for ((keepFrom, tables) in groups) {
            if (turnedBack) break
            for (table in tables) {
                try {
                    val done = store.purge(userId, stored, table, keepFrom, today, zone)
                    removed += done.removed
                    if (done.turnedBack) {
                        turnedBack = true
                        break
                    }
                } catch (e: PartlyPurged) {
                    // Earlier batches of this table were committed: their rows count, the table still failed.
                    removed += e.removed
                    failed++
                    log.warn("Own retention of user {}: table {} failed after {} rows ({})", userId, table.name, e.removed, e.cause?.javaClass?.simpleName)
                } catch (e: RuntimeException) {
                    failed++
                    log.warn("Own retention of user {}: table {} failed ({})", userId, table.name, e.javaClass.simpleName)
                }
            }
        }
        if (turnedBack) log.info("Own retention of user {}: the choice changed during the run, stopped after {} rows", userId, removed)
        if (failed > 0) throw RetentionIncomplete(removed, failed)
        return removed
    }

    private fun today(): LocalDate = LocalDate.now(clock.withZone(zone))

    companion object {
        /** A choice made less than this long ago is left for the next night, so one made at 3:45 still has a night to be turned back (section 2.4). */
        val MIN_AGE: Duration = Duration.ofHours(1)
        private val log = LoggerFactory.getLogger(OwnRetention::class.java)
    }
}

/** A table failed after [removed] of its rows went in batches that were already committed; [cause] is what failed. Counts only. */
class PartlyPurged(val removed: Int, cause: RuntimeException) : RuntimeException("failed after $removed rows were removed", cause, false, false)

/** Some tables of one person failed; the others were done. [removed] rows went, [failed] tables did not. The message holds counts only. */
class RetentionIncomplete(val removed: Int, val failed: Int) : RuntimeException("$failed tables failed after $removed rows were removed", null, false, false)
