package dev.garmincoach.core.calendar

import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.port.BusyInterval
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Which part of a device push was refused (ADR 0023 section 5); [wire] is the `field` of `INVALID_INTERVALS`. */
enum class PushField(val wire: String) { WINDOW("window"), COUNT("count"), INTERVAL("interval"), LABEL("label") }

/** A device push that breaks the rules of ADR 0023 section 5. Carries only the field, never the offending value. */
class InvalidIntervalsException(val field: PushField) : RuntimeException("Invalid device calendar push: ${field.wire}")

/**
 * One interval as sent, already parsed by the adapter: a null means "missing or unparsable". A timed interval has
 * [start] and [end] and no [date]; an all-day one has only [date].
 */
data class RawInterval(val start: Instant?, val end: Instant?, val date: LocalDate?, val sport: String? = null)

/** A push that passed [DevicePush.validate]: the cleaned label, the window and the intervals ready to store (UTC instants). */
data class ValidatedPush(val label: String, val from: LocalDate, val to: LocalDate, val intervals: List<BusyInterval>) {
    /** Start of the replaced range: the first instant of [from] in the sync zone. */
    fun rangeStart(zone: ZoneId): Instant = from.atStartOfDay(zone).toInstant()

    /** End (exclusive) of the replaced range: the first instant after the day [to] in the sync zone. */
    fun rangeEnd(zone: ZoneId): Instant = to.plusDays(1).atStartOfDay(zone).toInstant()
}

/** The single validation of a device calendar push (ADR 0023 section 5). */
object DevicePush {
    const val MAX_LABEL = 40
    const val MAX_WINDOW_DAYS = 31L
    private val YEARS = 2000..2100
    const val MAX_INTERVALS = 2000
    val MAX_DURATION: Duration = Duration.ofDays(7)

    /**
     * Check order: label, window, count, then each interval. "Window at most 31 days" is `to - from <= 31` calendar
     * days. Instants must lie inside `[from - 1 day, to + 1 day]` read as whole days in [zone]: from the start of the
     * day before [from] to the end of the day after [to]. An all-day `date` must lie inside `[from, to]`.
     */
    fun validate(label: String?, from: LocalDate?, to: LocalDate?, intervals: List<RawInterval>?, zone: ZoneId): ValidatedPush {
        val cleanLabel = label?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_LABEL && it.none(Char::isISOControl) }
            ?: throw InvalidIntervalsException(PushField.LABEL)
        // years outside 2000..2100 are rejected first, so the day arithmetic below can never overflow LocalDate
        if (from == null || to == null || from.year !in YEARS || to.year !in YEARS || to.isBefore(from) || from.plusDays(MAX_WINDOW_DAYS).isBefore(to)) {
            throw InvalidIntervalsException(PushField.WINDOW)
        }
        if (intervals == null || intervals.size > MAX_INTERVALS) throw InvalidIntervalsException(PushField.COUNT)
        val lowest = from.minusDays(1).atStartOfDay(zone).toInstant()
        val highest = to.plusDays(2).atStartOfDay(zone).toInstant()
        val busy = intervals.map { raw ->
            val date = raw.date
            when {
                date != null -> {
                    if (raw.start != null || raw.end != null || raw.sport != null || date.isBefore(from) || date.isAfter(to)) throw InvalidIntervalsException(PushField.INTERVAL)
                    BusyInterval(date.atStartOfDay(zone).toInstant(), date.plusDays(1).atStartOfDay(zone).toInstant(), true)
                }
                raw.start != null && raw.end != null -> {
                    if (!raw.end.isAfter(raw.start) || Duration.between(raw.start, raw.end) > MAX_DURATION ||
                        raw.start.isBefore(lowest) || raw.end.isAfter(highest)
                    ) throw InvalidIntervalsException(PushField.INTERVAL)
                    val sport = raw.sport?.let { name -> PlannedKind.entries.firstOrNull { it.name == name } ?: throw InvalidIntervalsException(PushField.INTERVAL) }
                    BusyInterval(raw.start, raw.end, false, sport)
                }
                else -> throw InvalidIntervalsException(PushField.INTERVAL)
            }
        }
        return ValidatedPush(cleanLabel, from, to, busy)
    }
}
