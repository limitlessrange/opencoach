package dev.opencoach.core.chat.port

import dev.opencoach.core.chat.PartOfDay
import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate

enum class NoteStatus { READY, FAILED }

/**
 * One row of `coach_daily_note` (V31, ADR 0027 section 4). [text] is set exactly when [status] is READY. [part] is never NIGHT.
 * [feelAskActivityId] (V48, ADR 0027 N6): the activity a READY note asked "how did it go" about; null = it asked nothing (a FAILED note never records one).
 */
data class DailyNote(
    val date: LocalDate, val part: PartOfDay, val status: NoteStatus, val text: String?, val writtenAt: Instant,
    val feelAskActivityId: Long? = null,
)

/** `coach_daily_note` (ADR 0027): at most one row per (user, date, part of day). Every call names the user (ADR 0019). SQL only in the adapter. */
interface DailyNoteRepository {
    fun find(userId: UserId, date: LocalDate, part: PartOfDay): DailyNote?

    /** The newest READY note of [date] (by part of day), for the chat's system prompt (ADR 0027 section 5). */
    fun latestReady(userId: UserId, date: LocalDate): DailyNote?

    /**
     * ADR 0027 N6.4: the activity ids that the user's stored notes OTHER than the one of ([date], [part]) recorded in `feel_ask_activity_id`:
     * what was "asked before". The note being written may keep or ask again (a rewrite); a later part of the day may not.
     */
    fun askedFeelIds(userId: UserId, date: LocalDate, part: PartOfDay): Set<Long>

    /**
     * ADR 0027 N6.1 (b), N6.4: whether another row of [date] than the one of [part] carries an asked id: the date has asked already,
     * so a first write on it asks nothing (at most one feel question per local day).
     */
    fun askedOnDate(userId: UserId, date: LocalDate, part: PartOfDay): Boolean

    /**
     * Stores [note] unless the (date, part of day) already has a row, and deletes the rows with a date before [retainFrom]
     * (retention), in one transaction under the user's advisory lock (the note's namespace). Returns whether [note] was stored.
     */
    fun writeIfAbsent(userId: UserId, note: DailyNote, retainFrom: LocalDate): Boolean

    /**
     * ADR 0027 N3, the rewrite: in one transaction under the same advisory lock, replaces the row of (date, part of day) with [note]
     * (upsert) only when the stored row is still the one the rewrite started from, i.e. its `written_at` equals [seenWrittenAt]
     * (a row written concurrently is never overwritten); when no row exists any more the note is inserted unconditionally (the check
     * applies to an existing row only). Retention as in [writeIfAbsent].
     * Returns whether [note] was stored.
     */
    fun replace(userId: UserId, note: DailyNote, seenWrittenAt: Instant, retainFrom: LocalDate): Boolean
}
