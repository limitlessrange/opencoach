package dev.opencoach.garmin.fit

import dev.opencoach.garmin.GarminApiException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Instant

class FitRouteDecoderTest {
    @TempDir
    lateinit var dir: Path

    private val t0 = Instant.parse("2026-11-16T06:30:00Z")
    private fun at(s: Long) = t0.plusSeconds(s)
    private val tol = within(1e-6)

    private fun walk(n: Int) = (0 until n).map { TestGpsRecord(at(it.toLong()), 52.0 + it * 1e-5, 4.0 + it * 1e-5, bpm = 100 + it % 50) }

    @Test
    fun `semicircles become degrees and heart rate and speed are carried`() {
        val fit = buildGpsFit(
            dir,
            listOf(
                TestGpsRecord(at(0), 52.5, 4.25, bpm = 90, speed = 2.5),
                TestGpsRecord(at(5), -33.75, -70.5, bpm = null, speed = 2.5, enhancedSpeed = 3.5),
            ),
        )

        val points = FitRouteDecoder.decode(fit)

        assertThat(points).hasSize(2)
        assertThat(points[0].lat).isCloseTo(52.5, tol)
        assertThat(points[0].lon).isCloseTo(4.25, tol)
        assertThat(points[0].timestamp).isEqualTo(at(0))
        assertThat(points[0].bpm).isEqualTo(90)
        assertThat(points[0].speedMps).isCloseTo(2.5, tol)
        assertThat(points[1].lat).isCloseTo(-33.75, tol)
        assertThat(points[1].lon).isCloseTo(-70.5, tol)
        assertThat(points[1].bpm).isNull()
        assertThat(points[1].speedMps).describedAs("enhanced speed wins over speed").isCloseTo(3.5, tol)
    }

    @Test
    fun `records without a position are skipped`() {
        val fit = buildGpsFit(
            dir,
            listOf(
                TestGpsRecord(at(0), 52.0, 4.0),
                TestGpsRecord(at(1), null, null, bpm = 80),
                TestGpsRecord(at(2), 52.0, null),
                TestGpsRecord(at(3), 52.1, 4.1),
            ),
        )

        assertThat(FitRouteDecoder.decode(fit).map { it.timestamp }).containsExactly(at(0), at(3))
    }

    @Test
    fun `a file without any position has no route`() {
        val fit = buildFit(dir, listOf(TestRecord(at(0), 60), TestRecord(at(1), 61)))
        assertThat(FitRouteDecoder.decode(fit)).isEmpty()
    }

    @Test
    fun `a single positioned record has no route`() {
        val fit = buildGpsFit(dir, listOf(TestGpsRecord(at(0), 52.0, 4.0), TestGpsRecord(at(1), null, null)))
        assertThat(FitRouteDecoder.decode(fit)).isEmpty()
    }

    @Test
    fun `the hook before the thinning sees every positioned record and what it keeps is what gets thinned`() {
        var seen = -1
        val points = FitRouteDecoder.decode(buildGpsFit(dir, walk(1200))) { all ->
            seen = all.size
            all.drop(100) // 1 100 left: stride 3, 367 points plus the last
        }

        assertThat(seen).describedAs("the hook gets all 1 200 records, not the thinned 400").isEqualTo(1200)
        assertThat(points.first().timestamp).isEqualTo(at(100))
        assertThat(points.last().timestamp).isEqualTo(at(1199))
        assertThat(points.size).isLessThanOrEqualTo(500)
    }

    @Test
    fun `a hook that leaves fewer than two points gives an empty route`() {
        assertThat(FitRouteDecoder.decode(buildGpsFit(dir, walk(50))) { it.take(1) }).isEmpty()
    }

    @Test
    fun `up to 500 points are kept as they are`() {
        assertThat(FitRouteDecoder.decode(buildGpsFit(dir, walk(500)))).hasSize(500)
    }

    @Test
    fun `more than 500 points are downsampled by stride and keep first and last`() {
        val points = FitRouteDecoder.decode(buildGpsFit(dir, walk(1203))) // k = 3: 0,3,...,1200 (401 points) + last 1202

        assertThat(points).hasSize(402)
        assertThat(points.first().timestamp).isEqualTo(at(0))
        assertThat(points[1].timestamp).isEqualTo(at(3))
        assertThat(points.last().timestamp).isEqualTo(at(1202))
    }

    @Test
    fun `the cap of 500 holds when the stride points plus the last would be 501`() {
        val points = FitRouteDecoder.decode(buildGpsFit(dir, walk(1000))) // k = 2: 500 stride points, last index 999 is odd

        assertThat(points).hasSize(500)
        assertThat(points.first().timestamp).isEqualTo(at(0))
        assertThat(points.last().timestamp).isEqualTo(at(999))
    }

    @Test
    fun `a route point prints without its coordinates`() {
        val point = FitRouteDecoder.decode(buildGpsFit(dir, listOf(TestGpsRecord(at(0), 52.5, 4.25), TestGpsRecord(at(1), 52.6, 4.35)))).first()

        assertThat(point.toString()).doesNotContain("52.5", "4.25", "lat", "lon")
    }

    @Test
    fun `corrupt FIT data is an invalid response`() {
        val fit = buildGpsFit(dir, walk(5))
        val truncated = fit.copyOf(fit.size - 6)

        assertThatThrownBy { FitRouteDecoder.decode(truncated) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
        assertThatThrownBy { FitRouteDecoder.decode(ByteArray(0)) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
        assertThatThrownBy { FitRouteDecoder.decode("<html>".toByteArray()) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
    }
}
