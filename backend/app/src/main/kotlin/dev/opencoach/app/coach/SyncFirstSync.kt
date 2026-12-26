package dev.opencoach.app.coach

import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.CompletedVia
import dev.opencoach.core.onboarding.port.OnboardingRepository
import dev.opencoach.core.sync.FirstSyncRule
import dev.opencoach.core.sync.SyncStream
import dev.opencoach.core.sync.port.FirstSyncQueries
import dev.opencoach.core.sync.port.SyncStateRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * ADR 0033 ruling E18 over the stored facts: the onboarding row, the mode, the key's `keySetAt` ([keySetAt]: `GarminConnectionService`,
 * null for the environment key) and the SLEEP and HRV stream states. A lean query: it stops at the first fact that rules the gate out
 * (an EXISTING onboarding, no Garmin, no or an old `keySetAt`) and never builds the full sync status. The decision is [FirstSyncRule].
 */
class SyncFirstSync(
    private val modes: GarminModes,
    private val onboarding: OnboardingRepository,
    private val keySetAt: (UserId) -> Instant?,
    private val states: SyncStateRepository,
    private val clock: Clock,
) : FirstSyncQueries {
    override fun running(userId: UserId): Boolean {
        val via = onboarding.find(userId)?.completedVia
        if (via == CompletedVia.EXISTING) return false
        val mode = modes.mode(userId)
        if (mode != GarminMode.CONNECTED) return false
        val setAt = keySetAt(userId) ?: return false
        val now = clock.instant()
        if (Duration.between(setAt, now) >= FirstSyncRule.KEY_WINDOW) return false // the cheap bound first: no stream reads for an old key
        return FirstSyncRule.running(
            mode, via, setAt, now,
            sleepBackfillComplete = states.find(userId, SyncStream.SLEEP)?.backfillComplete == true,
            hrvBackfillComplete = states.find(userId, SyncStream.HRV)?.backfillComplete == true,
        )
    }
}
