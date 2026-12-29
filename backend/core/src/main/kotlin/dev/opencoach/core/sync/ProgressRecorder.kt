package dev.opencoach.core.sync

import dev.opencoach.core.model.DailySummary
import dev.opencoach.core.model.ProgressSnapshot
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.ProgressSnapshotRepository
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What [SyncService.snapshotToday] did. */
sealed interface SnapshotOutcome {
    /** A new snapshot row was written. */
    data object Recorded : SnapshotOutcome

    /** Today's values equal the previous snapshot's; nothing was written. */
    data object Unchanged : SnapshotOutcome

    /** Garmin returned no summary for today. */
    data object NoData : SnapshotOutcome

    /** A sync run (or another snapshot) holds the lock. */
    data object AlreadyRunning : SnapshotOutcome

    /**
     * Values-free description of the failure. [rateLimited]: Garmin answered 429/503 (ADR 0019 U18: that ends the
     * snapshot tick for every later user, like it ends a round).
     */
    data class Failed(val reason: String, val rateLimited: Boolean = false) : SnapshotOutcome
}

/**
 * Derives the ADR 0005 progress snapshot from stored daily summaries. Only the summary of the current local day
 * (in [SyncSettings.zone]) produces a row: a past day's totals are final and say nothing about the time of day.
 */
internal class ProgressRecorder(
    private val repository: ProgressSnapshotRepository,
    private val settings: SyncSettings,
    private val clock: Clock,
) {
    fun record(userId: UserId, summaries: List<DailySummary>): SnapshotOutcome {
        val today = LocalDate.now(clock.withZone(settings.zone))
        val summary = summaries.firstOrNull { it.date == today } ?: return SnapshotOutcome.NoData
        val snapshot = ProgressSnapshot(
            date = today,
            observedAt = clock.instant().truncatedTo(ChronoUnit.MINUTES),
            steps = summary.steps,
            intensityModerate = summary.intensityMinutesModerate,
            intensityVigorous = summary.intensityMinutesVigorous,
            stressAvg = summary.stressAvg,
            bodyBatteryCharged = summary.bodyBatteryCharged,
            bodyBatteryDrained = summary.bodyBatteryDrained,
            bodyBatteryLatest = summary.bodyBatteryLatest,
            stressRestSeconds = summary.stressRestSeconds,
            stressLowSeconds = summary.stressLowSeconds,
            stressMediumSeconds = summary.stressMediumSeconds,
            stressHighSeconds = summary.stressHighSeconds,
        )
        val previous = repository.latest(userId, today)
        // observedAt is not compared: identical values carry no information (the watch has not synced in between).
        if (previous != null && previous.copy(observedAt = snapshot.observedAt) == snapshot) return SnapshotOutcome.Unchanged
        // A row of the same minute already exists (e.g. a manual sync and the snapshot job): its values win for that
        // minute; the newer ones stay in daily_summary and the next snapshot records them.
        if (!repository.insert(userId, snapshot)) return SnapshotOutcome.Unchanged
        return SnapshotOutcome.Recorded
    }
}
