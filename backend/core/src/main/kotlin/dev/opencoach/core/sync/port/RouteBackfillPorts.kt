package dev.opencoach.core.sync.port

import dev.opencoach.core.model.RoutePoint
import dev.opencoach.core.model.RouteStatus
import dev.opencoach.core.model.UserId

/** Route backfill over stored FIT files (ADR 0009 §6). Reads and writes the local DB only. */
interface RouteBackfillRepository {
    /** Ids with `route_status = 'PENDING' AND file_status = 'DONE'`, newest first, at most [limit]. */
    fun pendingRouteIds(userId: UserId, limit: Int): List<Long>

    /** The stored FIT bytes; null when none are stored. */
    fun fitBytes(userId: UserId, activityId: Long): ByteArray?

    /** REPLACES the route points (delete + insert, one transaction) and sets route_status DONE. */
    fun saveRoute(userId: UserId, activityId: Long, points: List<RoutePoint>)

    /** Sets route_status to NONE or FAILED and removes any points. */
    fun markRoute(userId: UserId, activityId: Long, status: RouteStatus)
}

/** Decodes the route of a FIT file; implemented in app/garmin with the garmin-client decoder. Throws on a corrupt file. */
fun interface RouteDecoder {
    /** At most 500 points in time order; empty when fewer than two positioned records. */
    fun decode(fit: ByteArray): List<RoutePoint>
}
