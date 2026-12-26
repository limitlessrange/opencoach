package dev.opencoach.core.sync

import dev.opencoach.core.model.DateRange
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * Progress of one [SyncStream].
 *
 * Invariant: the synced coverage is always ONE contiguous interval [oldestSyncedDate, newestSyncedDate], stored but for [refusedDays].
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
    /** The days inside the coverage that were NOT stored: Garmin refused them while it answered for others (ADR 0048 R41). */
    val refusedDays: List<RefusedDay> = emptyList(),
    /** Since when Garmin refuses every day of the stream that is asked; null as soon as it answers for one (ADR 0048 R41). */
    val refusedSince: Instant? = null,
) {
    val backfillComplete: Boolean get() = backfillCompletedAt != null

    /** [range] was stored. */
    fun covering(range: DateRange, now: Instant): SyncState = spanning(range).copy(
        lastAttemptAt = now,
        lastSuccessAt = now,
        lastError = null,
        refusedDays = refusedDays.filterNot { it.date in range.start..range.end },
        refusedSince = null,
    )

    /** [date] was refused while Garmin answered for another day: the coverage steps over it, and it is remembered with its [attempts]. */
    fun refusing(date: LocalDate, attempts: Int, now: Instant): SyncState = spanning(DateRange.single(date)).copy(
        lastAttemptAt = now,
        refusedDays = refusedDays.filterNot { it.date == date } + RefusedDay(date, attempts, now),
    )

    /** Garmin answered for a day that does not adjoin the coverage, so the stream works but the coverage stays as it is. */
    fun answeredElsewhere(now: Instant): SyncState = copy(lastAttemptAt = now, lastSuccessAt = now, lastError = null, refusedSince = null)

    /** Garmin refused every day that was asked. */
    fun refusingAll(now: Instant): SyncState = copy(lastAttemptAt = now, refusedSince = refusedSince ?: now)

    fun attemptsOf(date: LocalDate): Int = refusedDays.firstOrNull { it.date == date }?.attempts ?: 0

    /** Garmin has refused every day for at least [REFUSED_FOR_GOOD_AFTER]: longer than an outage usually takes. */
    fun refusedForGood(now: Instant): Boolean = refusedSince != null && !refusedSince.plus(REFUSED_FOR_GOOD_AFTER).isAfter(now)

    fun backfillCompleted(now: Instant): SyncState = copy(backfillCompletedAt = backfillCompletedAt ?: now)

    fun failed(error: String, now: Instant): SyncState = copy(lastAttemptAt = now, lastError = error)

    private fun spanning(range: DateRange): SyncState = copy(
        oldestSyncedDate = minOf(oldestSyncedDate ?: range.start, range.start),
        newestSyncedDate = maxOf(newestSyncedDate ?: range.end, range.end),
    )

    companion object {
        val REFUSED_FOR_GOOD_AFTER: Duration = Duration.ofDays(1)

        fun initial(stream: SyncStream) = SyncState(stream)
    }
}

/** A day Garmin refused [attempts] times, the last time at [lastAttemptAt]. */
data class RefusedDay(val date: LocalDate, val attempts: Int, val lastAttemptAt: Instant)
