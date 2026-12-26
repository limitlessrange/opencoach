package dev.opencoach.app.garmin

import dev.opencoach.core.model.RoutePoint
import dev.opencoach.core.route.RouteTrim
import dev.opencoach.core.sync.port.RouteDecoder
import dev.opencoach.garmin.fit.FitRouteDecoder
import org.springframework.stereotype.Component

/**
 * Maps the garmin-client route decoder to the core port; the Garmin type never reaches core. The points it returns are already cut at both ends
 * (ADR 0046 section 2.4): the cut runs on every positioned record, before the decoder thins them to 500, so the repository stores what it gets.
 */
@Component
class FitRouteDecoderAdapter : RouteDecoder {
    override fun decode(fit: ByteArray): List<RoutePoint> = toCore(fit)

    companion object {
        fun toCore(fit: ByteArray): List<RoutePoint> = FitRouteDecoder.decode(fit) { all ->
            val kept = RouteTrim.keptIndexes(all.map { RoutePoint(it.timestamp, it.lat, it.lon, it.bpm, it.speedMps) })
            kept.map { all[it] }
        }.map { RoutePoint(it.timestamp, it.lat, it.lon, it.bpm, it.speedMps) }
    }
}
