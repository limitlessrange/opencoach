package dev.opencoach.core.journal

import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.journal.port.JournalRepository
import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate

/**
 * The STRETCHING entry of the journal, as the body coach's done marks write it (ADR 0016 section 4). Call it inside the
 * caller's transaction: [add] and [findForUpdate] lock the row, and the lock holds until that transaction ends. Which done mark
 * owns the entry stays with the caller.
 */
class StretchingJournal(private val entries: JournalRepository) {
    /** Adds [part] to the entry of [day], creating it when absent. True when this call created the entry. */
    fun add(userId: UserId, day: LocalDate, part: BodyPart, now: Instant): Boolean {
        val entry = entries.findForUpdate(userId, day, JournalItem.STRETCHING)
        if (entry == null) {
            entries.upsert(userId, JournalEntry(day, JournalItem.STRETCHING, null, listOf(part), EntrySource.USER, null, now, now))
            return true
        }
        if (part !in entry.parts) {
            entries.upsert(userId, entry.copy(parts = (entry.parts + part).sortedBy { it.ordinal }, updatedAt = now))
        }
        return false
    }

    /** The entry of [day], locked until the surrounding transaction ends; null when there is none. */
    fun findForUpdate(userId: UserId, day: LocalDate): JournalEntry? = entries.findForUpdate(userId, day, JournalItem.STRETCHING)

    /** Saves [entry] with [parts]; nothing when the parts did not change. */
    fun keep(userId: UserId, entry: JournalEntry, parts: List<BodyPart>, now: Instant) {
        if (parts != entry.parts) entries.upsert(userId, entry.copy(parts = parts, updatedAt = now))
    }

    /** Deletes the entry of [day]. */
    fun delete(userId: UserId, day: LocalDate, now: Instant) {
        entries.delete(userId, day, JournalItem.STRETCHING, now)
    }
}
