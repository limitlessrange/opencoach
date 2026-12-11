package dev.garmincoach.garmin.fit

import dev.garmincoach.garmin.GarminApiException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Instant

class FitTest {
    @TempDir
    lateinit var dir: Path

    private val t0 = Instant.parse("2026-11-16T06:30:00Z")

    private fun at(seconds: Long) = t0.plusSeconds(seconds)

    @Test
    fun `zip to samples round trip`() {
        val fit = buildFit(dir, listOf(60, 61, 63, 62, 64).mapIndexed { i, bpm -> TestRecord(at(i.toLong()), bpm) })
        val archive = zip("notes.txt" to "hello".toByteArray(), "21000000001_ACTIVITY.FIT" to fit)

        val extracted = ActivityArchive.extractFit(archive)
        val samples = FitHeartRateDecoder.decode(extracted)

        assertThat(extracted).isEqualTo(fit)
        assertThat(samples).containsExactly(
            HeartRateSamplePoint(at(0), 60),
            HeartRateSamplePoint(at(1), 61),
            HeartRateSamplePoint(at(2), 63),
            HeartRateSamplePoint(at(3), 62),
            HeartRateSamplePoint(at(4), 64),
        )
    }

    @Test
    fun `records are sorted, deduplicated by last value and need a heart rate`() {
        val fit = buildFit(
            dir,
            listOf(
                TestRecord(at(2), 70),
                TestRecord(at(0), 60),
                TestRecord(at(1), null),
                TestRecord(at(2), 72),
            ),
        )

        assertThat(FitHeartRateDecoder.decode(fit))
            .containsExactly(HeartRateSamplePoint(at(0), 60), HeartRateSamplePoint(at(2), 72))
    }

    @Test
    fun `a raw FIT file is returned unchanged`() {
        val fit = buildFit(dir, listOf(TestRecord(at(0), 55)))
        assertThat(ActivityArchive.extractFit(fit)).isSameAs(fit)
    }

    @Test
    fun `zip without a fit entry is invalid`() {
        assertThatThrownBy { ActivityArchive.extractFit(zip("readme.txt" to "x".toByteArray())) }
            .isInstanceOf(GarminApiException.InvalidResponse::class.java)
    }

    @Test
    fun `bytes that are neither zip nor fit are invalid`() {
        assertThatThrownBy { ActivityArchive.extractFit("<html>nope</html>".toByteArray()) }
            .isInstanceOf(GarminApiException.InvalidResponse::class.java)
    }

    @Test
    fun `corrupt FIT data is an invalid response`() {
        val fit = buildFit(dir, listOf(TestRecord(at(0), 60), TestRecord(at(1), 61)))
        val truncated = fit.copyOf(fit.size - 6)
        val garbled = fit.copyOf().also { it[it.size - 4] = (it[it.size - 4] + 1).toByte() }

        assertThatThrownBy { FitHeartRateDecoder.decode(truncated) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
        assertThatThrownBy { FitHeartRateDecoder.decode(garbled) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
        assertThatThrownBy { FitHeartRateDecoder.decode(ByteArray(0)) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
    }
}
