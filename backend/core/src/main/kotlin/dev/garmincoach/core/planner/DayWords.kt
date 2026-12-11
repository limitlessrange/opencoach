package dev.garmincoach.core.planner

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * ADR 0025 A21.1: a date named in words, so that a model never has to work out which weekday "today" is from an ISO date. English
 * names, fixed [Locale.ENGLISH] (the rest of the prompt is English too), whatever the server's locale.
 */
object DayWords {
    fun weekday(date: LocalDate): String = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

    private fun month(date: LocalDate): String = date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

    /** `yesterday`, `today` or `tomorrow` when [date] is that day relative to [today]; null otherwise. */
    fun relative(date: LocalDate, today: LocalDate): String? = when (date) {
        today.minusDays(1) -> "yesterday"
        today -> "today"
        today.plusDays(1) -> "tomorrow"
        else -> null
    }

    /** The sentence of A21.1 for the prompts: "Today is Wednesday 2 December 2026 (2026-12-02); yesterday was Tuesday (2026-12-01); tomorrow is Thursday (2026-12-03)." */
    fun sentence(today: LocalDate): String {
        val yesterday = today.minusDays(1)
        val tomorrow = today.plusDays(1)
        return "Today is ${weekday(today)} ${today.dayOfMonth} ${month(today)} ${today.year} ($today); " +
            "yesterday was ${weekday(yesterday)} ($yesterday); tomorrow is ${weekday(tomorrow)} ($tomorrow)."
    }

    /** `weekday` (upper case like the other weekday fields of the context) and, where it applies, `relative`, for a day object. */
    fun fields(date: LocalDate, today: LocalDate): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>("date" to date.toString(), "weekday" to date.dayOfWeek.name)
        relative(date, today)?.let { m["relative"] = it }
        return m
    }
}
