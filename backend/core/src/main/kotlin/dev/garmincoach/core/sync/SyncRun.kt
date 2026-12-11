package dev.garmincoach.core.sync

import java.time.Instant

enum class SyncTrigger { STARTUP, SCHEDULED, MANUAL }

enum class SyncRunStatus { RUNNING, SUCCEEDED, PARTIAL, FAILED }

/** One execution of the sync over all streams. PARTIAL = some streams failed, others succeeded. */
data class SyncRun(
    val id: Long,
    val trigger: SyncTrigger,
    val startedAt: Instant,
    val finishedAt: Instant? = null,
    val status: SyncRunStatus = SyncRunStatus.RUNNING,
    val error: String? = null,
)

/** Whether sync can run at all. Checked at the start of every run (a key file may appear later). */
sealed interface SyncAvailability {
    data object Enabled : SyncAvailability
    data class Disabled(val reason: String) : SyncAvailability
}

/** The sync as one user sees it; [running] is true only while a run or snapshot of THAT user holds the lock. */
data class SyncStatus(
    val availability: SyncAvailability,
    val running: Boolean,
    val lastRun: SyncRun?,
    val streams: List<SyncState>,
    /** ADR 0033 section 4: the first-sync progress; null when the user's Garmin mode is not CONNECTED (or nothing computes it). */
    val backfill: BackfillProgress? = null,
)

/** Why a run ended before its last stream. The caller decides what that means for other users' runs (ADR 0019 U6). */
enum class SyncAbort {
    /** Garmin refused this user's key: says nothing about other users' keys. */
    UNAUTHORIZED,

    /** Garmin is still throttling after the client's back-off: no more calls for anyone now. */
    RATE_LIMITED,

    /** The thread was interrupted (shutdown). */
    INTERRUPTED,

    /** The user became unavailable (disabled, deleted, key removed) between two streams. */
    STOPPED,
}

/** Outcome of [SyncService.run]. */
sealed interface SyncOutcome {
    /** The run row was written and finished; [abort] says why the run ended early, if it did. */
    data class Completed(val run: SyncRun, val abort: SyncAbort? = null) : SyncOutcome
    data object AlreadyRunning : SyncOutcome
    data class Disabled(val reason: String) : SyncOutcome
}
