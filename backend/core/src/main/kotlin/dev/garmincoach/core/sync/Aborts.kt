package dev.garmincoach.core.sync

import dev.garmincoach.core.port.GarminSourceException

/** Failures that end the whole run: bad credentials, throttling, or the thread being interrupted. */
internal fun Throwable.abortsRun(): Boolean =
    this is GarminSourceException.Unauthorized || this is GarminSourceException.RateLimited || isInterruption()

/**
 * True when [this] stems from thread interruption, or the current thread's interrupt flag is set. After an
 * interrupt every further call would fail the same way, so none of those failures says anything about Garmin.
 */
internal fun Throwable.isInterruption(): Boolean =
    Thread.currentThread().isInterrupted || generateSequence(this) { it.cause }.any {
        it is GarminSourceException.Interrupted || it is InterruptedException
    }

/**
 * A limit of our own was exceeded. Its message is authored in core from our own values (date range, limit), never
 * from Garmin data, so unlike other non-Garmin exceptions it may be persisted into `last_error`.
 */
internal class SyncLimitExceeded(message: String) : IllegalStateException(message)
