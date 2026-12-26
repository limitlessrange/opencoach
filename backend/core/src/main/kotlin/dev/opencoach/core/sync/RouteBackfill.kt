package dev.opencoach.core.sync

import dev.opencoach.core.model.RouteStatus
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.RouteBackfillRepository
import dev.opencoach.core.sync.port.RouteDecoder
import org.slf4j.LoggerFactory

/**
 * Re-decodes stored FIT files whose route is still PENDING (ADR 0009 §6), at most `maxRouteDecodesPerRun` per run.
 * A decode error is FAILED and never retried (the bytes will not change); fewer than two positions is NONE.
 * No Garmin call. Messages never carry coordinates: only the activity id is logged.
 */
internal class RouteBackfill(
    private val repository: RouteBackfillRepository,
    private val decoder: RouteDecoder,
    private val settings: SyncSettings,
) {
    /**
     * Backfills [userId]'s routes; returns the number of routes handed to `saveRoute` (two points or more). The repository stores them as DONE, or
     * as OFF when the person's routes are off (it keeps no points then): the count is what was decoded, not what was kept.
     */
    fun run(userId: UserId): Int {
        var stored = 0
        for (id in repository.pendingRouteIds(userId, settings.maxRouteDecodesPerRun)) {
            // Up to maxRouteDecodesPerRun CPU-bound decodes: do not delay a shutdown.
            if (Thread.currentThread().isInterrupted) break
            val fit = repository.fitBytes(userId, id)
            // ADR 0046 section 2.1: a file the server no longer has is no failure. The status stays and so do the points there are
            // (the pending query only lists activities whose file exists, so this is a file that went between the query and the read).
            if (fit == null) continue
            val points = try {
                decoder.decode(fit)
            } catch (e: Exception) {
                if (e.isInterruption()) throw e
                log.warn("Route of activity {} cannot be decoded ({})", id, e::class.simpleName)
                repository.markRoute(userId, id, RouteStatus.FAILED)
                continue
            }
            if (points.size < 2) {
                repository.markRoute(userId, id, RouteStatus.NONE)
            } else {
                repository.saveRoute(userId, id, points)
                stored++
            }
        }
        return stored
    }

    private companion object {
        val log = LoggerFactory.getLogger(RouteBackfill::class.java)
    }
}
