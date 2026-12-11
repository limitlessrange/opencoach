package dev.garmincoach.core.checkin

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.owner.*
import dev.garmincoach.core.dashboard.FakeDashboardInputs
import dev.garmincoach.core.dashboard.ReadinessBand
import dev.garmincoach.core.dashboard.emptyDay
import dev.garmincoach.core.dashboard.wakeOf
import dev.garmincoach.core.model.BodyBatterySample
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** ADR 0008 sections 3 and 4. */
class CheckinServiceTest {
    private val repo = FakeCheckinRepository()
    private val inputs = FakeDashboardInputs()
    private val dashboards = DashboardService(inputs)
    private val auckland = ZoneId.of("Pacific/Auckland")

    private fun service(now: String = "2026-11-19T10:00:00Z", zone: ZoneId = ZoneOffset.UTC) =
        CheckinService(repo, Clock.fixed(Instant.parse(now), ZoneOffset.UTC), zone, dashboards)

    // --- section 3: tiers and agreement ---

    @Test
    fun `section 3 agreement for all nine energy tier and readiness band combinations`() {
        // energy 1-2 LOW, 3 MID, 4-5 HIGH; TAKE_IT_EASY LOW, MODERATE MID, READY HIGH
        val expected = mapOf(
            (1 to ReadinessBand.TAKE_IT_EASY) to Agreement.SAME, (2 to ReadinessBand.MODERATE) to Agreement.YOU_LOWER,
            (1 to ReadinessBand.READY) to Agreement.YOU_LOWER,
            (3 to ReadinessBand.TAKE_IT_EASY) to Agreement.YOU_HIGHER, (3 to ReadinessBand.MODERATE) to Agreement.SAME,
            (3 to ReadinessBand.READY) to Agreement.YOU_LOWER,
            (4 to ReadinessBand.TAKE_IT_EASY) to Agreement.YOU_HIGHER, (5 to ReadinessBand.MODERATE) to Agreement.YOU_HIGHER,
            (4 to ReadinessBand.READY) to Agreement.SAME,
        )
        assertThat(expected).hasSize(9)
        expected.forEach { (key, agreement) ->
            assertThat(YouVsGarmin.agreement(key.first, key.second)).describedAs("$key").isEqualTo(agreement)
        }
        assertThat(YouVsGarmin.energyTier(2)).isEqualTo(Tier.LOW)
        assertThat(YouVsGarmin.energyTier(3)).isEqualTo(Tier.MID)
        assertThat(YouVsGarmin.energyTier(4)).isEqualTo(Tier.HIGH)
    }

    @Test
    fun `section 3 agreement is null without a check-in or without a readiness band`() {
        assertThat(YouVsGarmin.agreement(null, ReadinessBand.READY)).isNull()
        assertThat(YouVsGarmin.agreement(4, null)).isNull()
        assertThat(YouVsGarmin.agreement(null, null)).isNull()
    }

    // --- section 3: saveToday ---

    @Test
    fun `section 3 saveToday rejects energy of 0, 6 and -1 and stores nothing`() {
        val s = service()
        listOf(0, 6, -1).forEach { bad ->
            assertThatThrownBy { s.saveToday(TEST_USER, bad) }.isInstanceOf(InvalidCheckinException::class.java)
        }
        assertThat(repo.rows).isEmpty()
    }

    @Test
    fun `section 3 saveToday accepts 1 and 5 as both scale ends and stores what it returns`() {
        val s = service()
        assertThat(s.saveToday(TEST_USER, 1).energy).isEqualTo(1)
        val saved = s.saveToday(TEST_USER, 5)
        assertThat(saved.energy).isEqualTo(5)
        assertThat(repo.find(TEST_USER, saved.date)).isEqualTo(saved)
    }

    @Test
    fun `section 3 today is computed from the clock in the configured zone across a UTC midnight`() {
        // 2026-11-19T23:30Z is already 2026-11-20 in Auckland (+13), still the 19th in UTC.
        val now = "2026-11-19T23:30:00Z"
        assertThat(service(now, ZoneOffset.UTC).saveToday(TEST_USER, 3).date).isEqualTo(LocalDate.of(2026, 11, 19))
        assertThat(service(now, auckland).saveToday(TEST_USER, 3).date).isEqualTo(LocalDate.of(2026, 11, 20))
        assertThat(service(now, auckland).today()).isEqualTo(LocalDate.of(2026, 11, 20))
    }

    @Test
    fun `section 3 a second save the same day replaces the first with the new updatedAt`() {
        service("2026-11-19T06:00:00Z").saveToday(TEST_USER, 2)
        val second = service("2026-11-19T09:15:00Z").saveToday(TEST_USER, 5)

        assertThat(repo.rows).hasSize(1)
        assertThat(repo.find(TEST_USER, LocalDate.of(2026, 11, 19))).isEqualTo(second)
        assertThat(second.updatedAt).isEqualTo(Instant.parse("2026-11-19T09:15:00Z"))
    }

    // --- section 4: youVsGarmin ---

    private val d = LocalDate.of(2026, 11, 19)

    /** sleep S, HRV 60 (full sub-score) or 40 (below the band), body battery S: READY S=80, MODERATE S=30, TAKE_IT_EASY S=20/hrv 40. */
    private fun readiness(date: LocalDate, sleep: Int, hrv: Int) {
        inputs.put(
            emptyDay(date).copy(
                sleepScore = sleep, sleepSeconds = 27000, sleepEnd = wakeOf(date),
                hrvLastNight = hrv, hrvLowUpper = 45, hrvBalancedLow = 52, hrvBalancedUpper = 71,
            ),
        )
        inputs.samples += BodyBatterySample(wakeOf(date), sleep)
    }

    private fun save(date: LocalDate, energy: Int) =
        repo.upsert(TEST_USER, CheckIn(date, energy, Instant.parse("2026-11-19T07:00:00Z")))

    @Test
    fun `section 4 youVsGarmin has exactly 14 entries oldest first ending at the requested date`() {
        val days = service().youVsGarmin(TEST_USER, d)

        assertThat(days).hasSize(14)
        assertThat(days.first().date).isEqualTo(d.minusDays(13))
        assertThat(days.last().date).isEqualTo(d)
        assertThat(days.map { it.date }).isSorted()
        assertThat(days).allSatisfy {
            assertThat(it.energy).isNull(); assertThat(it.readinessScore).isNull()
            assertThat(it.readinessBand).isNull(); assertThat(it.agreement).isNull()
        }
    }

    @Test
    fun `section 4 youVsGarmin combines the check-in with that day's readiness band`() {
        readiness(d, sleep = 80, hrv = 60)                    // READY
        readiness(d.minusDays(1), sleep = 30, hrv = 60)       // MODERATE
        readiness(d.minusDays(2), sleep = 20, hrv = 40)       // TAKE_IT_EASY
        save(d, 5)                                            // HIGH vs READY: SAME
        save(d.minusDays(1), 1)                               // LOW vs MODERATE: YOU_LOWER
        save(d.minusDays(2), 4)                               // HIGH vs TAKE_IT_EASY: YOU_HIGHER

        val days = service().youVsGarmin(TEST_USER, d).associateBy { it.date }

        assertThat(days.getValue(d).readinessBand).isEqualTo(ReadinessBand.READY)
        assertThat(days.getValue(d).readinessScore).isNotNull()
        assertThat(days.getValue(d).agreement).isEqualTo(Agreement.SAME)
        assertThat(days.getValue(d.minusDays(1)).readinessBand).isEqualTo(ReadinessBand.MODERATE)
        assertThat(days.getValue(d.minusDays(1)).agreement).isEqualTo(Agreement.YOU_LOWER)
        assertThat(days.getValue(d.minusDays(2)).readinessBand).isEqualTo(ReadinessBand.TAKE_IT_EASY)
        assertThat(days.getValue(d.minusDays(2)).agreement).isEqualTo(Agreement.YOU_HIGHER)
    }

    @Test
    fun `section 4 a day without readiness data has null score band and agreement but keeps its energy`() {
        save(d, 3)

        val last = service().youVsGarmin(TEST_USER, d).last()

        assertThat(last.energy).isEqualTo(3)
        assertThat(last.readinessScore).isNull()
        assertThat(last.readinessBand).isNull()
        assertThat(last.agreement).isNull()
    }

    @Test
    fun `section 4 a day with readiness but no check-in has null energy and agreement`() {
        readiness(d, sleep = 80, hrv = 60)

        val last = service().youVsGarmin(TEST_USER, d).last()

        assertThat(last.energy).isNull()
        assertThat(last.readinessBand).isEqualTo(ReadinessBand.READY)
        assertThat(last.agreement).isNull()
    }
}
