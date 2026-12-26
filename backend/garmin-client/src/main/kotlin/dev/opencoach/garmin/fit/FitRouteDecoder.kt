package dev.opencoach.garmin.fit

import com.garmin.fit.Decode
import com.garmin.fit.FitRuntimeException
import com.garmin.fit.MesgBroadcaster
import com.garmin.fit.RecordMesgListener
import dev.opencoach.garmin.GarminApiException
import java.io.ByteArrayInputStream
import java.time.Instant

/** One positioned `record` message. Coordinates are degrees and must never be logged or put into an exception. */
data class RoutePoint(
    val timestamp: Instant,
    val lat: Double,
    val lon: Double,
    val bpm: Int?,
    val speedMps: Double?,
) {
    /** Without coordinates: a stray `"$point"` in a log line or an assertion message must not leak them. */
    override fun toString() = "RoutePoint(timestamp=$timestamp)"
}

object FitRouteDecoder {
    const val MAX_POINTS = 500
    private const val SEMICIRCLE_DEGREES = 180.0 / 2147483648.0 // 180 / 2^31

    /**
     * Positioned `record` messages in file order, downsampled to at most [MAX_POINTS]; empty when fewer than two
     * records carry a valid position. [beforeThinning] sees every positioned record (not the thinned ones) and returns the ones to keep, in order; the
     * caller's privacy cut (ADR 0046 section 2.4) runs there, because a hop of one thinned stride hides a wrong first fix. Fewer than two left: empty.
     */
    fun decode(fit: ByteArray, beforeThinning: (List<RoutePoint>) -> List<RoutePoint> = { it }): List<RoutePoint> {
        val points = ArrayList<RoutePoint>()
        try {
            // Decode keeps state between calls, so each check and the read get their own instance.
            if (!Decode().isFileFit(ByteArrayInputStream(fit)) || !Decode().checkFileIntegrity(ByteArrayInputStream(fit))) {
                throw GarminApiException.InvalidResponse("FIT file failed the integrity check")
            }
            val decode = Decode()
            val broadcaster = MesgBroadcaster(decode)
            broadcaster.addListener(
                RecordMesgListener { record ->
                    val timestamp = record.timestamp
                    val semiLat = record.positionLat
                    val semiLon = record.positionLong
                    if (timestamp == null || semiLat == null || semiLon == null) return@RecordMesgListener
                    val lat = semiLat * SEMICIRCLE_DEGREES
                    val lon = semiLon * SEMICIRCLE_DEGREES
                    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@RecordMesgListener
                    points += RoutePoint(
                        timestamp = timestamp.date.toInstant(),
                        lat = lat,
                        lon = lon,
                        bpm = record.heartRate?.toInt(),
                        speedMps = (record.enhancedSpeed ?: record.speed)?.toDouble(),
                    )
                },
            )
            decode.read(ByteArrayInputStream(fit), broadcaster, broadcaster)
        } catch (e: FitRuntimeException) {
            throw GarminApiException.InvalidResponse("FIT file cannot be decoded", e)
        }
        if (points.size < 2) return emptyList()
        val kept = beforeThinning(points)
        return if (kept.size < 2) emptyList() else downsample(kept)
    }

    /** Stride k = ceil(n / 500), indexes 0, k, 2k, ... plus the last; the last replaces the final stride point when the cap would be exceeded. */
    private fun downsample(points: List<RoutePoint>): List<RoutePoint> {
        val n = points.size
        if (n <= MAX_POINTS) return points
        val k = (n + MAX_POINTS - 1) / MAX_POINTS
        val indexes = (0 until n step k).toMutableList()
        if (indexes.last() != n - 1) {
            if (indexes.size >= MAX_POINTS) indexes[indexes.size - 1] = n - 1 else indexes += n - 1
        }
        return indexes.map { points[it] }
    }
}
