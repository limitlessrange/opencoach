package dev.opencoach.app.garmin

import dev.opencoach.app.support.GpsRecord
import dev.opencoach.app.support.gpsFitFile
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.hypot

/**
 * ADR 0046 section 2.4: the route decoder hands over points that are cut, and the cut runs on every record, before they are thinned to 500. The
 * records are one second apart (the FIT writer of the tests), so a 3 hour workout is 10 800 of them and the decoder keeps one in 22.
 */
class FitRouteDecoderAdapterTest {

    private val metre = 1.0 / 111_194.9266
    private val lat0 = 52.0
    private val lon0 = 5.0

    private fun north(metres: Double, east: Double = 0.0) = GpsRecord(lat0 + metres * metre, lon0 + east * metre / cos(Math.toRadians(lat0)), 120)

    private fun metresBetween(lat: Double, lon: Double, northM: Double, eastM: Double): Double =
        hypot((lat - lat0) / metre - northM, (lon - lon0) / metre * cos(Math.toRadians(lat0)) - eastM)

    @Test
    fun `a wrong first and last fix on a 3 hour workout leave no point within 200 m of the real start and end, and at most 500 points`() {
        // 1 000 m east of the door in the first second, then 3.7 m/s due north for 10 798 s, then 1 000 m west of the end in the last second.
        // At one point per 22 s the hop from the wrong fix to the next kept point is 46 m/s, which a cut AFTER the thinning believes.
        val run = (0 until 10_798).map { north(it * 3.7) }
        val endNorth = 10_797 * 3.7
        val records = listOf(north(0.0, 1_000.0)) + run + listOf(north(endNorth, -1_000.0))

        val points = FitRouteDecoderAdapter.toCore(gpsFitFile(records = records))

        assertThat(points.size).isBetween(2, 500)
        val closestToStart = points.minOf { metresBetween(it.lat, it.lon, 0.0, 0.0) }
        val closestToEnd = points.minOf { metresBetween(it.lat, it.lon, endNorth, 0.0) }
        assertThat(closestToStart).describedAs("metres from the real start").isGreaterThanOrEqualTo(200.0)
        assertThat(closestToEnd).describedAs("metres from the real end").isGreaterThanOrEqualTo(200.0)
        assertThat(points.minOf { metresBetween(it.lat, it.lon, 0.0, 1_000.0) }).describedAs("metres from the wrong first fix").isGreaterThanOrEqualTo(200.0)
    }

    @Test
    fun `a file that stays within 200 m of the door, 380 m of walking to the car and back, is no route`() {
        val records = (0 until 96).map { north(it * 2.0) } + (0 until 96).map { north(190.0 - it * 2.0) }

        assertThat(FitRouteDecoderAdapter.toCore(gpsFitFile(records = records))).isEmpty()
    }
}
