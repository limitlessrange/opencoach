package dev.garmincoach.core.weight

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.manual.FakeManualWeights
import dev.garmincoach.core.onboarding.FakeGarminModes
import dev.garmincoach.core.onboarding.GarminMode
import dev.garmincoach.core.onboarding.GarminConnectedException
import dev.garmincoach.core.port.WeightReading
import dev.garmincoach.core.port.WeightSource
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0033 section 5.3: the rules of a manual weigh-in, and the daily value precedence. */
class ManualWeightServiceTest {
    private val now = Instant.parse("2026-12-05T10:00:00Z")
    private val today = LocalDate.parse("2026-12-05")
    private val manual = FakeManualWeights()
    private val modes = FakeGarminModes(GarminMode.NONE)
    private val service = ManualWeightService(manual, modes, Clock.fixed(now, ZoneOffset.UTC), ZoneOffset.UTC)

    private fun kg(text: String) = BigDecimal(text)

    @Test
    fun `an entry is stored for its date and a second one for the date replaces it`() {
        service.enter(TEST_USER, today, kg("81.4"))
        service.enter(TEST_USER, today, kg("80.9"))

        assertThat(manual.rows.values).containsExactly(ManualWeighIn(today, 80.9, now))
    }

    @Test
    fun `a connected Garmin refuses the entry with 409 before it looks at the values`() {
        modes.default = GarminMode.CONNECTED

        assertThatThrownBy { service.enter(TEST_USER, today.plusDays(5), kg("5")) }.isInstanceOf(GarminConnectedException::class.java)
        assertThat(manual.rows).isEmpty()
    }

    @Test
    fun `the date must be within the last 31 days up to today, the kg 30 to 300 with one decimal`() {
        service.enter(TEST_USER, today.minusDays(31), kg("30.0"))
        service.enter(TEST_USER, today, kg("300"))

        fun field(date: LocalDate, text: String) = assertThatThrownBy { service.enter(TEST_USER, date, kg(text)) }
            .isInstanceOf(InvalidManualWeightException::class.java).extracting { (it as InvalidManualWeightException).field }

        field(today.minusDays(32), "80").isEqualTo("date")
        field(today.plusDays(1), "80").isEqualTo("date")
        field(today, "29.9").isEqualTo("kg")
        field(today, "300.1").isEqualTo("kg")
        field(today, "81.45").isEqualTo("kg")
        assertThat(manual.rows).hasSize(2)
    }

    @Test
    fun `delete works in every mode and for a date that has none`() {
        service.enter(TEST_USER, today, kg("81.4"))
        modes.default = GarminMode.CONNECTED

        service.delete(TEST_USER, today)
        service.delete(TEST_USER, today.minusDays(400))

        assertThat(manual.rows).isEmpty()
    }

    @Test
    fun `on a day with a Garmin reading Garmin wins, otherwise the manual one stands, and the point says which`() {
        val garminDay = today.minusDays(1)
        val readings = listOf(
            WeightReading(garminDay.atTime(7, 0).toInstant(ZoneOffset.UTC), garminDay, 82.0, WeightSource.GARMIN),
            WeightReading(garminDay.atTime(20, 0).toInstant(ZoneOffset.UTC), garminDay, 99.0, WeightSource.MANUAL),
            WeightReading(today.atTime(9, 0).toInstant(ZoneOffset.UTC), today, 81.0, WeightSource.MANUAL),
        )

        val result = WeightTrend.compute(readings, today, null, null)

        assertThat(WeightTrend.dailyValues(readings)).containsEntry(garminDay, 82.0).containsEntry(today, 81.0)
        assertThat(result.points.map { it.date to it.source }).containsExactly(garminDay to WeightSource.GARMIN, today to WeightSource.MANUAL)
        assertThat(result.latestKg).isEqualTo(81.0)
    }
}
