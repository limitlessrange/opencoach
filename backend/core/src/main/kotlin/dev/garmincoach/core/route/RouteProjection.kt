package dev.garmincoach.core.route

import dev.garmincoach.core.dashboard.Rounding
import dev.garmincoach.core.model.RoutePoint
import dev.garmincoach.core.workout.HeartRateZoneRow
import java.time.Duration
import java.time.Instant
import kotlin.math.cos

/** One projected point (ADR 0009 §7): metres from the bounding box's south-west corner, no coordinates. */
data class RouteMapPoint(val x: Double, val y: Double, val t: Int, val bpm: Int?, val zone: Int?, val speedMps: Double?)

/** ADR 0009 §7 `Route`. */
data class Route(val pointCount: Int, val widthMeters: Double, val heightMeters: Double, val points: List<RouteMapPoint>)

/** Read-time projection of stored lat/lon into relative metres (ADR 0009 §6). Pure. */
object RouteProjection {
    private const val EARTH_RADIUS_M = 6_371_000.0
    private const val METRES_PER_DEGREE = EARTH_RADIUS_M * Math.PI / 180.0
    private const val ZONES = 5

    /** Null when fewer than two points. [zones] is the ADR 0007 zone row (floors for zones 1..5), if any. */
    fun project(points: List<RoutePoint>, startTime: Instant, zones: HeartRateZoneRow?): Route? {
        if (points.size < 2) return null
        val latMin = points.minOf { it.lat }
        val latMax = points.maxOf { it.lat }
        val lonMin = points.minOf { it.lon }
        val lonMax = points.maxOf { it.lon }
        val lonScale = cos(Math.toRadians((latMin + latMax) / 2)) * METRES_PER_DEGREE
        return Route(
            pointCount = points.size,
            widthMeters = Rounding.round((lonMax - lonMin) * lonScale, 1),
            heightMeters = Rounding.round((latMax - latMin) * METRES_PER_DEGREE, 1),
            points = points.map {
                RouteMapPoint(
                    x = Rounding.round((it.lon - lonMin) * lonScale, 1),
                    y = Rounding.round((it.lat - latMin) * METRES_PER_DEGREE, 1),
                    t = Duration.between(startTime, it.timestamp).seconds.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
                    bpm = it.bpm,
                    zone = zone(it.bpm, zones),
                    speedMps = it.speedMps?.let { s -> Rounding.round(s, 2) },
                )
            },
        )
    }

    /** Highest i in 1..5 with `floor_i <= bpm`; 0 below zone 1; null without bpm or zone row. */
    fun zone(bpm: Int?, zones: HeartRateZoneRow?): Int? {
        if (bpm == null || zones == null) return null
        return (ZONES downTo 1).firstOrNull { i -> zones.floors.getOrNull(i - 1)?.let { it <= bpm } == true } ?: 0
    }
}
