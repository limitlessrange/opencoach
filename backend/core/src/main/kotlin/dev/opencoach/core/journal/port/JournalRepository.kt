package dev.opencoach.core.journal.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.MomentState
import java.time.Instant
import java.time.LocalDate

/** Local journal (ADR 0010 section 2): not a Garmin record, SQL only in the adapter. Every call is for one user (ADR 0019). Reads of what was logged: [JournalEntryQueries]. */
interface JournalRepository : JournalEntryQueries {
    fun find(userId: UserId, date: LocalDate, item: JournalItem): JournalEntry?

    /**
     * As [find], and locks the row until the surrounding transaction ends (read-modify-write of `parts`, ADR 0016 section 4). Also
     * when there is no row yet: a second caller waits until the first one's transaction ends and then finds the row it made (ADR 0048
     * R15). No signature change: the adapter keeps the lock.
     */
    fun findForUpdate(userId: UserId, date: LocalDate, item: JournalItem): JournalEntry?

    /**
     * Insert, or on an existing (date, item) replace `time_local`, `parts` and `updated_at` only: `source`,
     * `moment_id` and `created_at` of the first save are kept.
     */
    fun upsert(userId: UserId, entry: JournalEntry)

    /**
     * Delete the entry; when it has a `moment_id`, in the SAME transaction upsert that moment as DISMISSED with a null
     * reason (updated_at = [now]). False when there was no entry.
     */
    fun delete(userId: UserId, date: LocalDate, item: JournalItem, now: Instant): Boolean

    /**
     * ONE transaction: insert [entry] unless (date, item) already exists (then it is kept unchanged), and upsert
     * [state] (LABELLED with the item).
     */
    fun label(userId: UserId, entry: JournalEntry, state: MomentState)

    /** Upsert a DISMISSED state; the first `created_at` is kept. */
    fun dismiss(userId: UserId, state: MomentState)
}
