package dev.garmincoach.core.sync

/** What [SyncService.refreshBodyBatteryToday] did to today's Body Battery report (ADR 0034 section 3.5, ADR 0001 A1). */
sealed interface BodyBatteryRefresh {
    /** The sync lock was taken, the light calls are paused, or the thread was interrupted: nothing was stored, and it is no attempt. */
    data object Held : BodyBatteryRefresh

    /** Garmin or the user's availability said no (logged by class only). [rateLimited] ends the tick for every later user. */
    data class Failed(val rateLimited: Boolean) : BodyBatteryRefresh

    /** The report was fetched and stored. [newPoint]: its newest reading is newer than the newest this process stored before. */
    data class Done(val newPoint: Boolean) : BodyBatteryRefresh
}

/**
 * What one energy pull ([SyncService.energyPullIfDue]) did: the daily-summary snapshot, and the Body Battery report when one was fetched
 * (the latest value changed, or it was the first snapshot of the local day). [snapshot] is [SnapshotOutcome.AlreadyRunning] when another
 * run held the lock: then nothing was called.
 */
data class EnergyPullOutcome(val snapshot: SnapshotOutcome, val report: BodyBatteryRefresh? = null) {
    /** Garmin rate-limited one of the two calls: the tick ends for every later user (ADR 0019 U18). */
    val rateLimited: Boolean
        get() = (snapshot as? SnapshotOutcome.Failed)?.rateLimited == true || (report as? BodyBatteryRefresh.Failed)?.rateLimited == true

    /** The report stored a reading newer than any stored before: the push evaluation runs (ADR 0001 A1.7). */
    val newPoint: Boolean get() = (report as? BodyBatteryRefresh.Done)?.newPoint == true

    /** The outcome class only, for logs: never a value. */
    fun describe(): String = "${snapshot::class.simpleName}${report?.let { "/${it::class.simpleName}" }.orEmpty()}"
}
