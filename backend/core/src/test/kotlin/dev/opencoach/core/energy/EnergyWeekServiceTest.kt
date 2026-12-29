package dev.opencoach.core.energy

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.FakeEnergySettingsRepository
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** ADR 0034 section 23.5 on the service: the default and range of `end`, the 400 before the consent, what is read when. The clock stands just after midnight in Amsterdam. */
class EnergyWeekServiceTest {
    private val zone: ZoneId = ZoneId.of("Europe/Amsterdam")
    private val now = Instant.parse("2026-12-15T23:05:00Z") // 00:05 on 2026-12-16 in Amsterdam, still the 15th in UTC
    private val today = LocalDate.parse("2026-12-16")
    private val u = TEST_USER
    private val other = UserId(TEST_USER.value + 1)

    private val settings = FakeEnergySettingsRepository()
    private val queries = FakeEnergyQueries()
    private var modeReads = 0
    private var mode = GarminMode.CONNECTED
    private val modes = object : GarminModes {
        override fun mode(userId: UserId): GarminMode {
            modeReads++
            return mode
        }
    }
    private val service = EnergyWeekService(settings, modes, queries, Clock.fixed(now, java.time.ZoneOffset.UTC), zone)

    init {
        settings.rows[u] = StoredEnergySettings(EnergyConsent.CURRENT_VERSION, now, null, 30, now)
    }

    private fun at(day: LocalDate, hhmm: String): Instant = Instant.from(day.atTime(java.time.LocalTime.parse(hhmm)).atZone(zone))

    private fun ok(end: LocalDate? = null, user: UserId = u): EnergyWeek = (service.week(user, end) as EnergyWeekResult.Ok).week

    @Test
    fun `end defaults to yesterday, which just after midnight is not the UTC date`() {
        val w = ok()

        assertThat(w.to).isEqualTo(LocalDate.parse("2026-12-15"))
        assertThat(w.from).isEqualTo(LocalDate.parse("2026-12-09"))
        assertThat(w.later).isNull()
        assertThat(w.threshold).describedAs("the person's limit as it is now").isEqualTo(30)
    }

    @Test
    fun `end may be yesterday and today minus 92 and nothing past either edge`() {
        assertThat(ok(today.minusDays(1)).to).isEqualTo(today.minusDays(1))
        assertThat(ok(today.minusDays(92)).to).isEqualTo(today.minusDays(92))

        for (bad in listOf(today, today.plusDays(1), today.minusDays(93))) {
            assertThatThrownBy { service.week(u, bad) }.describedAs("$bad").isInstanceOf(EnergyWeekEndException::class.java)
        }
    }

    @Test
    fun `a bad end is judged before the consent`() {
        settings.rows.clear()
        queries.calls.clear()

        assertThatThrownBy { service.week(u, today) }.isInstanceOf(EnergyWeekEndException::class.java)
        assertThat(service.week(u, null)).describedAs("a good end without the consent").isEqualTo(EnergyWeekResult.ConsentMissing)
    }

    @Test
    fun `without the current consent only the settings are read`() {
        for (row in listOf(null, StoredEnergySettings("energie-0", now, null, 25, now))) {
            settings.rows.clear()
            row?.let { settings.rows[u] = it }
            queries.calls.clear()
            modeReads = 0

            assertThat(service.week(u, null)).isEqualTo(EnergyWeekResult.ConsentMissing)
            assertThat(queries.calls).describedAs("no Energie read").isEmpty()
            assertThat(modeReads).describedAs("no connection read").isEqualTo(0)
        }
    }

    @Test
    fun `each read is made once, over end minus 83 up to end`() {
        queries.calls.clear()

        ok()

        assertThat(queries.calls).containsExactlyInAnyOrder("report", "own", "momentsBetween", "checksBetween", "batteryDaysBetween", "allOwnCategories")
    }

    @Test
    fun `without a connected Garmin no line point or own sample is read but what was filled in is shown`() {
        val day = LocalDate.parse("2026-12-12")
        queries.report[u] = mutableListOf(CurvePoint(at(day, "12:00"), 40), CurvePoint(at(day, "13:00"), 41), CurvePoint(at(day, "14:00"), 42))
        queries.momentRows[u] = mutableListOf(EnergyMoment(UUID.randomUUID(), FixedCategory.VISIT, null, at(day, "10:00"), day, 30))
        for (m in listOf(GarminMode.NONE, GarminMode.PENDING)) {
            mode = m
            queries.calls.clear()

            val w = ok()

            assertThat(queries.calls).describedAs("$m").doesNotContain("report", "own")
            assertThat(w.days.map { it.measured }).containsOnly(WeekMeasured.NONE)
            assertThat(w.days.single { it.date == day }.moments).hasSize(1)
        }
    }

    @Test
    fun `a day read just after midnight keeps its late evening points and its own sample`() {
        val day = LocalDate.parse("2026-12-15")
        queries.report[u] = ((8..20).map { CurvePoint(at(day, "%02d:00".format(it)), 50) } + CurvePoint(at(day, "23:50"), 9)).toMutableList()
        queries.own[u] = mutableListOf(CurvePoint(at(day, "23:55"), 8))

        val shown = ok().days.last()

        assertThat(shown.lowest).isEqualTo(CurvePoint(at(day, "23:55"), 8))
        assertThat(shown.measured).isEqualTo(WeekMeasured.FULL)
        assertThat(shown.line.points.last()).describedAs("the last point of the quarter hour is the own sample").isEqualTo(CurvePoint(at(day, "23:55"), 8))
    }

    @Test
    fun `another person's data never shows`() {
        val day = LocalDate.parse("2026-12-12")
        settings.rows[other] = StoredEnergySettings(EnergyConsent.CURRENT_VERSION, now, null, 25, now)
        queries.momentRows[other] = mutableListOf(EnergyMoment(UUID.randomUUID(), FixedCategory.VISIT, null, at(day, "10:00"), day, 30))
        queries.report[other] = ((8..20).map { CurvePoint(at(day, "%02d:00".format(it)), 50) }).toMutableList()

        assertThat(ok().days.flatMap { it.moments }).isEmpty()
        assertThat(ok().days.map { it.measured }).containsOnly(WeekMeasured.NONE)
        assertThat(ok(user = other).days.single { it.date == day }.measured).isEqualTo(WeekMeasured.FULL)
    }

    @Test
    fun `a week read at the end of the range still reads over its own 84 days`() {
        val end = today.minusDays(92)
        queries.momentRows[u] = mutableListOf(EnergyMoment(UUID.randomUUID(), FixedCategory.VISIT, null, at(end.minusDays(83), "10:00"), end.minusDays(83), 30))

        val w = ok(end)

        assertThat(w.earlier).describedAs("end - 7 is before today - 85").isNull()
        assertThat(w.weeks.from).isEqualTo(end.minusDays(83))
        assertThat(w.later).isEqualTo(end.plusDays(7))
    }
}
