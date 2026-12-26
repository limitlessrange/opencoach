package dev.opencoach.core.sync

import java.time.Instant
import java.time.ZoneId

/**
 * ADR 0001 A2.2 and A2.4: which streams a run fetches. Pure: no I/O, no clock of its own.
 *
 * Only [SyncStream.FOOD_LOG] can be skipped, and only while it is *quiet*: its backfill is complete (or Garmin refuses the
 * whole stream, ADR 0048 R41) AND the user has no Garmin food in the last `food-log-quiet-days` (the caller reads that from stored data and passes it as [quiet]; it never reads a switch, ADR 0033 I3).
 * A quiet stream is fetched by the first run of each local day that succeeds for it; a manual run always fetches it.
 */
object StreamCadence {
    fun due(stream: SyncStream, state: SyncState, trigger: SyncTrigger, quiet: Boolean, now: Instant, zone: ZoneId): Boolean {
        if (stream != SyncStream.FOOD_LOG) return true
        if (trigger == SyncTrigger.MANUAL || !quiet) return true
        // ADR 0048 R41 (c): a food log that Garmin refuses for good keeps its error and never succeeds, so there the last attempt counts.
        val refusedForGood = state.refusedForGood(now)
        // A fetch that failed partway still moved lastSuccessAt (covering per chunk) but left lastError: the next run retries (A2.2).
        if (!refusedForGood && (state.lastError != null || !state.backfillComplete)) return true
        val last = (if (refusedForGood) state.lastAttemptAt else state.lastSuccessAt) ?: return true
        val startOfToday = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()
        return last.isBefore(startOfToday)
    }
}
