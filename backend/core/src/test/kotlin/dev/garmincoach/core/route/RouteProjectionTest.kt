package dev.garmincoach.core.route

import dev.garmincoach.core.model.RoutePoint
import dev.garmincoach.core.workout.HeartRateZoneRow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

class RouteProjectionTest {
    private val start = Instant.parse("2026-11-16T06:30:00Z")
    private fun p(sec: Long, lat: Double, lon: Double, bpm: Int? = null, speed: Double? = null) =
        RoutePoint(start.plusSeconds(sec), lat, lon, bpm, speed)

    @Test
    fun `projects a small box on the equator to hand-computed metres`() {
        // phi0 = 0, so cos = 1. One degree = 6371000 * pi / 180 = 111194.9266 m.
        // dLon = 0.01 deg -> 1111.949266 -> 1111.9; dLat = 0.02 deg -> 2223.898532 -> 2223.9
        val route = checkNotNull(
            RouteProjection.project(listOf(p(10, -0.01, 0.0), p(20, 0.01, 0.01), p(30, 0.0, 0.005)), start, null),
        )

        assertThat(route.pointCount).isEqualTo(3)
        assertThat(route.widthMeters).isEqualTo(1111.9)
        assertThat(route.heightMeters).isEqualTo(2223.9)
        assertThat(route.points.map { it.x }).containsExactly(0.0, 1111.9, 556.0) // 555.974633 -> 556.0
        assertThat(route.points.map { it.y }).containsExactly(0.0, 2223.9, 1111.9)
    }

    @Test
    fun `x is scaled by the cosine of the mid latitude and t counts seconds from the start`() {
        // lat 60 and 60.02 -> phi0 = 60.01 deg, cos = 0.49985...; dLon 0.01 deg -> 1111.949266 * cos(60.01 deg)
        val route = checkNotNull(RouteProjection.project(listOf(p(0, 60.0, 10.0), p(95, 60.02, 10.01)), start, null))

        val expectedWidth = 0.01 * (6371000.0 * Math.PI / 180) * Math.cos(Math.toRadians(60.01))
        assertThat(route.widthMeters).isEqualTo(Math.round(expectedWidth * 10) / 10.0)
        assertThat(route.widthMeters).isEqualTo(555.8)
        assertThat(route.heightMeters).isEqualTo(2223.9)
        assertThat(route.points.map { it.t }).containsExactly(0, 95)
    }

    @Test
    fun `fewer than two points is no route`() {
        assertThat(RouteProjection.project(emptyList(), start, null)).isNull()
        assertThat(RouteProjection.project(listOf(p(0, 1.0, 1.0)), start, null)).isNull()
    }

    @Test
    fun `zone is the highest zone whose floor the heart rate reaches, 0 below zone 1, null without bpm or zone row`() {
        val zones = HeartRateZoneRow("DEFAULT", listOf(100, 120, 140, 160, 180))

        assertThat(RouteProjection.zone(99, zones)).isEqualTo(0)
        assertThat(RouteProjection.zone(100, zones)).isEqualTo(1)
        assertThat(RouteProjection.zone(139, zones)).isEqualTo(2)
        assertThat(RouteProjection.zone(140, zones)).isEqualTo(3)
        assertThat(RouteProjection.zone(200, zones)).isEqualTo(5)
        assertThat(RouteProjection.zone(null, zones)).isNull()
        assertThat(RouteProjection.zone(150, null)).isNull()
    }

    @Test
    fun `a null floor is skipped and points carry zone, bpm and speed or null`() {
        val zones = HeartRateZoneRow("RUNNING", listOf(100, null, 140, null, null))
        val route = checkNotNull(
            RouteProjection.project(listOf(p(0, 0.0, 0.0, bpm = 150, speed = 2.5), p(1, 0.0, 0.001)), start, zones),
        )

        assertThat(route.points[0].zone).isEqualTo(3)
        assertThat(route.points[0].bpm).isEqualTo(150)
        assertThat(route.points[0].speedMps).isEqualTo(2.5)
        assertThat(route.points[1].zone).isNull()
        assertThat(route.points[1].bpm).isNull()
        assertThat(route.points[1].speedMps).isNull()
    }
}
