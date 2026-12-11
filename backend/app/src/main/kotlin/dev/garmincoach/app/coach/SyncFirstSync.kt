package dev.garmincoach.app.coach

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.CompletedVia
import dev.garmincoach.core.onboarding.GarminMode
import dev.garmincoach.core.port.FirstSync
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.OnboardingRepository
import dev.garmincoach.core.port.SyncStateRepository
import dev.garmincoach.core.sync.FirstSyncRule
import dev.garmincoach.core.sync.SyncStream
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
) : FirstSync {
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
