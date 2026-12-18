package dev.opencoach.core.dashboard

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class MorningsTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val start = at("2026-11-18T18:00:00Z")

    private fun at(text: String): Instant = Instant.parse(text)

    @Test
    fun `end is start plus duration, else the last HR sample, else the start`() {
        assertThat(Mornings.activityEnd(start, 5400.0, at("2030-01-01T00:00:00Z"))).isEqualTo(start.plusSeconds(5400))
        assertThat(Mornings.activityEnd(start, null, start.plusSeconds(700))).isEqualTo(start.plusSeconds(700))
        assertThat(Mornings.activityEnd(start, null, null)).isEqualTo(start)
    }

    @Test
    fun `an evening session ends before midnight and its first morning is the next date`() {
        val end = at("2026-11-18T19:30:00Z")
        assertThat(Mornings.firstMorning(end, utc, sleepEndOnEndDate = at("2026-11-18T06:30:00Z")))
            .isEqualTo(LocalDate.of(2026, 11, 19))
    }

    @Test
    fun `a morning session after that morning's wake also has the next date as first morning`() {
        val end = at("2026-11-18T08:00:00Z")
        assertThat(Mornings.firstMorning(end, utc, at("2026-11-18T06:30:00Z"))).isEqualTo(LocalDate.of(2026, 11, 19))
    }

    @Test
    fun `a session that ended before the wake of its own date has that date as first morning`() {
        val end = at("2026-11-19T00:40:00Z")
        assertThat(Mornings.firstMorning(end, utc, at("2026-11-19T06:30:00Z"))).isEqualTo(LocalDate.of(2026, 11, 19))
    }

    @Test
    fun `a session ending exactly at the wake is not before it`() {
        val end = at("2026-11-19T06:30:00Z")
        assertThat(Mornings.firstMorning(end, utc, end)).isEqualTo(LocalDate.of(2026, 11, 20))
    }

    @Test
    fun `without a sleep row the first morning is the next date`() {
        assertThat(Mornings.firstMorning(at("2026-11-19T00:40:00Z"), utc, null)).isEqualTo(LocalDate.of(2026, 11, 20))
    }

    @Test
    fun `the end date is judged in the configured zone`() {
        val auckland = ZoneId.of("Pacific/Auckland") // UTC+13 in November
        // 2026-11-18T12:00Z is 2026-11-19 01:00 local
        assertThat(Mornings.firstMorning(at("2026-11-18T12:00:00Z"), auckland, at("2026-11-18T18:00:00Z")))
            .isEqualTo(LocalDate.of(2026, 11, 19))
    }

    @Test
    fun `wake is the sleep end or 12 00 local without a row`() {
        val date = LocalDate.of(2026, 11, 19)
        assertThat(Mornings.wake(date, at("2026-11-19T05:50:00Z"), utc)).isEqualTo(at("2026-11-19T05:50:00Z"))
        assertThat(Mornings.wake(date, null, utc)).isEqualTo(at("2026-11-19T12:00:00Z"))
        assertThat(Mornings.wake(date, null, ZoneId.of("Europe/Amsterdam"))).isEqualTo(at("2026-11-19T11:00:00Z"))
    }
}
