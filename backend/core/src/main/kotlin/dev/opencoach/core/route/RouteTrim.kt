package dev.opencoach.core.route

import dev.opencoach.core.model.RoutePoint
import java.time.Duration
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * ADR 0046 section 2.4: a stored route has nothing of the person's door in it. A point is kept only when it is BOTH at least [CUT_METRES] along the
 * route from the start and from the end AND at least [CUT_METRES] in a straight line from the start and from the end, everywhere on the route: a loop
 * that passes the door halfway leaves a gap there, waiting at the door with the watch running (GPS drift adds up as distance) or working in the garden
 * leaves nothing, and a track that stays within 200 m of its door for good has no route at all.
 *
 * - The door is the anchor of the start and of the end. The anchor is the first (last) point whose hop to its neighbour is not a GPS jump; a first
 *   point that is followed by a jump is doubtful, so it and the anchor both count as the door (everything is hidden around both). A wrong fix recorded
 *   twice is no jump between the two, so every point right after a jump within the first 200 m along the route is a door too, and mirrored at the end.
 * - A hop is a GPS jump when it is faster than [JUMP_METRES_PER_SECOND], or faster than [JUMP_SPEED_FACTOR] times the fastest speed the points of the
 *   workout record (when they carry one), or when two positions that are apart have no time between them. A jump counts 0 m along the route.
 * - A gap in the recording counts as the straight line across it.
 * - Fewer than two points left (a short route, a route near the door, or no believable hop at all): an empty list, which callers store as "no route".
 *
 * Call it on the points BEFORE the decoder thins them (a thinned hop of 22 s hides a wrong first fix), and for a route that is already stored on what is
 * stored. The points that stay are untouched. Not idempotent on purpose: a second pass cuts another 200 m, so `activity.route_trimmed` makes it run once.
 * A constant, not a setting. Pure: no clock, no I/O, nothing is logged.
 */
object RouteTrim {
    const val CUT_METRES = 200.0
    const val JUMP_METRES_PER_SECOND = 50.0
    const val JUMP_SPEED_FACTOR = 3.0
    private const val EARTH_RADIUS_METRES = 6_371_000.0
    private const val MILLIS_PER_SECOND = 1000.0

    fun trim(points: List<RoutePoint>, doubtfulEnds: Boolean = false): List<RoutePoint> = keptIndexes(points, doubtfulEnds).map { points[it] }

    /**
     * The indexes of [points] that [trim] keeps, in order; for a caller that holds another point type (the decoder's) next to these.
     * [doubtfulEnds]: the points are an already thinned route (no FIT file to cut from), where a hop of 20 s or more hides a wrong first or last fix:
     * the first two and the last two points all count as the door.
     */
    fun keptIndexes(points: List<RoutePoint>, doubtfulEnds: Boolean = false): List<Int> {
        val n = points.size
        if (n < 2) return emptyList()
        val maxSpeed = points.mapNotNull { it.speedMps }.filter { it > 0.0 }.maxOrNull()
        val limit = if (maxSpeed == null) JUMP_METRES_PER_SECOND else min(JUMP_METRES_PER_SECOND, JUMP_SPEED_FACTOR * maxSpeed)
        val jump = BooleanArray(n - 1)
        val along = DoubleArray(n)
        for (i in 1 until n) {
            val metres = distance(points[i - 1], points[i])
            val seconds = Duration.between(points[i - 1].timestamp, points[i].timestamp).toMillis() / MILLIS_PER_SECOND
            jump[i - 1] = metres > 0.0 && (seconds <= 0.0 || metres / seconds > limit)
            along[i] = along[i - 1] + if (jump[i - 1]) 0.0 else metres
        }
        val firstAnchor = (0 until n - 1).firstOrNull { !jump[it] } ?: return emptyList()
        val lastAnchor = (n - 1 downTo 1).first { !jump[it - 1] }
        val total = along[n - 1]
        val doors = sortedSetOf<Int>()
        doors += 0..firstAnchor
        doors += lastAnchor until n
        // A wrong position is often recorded twice: the pair is no jump, so the anchor stops at the wrong place. Whatever comes right after a jump
        // within the first 200 m along the route (and, mirrored, right before one within the last 200 m) is a door too: in doubt, all of them count.
        for (i in 1 until n) if (jump[i - 1] && along[i] < CUT_METRES) doors += i
        for (i in 0 until n - 1) if (jump[i] && total - along[i] < CUT_METRES) doors += i
        if (doubtfulEnds) doors += listOf(0, 1, n - 2, n - 1)
        return (0 until n).filter { i ->
            along[i] >= CUT_METRES && total - along[i] >= CUT_METRES && doors.all { distance(points[i], points[it]) >= CUT_METRES }
        }.let { if (it.size < 2) emptyList() else it }
    }

    private fun distance(a: RoutePoint, b: RoutePoint): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_METRES * asin(min(1.0, sqrt(h)))
    }
}
