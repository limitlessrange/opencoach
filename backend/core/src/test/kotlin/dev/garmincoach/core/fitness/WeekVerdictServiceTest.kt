package dev.garmincoach.core.fitness

import dev.garmincoach.core.status.VerloopWeeks
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** ADR 0020 section 1: the judged week is the last complete ISO week (Monday to Sunday). */
class WeekVerdictServiceTest {
    private fun s(date: String) = WeekVerdictService.settledEnd(LocalDate.parse(date))

    @Test
    fun `on a Monday the judged Sunday is yesterday`() {
        assertThat(s("2026-11-23")).isEqualTo(LocalDate.parse("2026-11-22"))
    }

    @Test
    fun `on a Sunday the week is still running, so the judged Sunday is 7 days back`() {
        assertThat(s("2026-11-29")).isEqualTo(LocalDate.parse("2026-11-22"))
        assertThat(s("2026-11-22")).isEqualTo(LocalDate.parse("2026-11-15"))
    }

    @Test
    fun `midweek days all judge the same Sunday`() {
        for (d in listOf("2026-11-23", "2026-11-24", "2026-11-25", "2026-11-26", "2026-11-27", "2026-11-28")) {
            assertThat(s(d)).isEqualTo(LocalDate.parse("2026-11-22"))
        }
    }

    @Test
    fun `across the year boundary the ISO week decides, not the calendar year`() {
        // 2026-12-28 is a Monday; 2027-01-01 (Friday) is in ISO week 53 of 2026; 2027-01-04 is the Monday of week 1
        assertThat(s("2026-12-28")).isEqualTo(LocalDate.parse("2026-12-27"))
        assertThat(s("2027-01-01")).isEqualTo(LocalDate.parse("2026-12-27"))
        assertThat(s("2027-01-03")).isEqualTo(LocalDate.parse("2026-12-27"))
        assertThat(s("2027-01-04")).isEqualTo(LocalDate.parse("2027-01-03"))
    }

    @Test
    fun `the judged Sunday is always a Sunday, strictly before today and less than 8 days back`() {
        var d = LocalDate.parse("2026-12-20")
        repeat(40) {
            val sunday = WeekVerdictService.settledEnd(d)
            assertThat(sunday.dayOfWeek).isEqualTo(DayOfWeek.SUNDAY)
            assertThat(sunday).isBefore(d)
            assertThat(java.time.temporal.ChronoUnit.DAYS.between(sunday, d)).isBetween(1L, 7L)
            d = d.plusDays(1)
        }
    }

    @Test
    fun `the Verloop reads each past week at its Sunday and the current week WATCH only on an early warning`() {
        val today = LocalDate.parse("2026-11-25") // Wednesday
        val sundays = mutableListOf<LocalDate>()
        val verdicts = mapOf(LocalDate.parse("2026-11-22") to WeekVerdict.WATCH, LocalDate.parse("2026-11-15") to WeekVerdict.FITTER)

        fun weeks(early: Boolean) = VerloopWeeks.weeks(
            today, emptyMap(), null, { d -> sundays += d; verdicts[d] }, early,
        ) { null }

        val calm = weeks(early = false)
        assertThat(calm).hasSize(8)
        assertThat(calm.last().from).isEqualTo(LocalDate.parse("2026-11-23"))
        assertThat(calm.last().fitness).isNull()
        assertThat(calm[6].to).isEqualTo(LocalDate.parse("2026-11-22"))
        assertThat(calm[6].fitness).isEqualTo(WeekVerdict.WATCH)
        assertThat(calm[5].fitness).isEqualTo(WeekVerdict.FITTER)
        assertThat(calm[4].fitness).isNull()
        assertThat(sundays).doesNotContain(LocalDate.parse("2026-11-29")) // never the running week's Sunday

        assertThat(weeks(early = true).last().fitness).isEqualTo(WeekVerdict.WATCH)
    }

    @Test
    fun `a Sunday today belongs to the current week, which is partial`() {
        val sunday = LocalDate.parse("2026-11-29")

        val weeks = VerloopWeeks.weeks(sunday, emptyMap(), null, { WeekVerdict.FITTER }, false) { null }

        assertThat(weeks.last().to).isEqualTo(sunday)
        assertThat(weeks.last().fitness).isNull()
        assertThat(weeks[6].fitness).isEqualTo(WeekVerdict.FITTER)
    }
}
