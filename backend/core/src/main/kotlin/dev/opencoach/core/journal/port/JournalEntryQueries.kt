package dev.opencoach.core.journal.port

import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.MomentState
import dev.opencoach.core.model.UserId
import java.time.LocalDate

/** Read port for what was logged in the journal (ADR 0010 section 2, ADR 0045 section 2). Every call is for one user (ADR 0019). */
interface JournalEntryQueries {
    /** All entries, oldest first, then catalogue order. History is small (at most 13 rows per day). */
    fun all(userId: UserId): List<JournalEntry>

    /** Entries with `calendar_date` in the inclusive range, oldest first, then catalogue order. */
    fun entriesIn(userId: UserId, from: LocalDate, to: LocalDate): List<JournalEntry>

    /** Every moment the user acted on with `calendar_date >= from`. */
    fun momentStates(userId: UserId, from: LocalDate): List<MomentState>
}
