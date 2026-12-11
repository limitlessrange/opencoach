package dev.garmincoach.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Inclusive calendar-date range. Garmin calendar dates are in the user's local time zone. */
data class DateRange(val start: LocalDate, val end: LocalDate) {
    init {
        require(!end.isBefore(start)) { "end ($end) must not be before start ($start)" }
    }

    val days: Long get() = ChronoUnit.DAYS.between(start, end) + 1

    fun dates(): Sequence<LocalDate> = generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }

    override fun toString(): String = "$start..$end"

    companion object {
        fun single(date: LocalDate) = DateRange(date, date)
    }
}
