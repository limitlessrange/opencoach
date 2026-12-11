package dev.garmincoach.core.history

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.dashboard.DashboardInputs
import dev.garmincoach.core.owner.*
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.dashboard.FakeDashboardInputs
import dev.garmincoach.core.dashboard.FactorKey
import dev.garmincoach.core.dashboard.ReadinessStatus
import dev.garmincoach.core.dashboard.emptyDay
import dev.garmincoach.core.dashboard.wakeOf
import dev.garmincoach.core.model.BodyBatterySample
import dev.garmincoach.core.model.DateRange
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class HistoryServiceTest {
    private val today = LocalDate.of(2026, 11, 22)
    private val clock = Clock.fixed(Instant.parse("2026-11-22T09:00:00Z"), ZoneOffset.UTC)
    private val fake = FakeDashboardInputs()
    private val counting = CountingInputs(fake)
    private val dashboards = DashboardService(counting)
    private val service = HistoryService(dashboards, clock, ZoneOffset.UTC)

    /** Counts every read of the dashboard port, per method. */
    private class CountingInputs(private val delegate: DashboardInputs) : DashboardInputs {
        val calls = mutableMapOf<String, Int>()
        private fun hit(name: String) = calls.merge(name, 1, Int::plus)
        val total: Int get() = calls.values.sum()

        override fun days(userId: UserId, range: DateRange) = delegate.days(userId, range).also { hit("days") }
        override fun bodyBatterySamples(userId: UserId, from: Instant, to: Instant) =
            delegate.bodyBatterySamples(userId, from, to).also { hit("samples") }
        override fun dailyTrainingLoad(userId: UserId, range: DateRange) =
            delegate.dailyTrainingLoad(userId, range).also { hit("loads") }
        override fun firstStoredDay(userId: UserId) = delegate.firstStoredDay(userId).also { hit("firstStoredDay") }
        override fun lastSyncedAt(userId: UserId) = delegate.lastSyncedAt(userId).also { hit("lastSyncedAt") }
    }

    /** [count] irregular days ending today: gaps, nulls, varying loads, wake samples; first stored day = oldest. */
    private fun store(count: Int) {
        for (back in (count - 1L) downTo 0L) {
            val date = today.minusDays(back)
            val i = back.toInt()
            if (i % 9 == 4) continue // a day without any row
            fake.put(
                emptyDay(date).copy(
                    sleepScore = if (i % 7 == 3) null else 60 + (i * 13) % 35,
                    sleepSeconds = 21000 + (i * 977) % 9000,
                    sleepEnd = if (i % 11 == 5) null else wakeOf(date),
                    hrvLastNight = 40 + (i * 7) % 30, hrvLowUpper = 45, hrvBalancedLow = 52, hrvBalancedUpper = 71,
                    restingHeartRate = if (i % 5 == 2) null else 45 + (i * 3) % 12,
                    stressAvg = 20 + (i * 17) % 40, steps = 3000 + (i * 1231) % 12000,
                ),
            )
            fake.samples += BodyBatterySample(wakeOf(date).plusSeconds((i % 40) * 60L), 30 + (i * 7) % 60)
            if (i % 4 != 0) fake.loads[date] = 17.3 * (i % 8) + 0.1 * i
        }
        fake.firstDay = today.minusDays(count - 1L)
    }

    @Test
    fun `every day equals the single date dashboard of that date and the bands are today's ranges`() {
        store(120)
        val history = service.history(90)

        assertThat(history.from).isEqualTo(LocalDate.of(2026, 8, 25))
        assertThat(history.to).isEqualTo(today)
        assertThat(history.days.map { it.date }).containsExactlyElementsOf(DateRange(history.from, today).dates().toList())
        for (day in history.days) {
            val d = dashboards.dashboard(day.date)
            assertThat(day).describedAs(day.date.toString()).isEqualTo(
                HistoryDay(
                    date = day.date,
                    readinessScore = d.readiness.score,
                    readinessBand = d.readiness.band,
                    readinessStatus = d.readiness.status,
                    sleepScore = d.sleep.score.value,
                    sleepSeconds = d.sleep.duration.value,
                    hrv = d.hrv.lastNight.value,
                    restingHr = d.restingHeartRate.value,
                    bodyBatteryAtWake = d.bodyBattery.atWake.value,
                    loadRatio = d.load.ratio,
                ),
            )
        }
        assertThat(history.bands).isEqualTo(dashboards.dashboard(today).ranges)
        assertThat(history.bands.map { it.key })
            .containsExactly(FactorKey.SLEEP, FactorKey.HRV, FactorKey.RESTING_HR, FactorKey.BODY_BATTERY, FactorKey.LOAD)
        // The fixture is not trivially empty: real numbers, OK readiness and a load ratio show up.
        assertThat(history.days).anyMatch { it.readinessStatus == ReadinessStatus.OK && it.readinessScore != null }
        assertThat(history.days).anyMatch { it.loadRatio != null && it.bodyBatteryAtWake != null }
    }

    @Test
    fun `a 365 day history reads each input once, five reads in total, the same as 7 days`() {
        store(400)
        val year = service.history(365)
        assertThat(year.days).hasSize(365)
        assertThat(counting.calls).containsExactlyInAnyOrderEntriesOf(
            mapOf("days" to 1, "samples" to 1, "loads" to 1, "firstStoredDay" to 1, "lastSyncedAt" to 1),
        )

        counting.calls.clear()
        assertThat(service.history(7).days).hasSize(7)
        assertThat(counting.total).isEqualTo(5)
    }

    @Test
    fun `days without data are null values and readiness is not OK with a null score`() {
        fake.put(emptyDay(today.minusDays(3)).copy(sleepScore = 80))
        val history = service.history(7)

        assertThat(history.days).hasSize(7)
        val empty = history.days.single { it.date == today.minusDays(1) }
        assertThat(empty).isEqualTo(HistoryDay(today.minusDays(1), null, null, ReadinessStatus.INSUFFICIENT_DATA, null, null, null, null, null, null))
        assertThat(history.days.single { it.date == today.minusDays(3) }.sleepScore).isEqualTo(80)
        assertThat(history.days).allMatch { it.readinessScore == null && it.readinessBand == null }
        assertThat(history.bands).hasSize(5)
    }

    @Test
    fun `the default is 28 days and only 7, 28, 90 and 365 are allowed`() {
        assertThat(HistoryService.ALLOWED_DAYS).containsExactly(7, 28, 90, 365)
        assertThat(service.history(HistoryService.DEFAULT_DAYS).days).hasSize(28)
        counting.calls.clear()
        for (bad in listOf(0, -7, 1, 14, 30, 366, Int.MAX_VALUE)) {
            assertThatThrownBy { service.history(bad) }.describedAs("$bad")
                .isInstanceOf(InvalidHistoryDaysException::class.java)
                .hasMessage("days must be one of 7, 28, 90, 365")
        }
        assertThat(counting.total).describedAs("a rejected N reads nothing").isEqualTo(0)
    }

    @Test
    fun `today is the calendar date in the sync zone`() {
        val lateUtc = Clock.fixed(Instant.parse("2026-11-22T23:30:00Z"), ZoneOffset.UTC)
        val amsterdam = HistoryService(dashboards, lateUtc, ZoneId.of("Europe/Amsterdam")).history(7)
        assertThat(amsterdam.to).isEqualTo(LocalDate.of(2026, 11, 23))
        assertThat(amsterdam.from).isEqualTo(LocalDate.of(2026, 11, 17))
        assertThat(amsterdam.days.last().date).isEqualTo(LocalDate.of(2026, 11, 23))
    }
}
