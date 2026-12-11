package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import java.time.LocalDate

/** Read-only, for the first-sync progress (ADR 0033 section 4). */
fun interface SleepDays {
    /** Distinct dates in [from, to] (both included) with a `sleep` row of the user. */
    fun daysWithData(userId: UserId, from: LocalDate, to: LocalDate): Int
}

/**
 * ADR 0033 section 4, ruling E18: whether the person's first sync is running (`backfill.active` of the sync status, the wait of the daily
 * note, ADR 0027 N5). The decision is [dev.garmincoach.core.sync.FirstSyncRule]; the adapter only gathers its facts. Read per request.
 */
fun interface FirstSync {
    fun running(userId: UserId): Boolean
}
