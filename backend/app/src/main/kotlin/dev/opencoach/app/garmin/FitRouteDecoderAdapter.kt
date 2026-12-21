package dev.opencoach.app.garmin

import dev.opencoach.core.model.RoutePoint
import dev.opencoach.core.sync.port.RouteDecoder
import dev.opencoach.garmin.fit.FitRouteDecoder
import org.springframework.stereotype.Component

/** Maps the garmin-client route decoder to the core port; the Garmin type never reaches core. */
@Component
class FitRouteDecoderAdapter : RouteDecoder {
    override fun decode(fit: ByteArray): List<RoutePoint> = toCore(fit)

    companion object {
        fun toCore(fit: ByteArray): List<RoutePoint> =
            FitRouteDecoder.decode(fit).map { RoutePoint(it.timestamp, it.lat, it.lon, it.bpm, it.speedMps) }
    }
}
