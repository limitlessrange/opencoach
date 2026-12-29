package dev.opencoach.core.energy

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.dashboard.FakeDashboardInputs
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.FakeEnergySettingsRepository
import dev.opencoach.core.onboarding.FakeGarminModes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0034 section 22.4: what `EnergyDayService.day` does with the rule: today only, only in the states that have a reading, per person. Zone UTC. */
class EnergyLookAheadServiceTest {
    private val now = Instant.parse("2026-12-07T13:55:00Z")
    private val today = LocalDate.parse("2026-12-07")
    private val u = TEST_USER
    private val other = UserId(TEST_USER.value + 1)
    private val settings = FakeEnergySettingsRepository()
    private val modes = FakeGarminModes(GarminMode.CONNECTED)
    private val queries = FakeEnergyQueries()
    private val inputs = FakeDashboardInputs()
    private val service = EnergyDayService(settings, modes, queries, DashboardService(inputs), inputs, questionFinder(settings, queries, inputs), Clock.fixed(now, ZoneOffset.UTC), ZoneOffset.UTC)

    init {
        settings.rows[u] = StoredEnergySettings(EnergyConsent.CURRENT_VERSION, now, null, 25, now)
        settings.rows[other] = StoredEnergySettings(EnergyConsent.CURRENT_VERSION, now, null, 25, now)
    }

    private fun m(hhmm: String) = LookAheadDays.minute(hhmm)

    private fun at(date: LocalDate, hhmm: String) = LookAheadDays.instant(date, m(hhmm))

    /** 28 earlier days that all cross at [crossing]; today has a reading of 41 at [readingAt] (so 16 to the limit of 25). */
    private fun world(user: UserId = u, crossing: String = "17:00", readingAt: String? = "13:00", level: Int = 41, days: Int = 28) {
        val list = queries.report.getOrPut(user) { mutableListOf() }
        for (back in 1..days) list += LookAheadDays.day(today.minusDays(back.toLong()), m(crossing), 16)
        if (readingAt != null) list += CurvePoint(at(today, readingAt), level)
    }

    private fun day(date: LocalDate? = null, user: UserId = u) = service.day(user, date) as EnergyDay.Full

    @Test
    fun `today says when the person drops below the limit, from the person's own 28 days`() {
        world(readingAt = "13:00")
        assertThat(day().now?.ageMinutes).isEqualTo(55)

        assertThat(day().lookAhead).isEqualTo(LookAhead(m("17:00")))
    }

    @Test
    fun `a reading of 60 minutes is not stale and says the time, one of 61 minutes says nothing`() {
        world(readingAt = "12:55")
        assertThat(day().now).describedAs("exactly 60 minutes").extracting({ it?.stale }, { it?.ageMinutes }).containsExactly(false, 60L)
        assertThat(day().lookAhead).isEqualTo(LookAhead(m("17:00")))

        queries.report.clear()
        world(readingAt = "12:54")
        assertThat(day().now).describedAs("61 minutes").extracting({ it?.stale }, { it?.ageMinutes }).containsExactly(true, 61L)
        assertThat(day().lookAhead).isNull()
    }

    @Test
    fun `a past date has no look-ahead`() {
        world()
        val yesterday = today.minusDays(1)

        assertThat(day(yesterday).lookAhead).isNull()
        assertThat(day().lookAhead).describedAs("today with the same data does").isNotNull()
    }

    @Test
    fun `no Garmin and no point today say nothing`() {
        world()
        modes.modes[u] = GarminMode.PENDING
        val noGarmin = day()
        assertThat(noGarmin.state).isEqualTo(EnergyDayState.NO_GARMIN)
        assertThat(noGarmin.lookAhead).isNull()

        modes.modes[u] = GarminMode.CONNECTED
        queries.report.clear()
        world(readingAt = null)
        val noData = day()
        assertThat(noData.state).isEqualTo(EnergyDayState.NO_DATA_YET)
        assertThat(noData.lookAhead).isNull()
    }

    @Test
    fun `without consent the day has no look-ahead at all`() {
        world()
        settings.rows.clear()

        assertThat(service.day(u, null)).isInstanceOf(EnergyDay.ConsentMissing::class.java)
    }

    @Test
    fun `an empty night, one point, and 28 days without any point say nothing and do not fail`() {
        assertThat(day().lookAhead).describedAs("nothing at all").isNull()

        queries.report[u] = mutableListOf(CurvePoint(at(today, "13:00"), 41))
        assertThat(day().lookAhead).describedAs("a day with one point").isNull()

        queries.report[u] = mutableListOf(CurvePoint(at(today, "03:00"), 41))
        assertThat(day().lookAhead).describedAs("one point in the night").isNull()
    }

    @Test
    fun `another person's lines never change it`() {
        world(user = u, crossing = "17:00")
        val before = day().lookAhead

        world(user = other, crossing = "14:00")
        assertThat(day(user = other).lookAhead).describedAs("the other person has their own").isEqualTo(LookAhead(null))
        assertThat(day().lookAhead).isEqualTo(before).isEqualTo(LookAhead(m("17:00")))
    }

    @Test
    fun `the limit of the person is the one that counts`() {
        world(crossing = "17:00")
        settings.rows[u] = StoredEnergySettings(EnergyConsent.CURRENT_VERSION, now, null, 40, now)
        assertThat(day().lookAhead).describedAs("41 against 40").isEqualTo(LookAhead(m("17:00")))

        settings.rows[u] = StoredEnergySettings(EnergyConsent.CURRENT_VERSION, now, null, 45, now)
        assertThat(day().lookAhead).describedAs("41 is under 45").isNull()
    }
}
