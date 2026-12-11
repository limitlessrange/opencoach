package dev.garmincoach.core.sync

import dev.garmincoach.core.model.DateRange
import java.time.Instant
import java.time.LocalDate

/**
 * Progress of one [SyncStream].
 *
 * Invariant: the synced coverage is always ONE contiguous interval [oldestSyncedDate, newestSyncedDate].
 * Backfill extends it backwards chunk by chunk (newest first); incremental sync extends it forwards.
 * State is saved after every chunk, so an interrupted backfill resumes where it stopped.
 */
data class SyncState(
    val stream: SyncStream,
    val oldestSyncedDate: LocalDate? = null,
    val newestSyncedDate: LocalDate? = null,
    val backfillCompletedAt: Instant? = null,
    val lastAttemptAt: Instant? = null,
    val lastSuccessAt: Instant? = null,
    val lastError: String? = null,
) {
    val backfillComplete: Boolean get() = backfillCompletedAt != null

    fun covering(range: DateRange, now: Instant): SyncState = copy(
        oldestSyncedDate = minOf(oldestSyncedDate ?: range.start, range.start),
        newestSyncedDate = maxOf(newestSyncedDate ?: range.end, range.end),
        lastAttemptAt = now,
        lastSuccessAt = now,
        lastError = null,
    )

    fun backfillCompleted(now: Instant): SyncState = copy(backfillCompletedAt = backfillCompletedAt ?: now)

    fun failed(error: String, now: Instant): SyncState = copy(lastAttemptAt = now, lastError = error)

    companion object {
        fun initial(stream: SyncStream) = SyncState(stream)
    }
}
