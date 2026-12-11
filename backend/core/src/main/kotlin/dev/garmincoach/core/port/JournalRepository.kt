package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.journal.JournalEntry
import dev.garmincoach.core.journal.JournalItem
import dev.garmincoach.core.journal.MomentState
import java.time.Instant
import java.time.LocalDate

/** Local journal (ADR 0010 section 2): not a Garmin record, SQL only in the adapter. Every call is for one user (ADR 0019). */
interface JournalRepository {
    /** All entries, oldest first, then catalogue order. History is small (at most 13 rows per day). */
    fun all(userId: UserId): List<JournalEntry>

    /** Entries with `calendar_date` in the inclusive range, oldest first, then catalogue order. */
    fun entriesIn(userId: UserId, from: LocalDate, to: LocalDate): List<JournalEntry>

    fun find(userId: UserId, date: LocalDate, item: JournalItem): JournalEntry?

    /** As [find], and locks the row until the surrounding transaction ends (read-modify-write of `parts`, ADR 0016 section 4). */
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

    /** Every moment the user acted on with `calendar_date >= from`. */
    fun momentStates(userId: UserId, from: LocalDate): List<MomentState>
}
