package dev.opencoach.core.sync

/** The outcome of [SyncService.refreshWeightToday]. */
enum class WeighInRefresh {
    /** Garmin answered and today's weigh-ins are stored as Garmin has them now. */
    REFRESHED,

    /** Not now (another sync holds the Garmin lock, or the thread was interrupted): the push waits for a later evaluation. */
    HELD,

    /** Garmin could not be asked or did not answer (no key, rejected key, 403, 429, 5xx, stall): the stored weigh-ins decide. */
    FAILED,
}
