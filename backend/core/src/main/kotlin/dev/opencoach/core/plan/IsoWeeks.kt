package dev.opencoach.core.plan

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.IsoFields

/** The ISO week id of ADR 0021 section 9 (`2026-W49`). A week is identified by its Monday. */
object IsoWeeks {
    private val PATTERN = Regex("""(\d{4})-W(\d{2})""")

    fun id(weekStart: LocalDate): String =
        "%04d-W%02d".format(weekStart.get(IsoFields.WEEK_BASED_YEAR), weekStart.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))

    fun mondayOf(date: LocalDate): LocalDate = date.with(DayOfWeek.MONDAY)

    /** The Monday of [text], or null when it is not a valid ISO week id. */
    fun parse(text: String): LocalDate? {
        val m = PATTERN.matchEntire(text) ?: return null
        val year = m.groupValues[1].toInt()
        val week = m.groupValues[2].toInt()
        if (week !in 1..53) return null
        val monday = LocalDate.of(year, 1, 4).with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, week.toLong()).with(DayOfWeek.MONDAY)
        return monday.takeIf { id(it) == text }
    }
}
