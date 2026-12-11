package dev.garmincoach.core.sync

import dev.garmincoach.core.onboarding.CompletedVia
import dev.garmincoach.core.onboarding.GarminMode
import java.time.Duration
import java.time.Instant

/**
 * ADR 0033 ruling E18, the one definition of "the first sync is running" (pure). True only when all of:
 * - the mode is CONNECTED;
 * - the onboarding was not completed via EXISTING (V46 and the bootstrap: those users already had their data before);
 * - the stored key has a `keySetAt` less than [KEY_WINDOW] before [now] (null for the environment key of the owner: never gated);
 * - SLEEP or HRV (the advice streams, as `daysIn`) has not completed its backfill.
 *
 * A stream that keeps failing never completes (`SyncService` only marks a backfill complete in a run that stored all its chunks), so the
 * 24 hours bound the wait; the other streams (FOOD_LOG, a stream added later) never gate.
 */
object FirstSyncRule {
    val KEY_WINDOW: Duration = Duration.ofHours(24)

    @Suppress("LongParameterList")
    fun running(
        mode: GarminMode,
        completedVia: CompletedVia?,
        keySetAt: Instant?,
        now: Instant,
        sleepBackfillComplete: Boolean,
        hrvBackfillComplete: Boolean,
    ): Boolean =
        mode == GarminMode.CONNECTED &&
            completedVia != CompletedVia.EXISTING &&
            keySetAt != null && Duration.between(keySetAt, now) < KEY_WINDOW &&
            !(sleepBackfillComplete && hrvBackfillComplete)
}
