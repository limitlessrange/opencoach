package dev.opencoach.core.sync

import dev.opencoach.core.model.DateRange
import java.time.LocalDate

/**
 * What one run should fetch for one stream: [chunks] in execution order, and whether finishing
 * them all completes the stream's backfill.
 */
data class SyncPlan(val chunks: List<DateRange>, val completesBackfill: Boolean)

/** Decides which date ranges to fetch for a stream. Pure: no I/O, no clock. */
object SyncPlanner {
    /**
     * [keepFrom] is the first day the person lets their history stay (ADR 0049 section 2.4; null = everything): the backfill never goes below it, the
     * re-read of the last days never starts before it, and a backfill that [keepFrom] cuts short still ends ("done"), so nothing is fetched just to be
     * removed again at night.
     */
    fun plan(stream: SyncStream, state: SyncState, today: LocalDate, settings: SyncSettings, keepFrom: LocalDate? = null): SyncPlan {
        if (stream.kind == SyncStream.Kind.SNAPSHOT) return SyncPlan(listOf(DateRange.single(today)), completesBackfill = true)

        val incremental = incrementalChunks(stream, state, today, settings, keepFrom)
        if (state.backfillComplete) return SyncPlan(incremental, completesBackfill = false)
        return SyncPlan(incremental + backfillChunks(stream, state, today, settings, keepFrom), completesBackfill = true)
    }

    /** Re-fetches `overlapDays` before the newest synced date, never reaching before `oldest` or [keepFrom], and never past [today]. */
    private fun incrementalChunks(stream: SyncStream, state: SyncState, today: LocalDate, settings: SyncSettings, keepFrom: LocalDate?): List<DateRange> {
        val newest = minOf(state.newestSyncedDate ?: return emptyList(), today)
        val earliest = state.oldestSyncedDate ?: newest
        val start = minOf(maxOf(newest.minusDays(settings.overlapDays.toLong()), earliest, keepFrom ?: earliest), today)
        return chunksForward(start, today, stream.maxChunkDays)
    }

    /** Continues from just before `oldest` (or from [today]) down to the window floor (the later of it and [keepFrom]), newest chunk first. */
    private fun backfillChunks(stream: SyncStream, state: SyncState, today: LocalDate, settings: SyncSettings, keepFrom: LocalDate?): List<DateRange> {
        val from = minOf(state.oldestSyncedDate?.minusDays(1) ?: today, today)
        return chunksBackward(from, floor(stream, today, settings, keepFrom), stream.maxChunkDays)
    }

    /** The first day the import of [stream] reaches back to: its window, or [keepFrom] when that is later. */
    fun floor(stream: SyncStream, today: LocalDate, settings: SyncSettings, keepFrom: LocalDate?): LocalDate {
        val windowDays = when (stream.kind) {
            SyncStream.Kind.PER_DAY -> maxOf(settings.perDayBackfillDays, stream.minBackfillDays)
            else -> maxOf(settings.backfillDays, stream.minBackfillDays)
        }
        return today.minusDays(windowDays - 1L).let { if (keepFrom != null) maxOf(it, keepFrom) else it }
    }

    private fun chunksForward(start: LocalDate, end: LocalDate, size: Int): List<DateRange> =
        generateSequence(start) { it.plusDays(size.toLong()) }
            .takeWhile { !it.isAfter(end) }
            .map { DateRange(it, minOf(it.plusDays(size - 1L), end)) }
            .toList()

    private fun chunksBackward(from: LocalDate, floor: LocalDate, size: Int): List<DateRange> =
        generateSequence(from) { it.minusDays(size.toLong()) }
            .takeWhile { !it.isBefore(floor) }
            .map { DateRange(maxOf(it.minusDays(size - 1L), floor), it) }
            .toList()
}
