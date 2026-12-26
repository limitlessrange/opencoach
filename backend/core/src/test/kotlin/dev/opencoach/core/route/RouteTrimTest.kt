package dev.opencoach.core.route

import dev.opencoach.core.model.RoutePoint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.math.cos

/** ADR 0046 section 2.4. Positions are metres along a meridian (or around a square) at 2 m/s, so no hop is a GPS jump unless a test makes one. */
class RouteTrimTest {
    private val start = Instant.parse("2026-11-16T06:30:00Z")
    private val metre = Math.toDegrees(1.0 / 6_371_000.0)

    private fun north(metres: Double, bpm: Int? = 140) =
        RoutePoint(start.plusMillis((metres * 500).toLong()), 52.0 + metres * metre, 5.0, bpm, 2.0)

    private fun walk(vararg metres: Double) = metres.map { north(it) }

    private fun metresOf(p: RoutePoint) = (p.lat - 52.0) / metre

    @Test
    fun `a straight 450 m route keeps only the points between 200 m from each end`() {
        val kept = RouteTrim.trim(walk(0.0, 100.0, 210.0, 240.0, 350.0, 450.0))

        assertThat(kept.map { Math.round(metresOf(it)) }).containsExactly(210L, 240L)
    }

    @Test
    fun `a route of 399 m is no route and one of 401 m with a point on each side of the middle keeps those two`() {
        assertThat(RouteTrim.trim(walk(0.0, 100.0, 199.4, 199.6, 300.0, 399.0))).isEmpty()

        val kept = RouteTrim.trim(walk(0.0, 100.0, 200.4, 200.6, 300.0, 401.0))
        assertThat(kept.map { Math.round(metresOf(it) * 10) }).containsExactly(2004L, 2006L)
    }

    @Test
    fun `the cut never falls inside a pair so a point at 199 m goes and the next one at 250 m stays`() {
        val kept = RouteTrim.trim(walk(0.0, 199.0, 250.0, 700.0, 801.0, 1000.0))

        // 199 m from the start and 250 m: the pair (199, 250) is not cut in the middle, the point at 199 m goes whole; at the end 801 m has 199 m to go.
        assertThat(kept.map { Math.round(metresOf(it)) }).containsExactly(250L, 700L)
    }

    @Test
    fun `a gap in the recording counts as the straight line across it`() {
        // The recording paused 10 minutes at 100 m and went on 300 m further: the second point is 300 m from the start, so the first one goes alone.
        val before = north(0.0)
        val afterGap = RoutePoint(start.plusSeconds(700), 52.0 + 300 * metre, 5.0, 150, 2.0)
        val rest = listOf(500.0, 700.0, 910.0).map { m ->
            RoutePoint(start.plusSeconds(700 + ((m - 300) * 0.5).toLong()), 52.0 + m * metre, 5.0, 150, 2.0)
        }

        val kept = RouteTrim.trim(listOf(before, afterGap) + rest)

        assertThat(kept.map { Math.round(metresOf(it)) }).containsExactly(300L, 500L, 700L)
    }

    @Test
    fun `a hop faster than 50 m per second is a GPS jump and counts as 0 m`() {
        val walkBefore = listOf(north(0.0), north(100.0), north(250.0))
        // 1 000 m in 5 s = 200 m/s, 250 m along the route: a jump in the middle (not within the first 200 m) is no door
        val jumped = RoutePoint(start.plusSeconds(130), 52.0 + 1_250 * metre, 5.0, 140, 2.0)
        val after = (1..12).map { i -> RoutePoint(start.plusSeconds(130L + i * 50), 52.0 + (1_250 + i * 60) * metre, 5.0, 140, 1.2) }

        val kept = RouteTrim.trim(walkBefore + jumped + after)

        // With the rule the route is 970 m long (250 m before the jump, 720 m after it): the points at 250 m to 770 m along stay: the one at 250 m,
        // the jumped one and after[0] to after[7]. Without it the route would be 1 970 m and the points kept would be quite different.
        assertThat(kept.first().lat).isEqualTo(walkBefore[2].lat)
        assertThat(kept.last().lat).isEqualTo(after[7].lat)
        assertThat(kept).hasSize(10)
    }

    @Test
    fun `two points are never a route`() {
        assertThat(RouteTrim.trim(walk(0.0, 1_000.0))).isEmpty()
        assertThat(RouteTrim.trim(walk(0.0))).isEmpty()
        assertThat(RouteTrim.trim(emptyList())).isEmpty()
    }

    @Test
    fun `a loop is cut on both sides of its door`() {
        // A square of 4 x 990 m, a point every 90 m, back at the start: 44 hops.
        val latStep = 90 * metre
        val lonStep = 90 * metre / cos(Math.toRadians(52.0))
        val corners = listOf(0.0 to 1.0, 1.0 to 0.0, 0.0 to -1.0, -1.0 to 0.0)
        val loop = ArrayList<RoutePoint>()
        var lat = 52.0
        var lon = 5.0
        loop.add(RoutePoint(start, lat, lon, 140, 2.0))
        var seconds = 0L
        for ((dLon, dLat) in corners) {
            repeat(11) {
                lat += dLat * latStep
                lon += dLon * lonStep
                seconds += 45
                loop.add(RoutePoint(start.plusSeconds(seconds), lat, lon, 140, 2.0))
            }
        }
        assertThat(loop).hasSize(45)

        val kept = RouteTrim.trim(loop)

        // along = 0, 90, 180, 270 ... 3 960: 270 is the first point of 200 m or more, 3 690 the last one with 270 m to go (3 780 has 180).
        assertThat(kept).hasSize(39)
        assertThat(kept.first()).isEqualTo(loop[3])
        assertThat(kept.last()).isEqualTo(loop[41])
    }

    @Test
    fun `what stays is untouched, the first point simply has a later t`() {
        val all = walk(0.0, 100.0, 210.0, 240.0, 350.0, 450.0)

        val kept = RouteTrim.trim(all)

        assertThat(kept[0]).isEqualTo(all[2])
        assertThat(kept[1]).isEqualTo(all[3])
        assertThat(kept[0].timestamp).isAfter(all[0].timestamp)
        assertThat(kept.map { it.bpm }).containsOnly(140)
    }

    // --- ADR 0046 section 2.4, the straight-line rule: no kept point within 200 m of the door, however the time at the door was spent ---

    private val doorLat = 52.0
    private val doorLon = 5.0

    private fun at(northM: Double, eastM: Double, seconds: Long, speed: Double? = 3.0) = RoutePoint(
        start.plusSeconds(seconds), doorLat + northM * metre, doorLon + eastM * metre / cos(Math.toRadians(doorLat)), 140, speed,
    )

    private fun metresBetween(a: RoutePoint, b: RoutePoint): Double {
        val dNorth = (a.lat - b.lat) / metre
        val dEast = (a.lon - b.lon) / metre * cos(Math.toRadians(doorLat))
        return Math.hypot(dNorth, dEast)
    }

    /** A run of [count] points north from [fromNorth], [step] m and [every] seconds apart, starting at second [fromSecond]. */
    private fun run(fromNorth: Double, count: Int, step: Double, every: Long, fromSecond: Long, speed: Double? = 3.0) =
        (0 until count).map { at(fromNorth + it * step, 0.0, fromSecond + it * every, speed) }

    private fun assertNothingNear(kept: List<RoutePoint>, door: RoutePoint) {
        assertThat(kept).isNotEmpty()
        assertThat(kept.minOf { metresBetween(it, door) }).isGreaterThanOrEqualTo(200.0)
    }

    @Test
    fun `ten minutes of GPS drift at the door leave no point within 200 m of it`() {
        // 600 s, 0.5 m per second to and fro: 300 m of "distance" in 5 m of space, with no speed recorded; then a real run north.
        val drift = (0 until 600).map { at(0.0, if (it % 2 == 0) 0.0 else 0.5, it.toLong(), null) }
        val go = run(15.0, 120, 10.0, 3, 600, null)

        val kept = RouteTrim.trim(drift + go)

        assertNothingNear(kept, drift.first())
        assertThat(kept.first()).isEqualTo(go[19]) // 205 m north: the first point of 200 m or more from the door
    }

    @Test
    fun `ten minutes of GPS drift at the door at the end leave no point within 200 m of it either`() {
        val come = run(0.0, 120, 10.0, 3, 0, null)
        val drift = (0 until 600).map { at(1_195.0, if (it % 2 == 0) 0.0 else 0.5, 360L + it, null) }

        val kept = RouteTrim.trim(come + drift)

        assertNothingNear(kept, drift.last())
    }

    @Test
    fun `a workout in the garden has no route at all`() {
        // 30 minutes on a circle of 40 m at 2 m/s: 3 600 m along, never 200 m from the door.
        val laps = (0 until 1_800).map {
            val angle = it * 2.0 / 40.0
            at(40 * Math.sin(angle), 40 * Math.cos(angle), it.toLong(), 2.0)
        }

        assertThat(RouteTrim.trim(laps)).isEmpty()
    }

    @Test
    fun `a wrong first fix on a long workout at one point per 22 s hides the real door as well as the wrong fix`() {
        // The decoder thins a 3 h workout to one point per 22 s; the first fix is 3 km east of where the run begins.
        val wrong = at(0.0, 3_000.0, 0)
        val real = run(0.0, 120, 66.0, 22, 22)

        val kept = RouteTrim.trim(listOf(wrong) + real)

        assertNothingNear(kept, real.first())
        assertThat(kept.first()).isEqualTo(real[4]) // 4 x 66 m = 264 m from the real door: the first point of 200 m or more
    }

    @Test
    fun `a wrong last fix hides the real end as well`() {
        val real = run(0.0, 120, 66.0, 22, 0)
        val wrong = at(0.0, -3_000.0, 120L * 22)

        val kept = RouteTrim.trim(real + wrong)

        assertNothingNear(kept, real.last())
        assertThat(kept.last()).isEqualTo(real[115])
    }

    @Test
    fun `a first hop over three times the fastest recorded speed is doubtful even when it is under 50 m per second`() {
        // 13 m/s from the first to the second point while the workout never records more than 3 m/s.
        val wrong = at(0.0, 400.0, 0)
        val real = run(0.0, 100, 30.0, 10, 30)

        val kept = RouteTrim.trim(listOf(wrong) + real)

        assertNothingNear(kept, real.first())
        assertThat(kept.first()).isEqualTo(real[7]) // 210 m from the real door
    }

    @Test
    fun `without recorded speeds a hop under 50 m per second is believed`() {
        val first = at(0.0, 400.0, 0, null)
        val real = run(0.0, 100, 30.0, 10, 30, null)

        val kept = RouteTrim.trim(listOf(first) + real)

        // 400 m in 30 s = 13 m/s: believed, the first point is the door and the second one is 400 m from it, so it is the first that is kept.
        assertThat(kept.first()).isEqualTo(real.first())
    }

    @Test
    fun `a loop that passes the door halfway has a gap there`() {
        // 1.5 km north, 1.5 km back past the door (to 20 m east of it) and 1.5 km on to the south; points 30 m and 10 s apart.
        val out = (0..50).map { at(it * 30.0, 0.0, it * 10L) }
        val back = (1..50).map { at(1_500.0 - it * 30.0, 20.0, (50 + it) * 10L) }
        val onSouth = (1..50).map { at(-it * 30.0, 20.0, (100 + it) * 10L) }

        val kept = RouteTrim.trim(out + back + onSouth)
        val door = out.first()

        assertThat(kept.minOf { metresBetween(it, door) }).isGreaterThanOrEqualTo(200.0)
        assertThat(kept.map { it.timestamp.epochSecond - start.epochSecond }).anyMatch { it < 500 }
        assertThat(kept.map { it.timestamp.epochSecond - start.epochSecond }).anyMatch { it > 1_100 }
        // The points around the door at about second 1 000 (seconds 940 to 1 060) are not stored: a gap of about 2 x 200 m.
        assertThat(kept.map { it.timestamp.epochSecond - start.epochSecond }.filter { it in 940..1_060 }).isEmpty()
    }

    @Test
    fun `a track without a single believable hop is no route`() {
        val teleporting = (0 until 10).map { at(it * 5_000.0, 0.0, it.toLong(), null) }

        assertThat(RouteTrim.trim(teleporting)).isEmpty()
    }

    @Test
    fun `a wrong first fix recorded twice, a jump and ten minutes of drift at the door leave nothing within 200 m of the door`() {
        // Two equal positions are 0 m apart: no jump between them, so the first one alone would be the anchor and the door would never be a candidate.
        val wrong = listOf(at(0.0, 3_000.0, 0), at(0.0, 3_000.0, 1))
        val drift = (0 until 600).map { at(0.0, if (it % 2 == 0) 0.0 else 0.5, 2L + it, null) }
        val go = run(15.0, 120, 10.0, 3, 602, null)

        val kept = RouteTrim.trim(wrong + drift + go)

        assertNothingNear(kept, drift.first())
    }

    @Test
    fun `three slowly moving wrong fixes, a jump and drift at the door leave nothing within 200 m of the door`() {
        val wrong = (0 until 3).map { at(0.0, 3_000.0 + it * 5.0, it * 10L) }
        val drift = (0 until 600).map { at(0.0, if (it % 2 == 0) 0.0 else 0.5, 30L + it, null) }
        val go = run(15.0, 120, 10.0, 3, 630, null)

        val kept = RouteTrim.trim(wrong + drift + go)

        assertNothingNear(kept, drift.first())
    }

    @Test
    fun `a wrong last fix recorded twice, drift at the real end and a jump leave nothing within 200 m of that end`() {
        val come = run(0.0, 120, 10.0, 3, 0, null)
        val drift = (0 until 600).map { at(1_195.0, if (it % 2 == 0) 0.0 else 0.5, 360L + it, null) }
        val wrong = listOf(at(0.0, -3_000.0, 960), at(0.0, -3_000.0, 961))

        val kept = RouteTrim.trim(come + drift + wrong)

        assertNothingNear(kept, drift.last())
    }

    @Test
    fun `a jump in the middle of the route is no door`() {
        val out = run(0.0, 40, 30.0, 10, 0)
        val jumped = (0 until 40).map { at(1_190.0 + 30.0 + it * 30.0 + 5_000.0, 0.0, 400L + it * 10, 3.0) }

        val kept = RouteTrim.trim(out + jumped)

        // Both halves keep their middle: the jump costs nothing at 1 170 m along the route.
        assertThat(kept.any { it.timestamp == out[39].timestamp }).isTrue()
        assertThat(kept.any { it.timestamp == jumped[0].timestamp }).isTrue()
    }

    private fun thinned(): Pair<RoutePoint, List<RoutePoint>> {
        // One point per 8 s at 10 m/s: hops up to 30 m/s are believed. The first fix is 230 m east of where the ride really begins: 28.75 m/s.
        val real = run(0.0, 60, 80.0, 8, 8, 10.0)
        return at(0.0, 230.0, 0, 10.0) to real
    }

    @Test
    fun `a thinned stored route with a wrong first fix keeps the door only when it is not cut as doubtful`() {
        val (wrong, real) = thinned()

        // A believed hop makes the wrong fix the anchor, and the real door is 230 m from it: stored. This is why a file is cut first.
        assertThat(RouteTrim.trim(listOf(wrong) + real).first()).isEqualTo(real.first())

        val kept = RouteTrim.trim(listOf(wrong) + real, doubtfulEnds = true)

        assertNothingNear(kept, real.first())
        assertThat(kept.first()).isEqualTo(real[3]) // 240 m from the real door
    }

    @Test
    fun `a thinned stored route with a wrong last fix keeps nothing near the real end when cut as doubtful`() {
        val real = run(0.0, 60, 80.0, 8, 0, 10.0)
        val wrong = at(59 * 80.0, 230.0, 60L * 8, 10.0)

        assertThat(RouteTrim.trim(real + wrong).last()).isEqualTo(real.last())

        val kept = RouteTrim.trim(real + wrong, doubtfulEnds = true)

        assertNothingNear(kept, real.last())
    }

    @Test
    fun `running it again cuts again, so the stored flag and not this function makes it once`() {
        val once = RouteTrim.trim((0..99).map { north(it * 30.0) }) // 2 970 m, a point every 30 m: 210 m to 2 760 m stay
        val twice = RouteTrim.trim(once)

        assertThat(once).hasSize(86)
        assertThat(twice.size).isLessThan(once.size)
    }
}
