package dev.garmincoach.core.weight

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.notify.FakeWeighIns
import dev.garmincoach.core.onboarding.GarminMode
import dev.garmincoach.core.port.GarminModes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0033 section 5.3: `canEnter` is open exactly while the mode is not CONNECTED; without a mode source it stays closed (CONNECTED). */
class WeightServiceCanEnterTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-05T09:00:00Z"), ZoneOffset.UTC)

    private fun canEnter(mode: GarminMode?): Boolean =
        WeightService(FakeWeighIns(), clock, ZoneOffset.UTC, modes = mode?.let { m -> GarminModes { m } }).trend(TEST_USER).canEnter

    @Test
    fun `canEnter is true for NONE and PENDING, false for CONNECTED and for a service without modes`() {
        assertThat(canEnter(GarminMode.NONE)).isTrue()
        assertThat(canEnter(GarminMode.PENDING)).isTrue()
        assertThat(canEnter(GarminMode.CONNECTED)).isFalse()
        assertThat(canEnter(null)).isFalse()
    }

    @Test
    fun `the pure trend never opens the field on its own, it agrees with the service without modes`() {
        val trend = WeightTrend.compute(emptyList(), LocalDate.parse("2026-12-05"), null, null)

        assertThat(trend.canEnter).isEqualTo(canEnter(null)).isFalse()
    }
}
