package dev.opencoach.app.calendar

import dev.opencoach.core.planner.port.BusyInterval
import net.fortuna.ical4j.data.CalendarBuilder
import net.fortuna.ical4j.data.ParserException
import net.fortuna.ical4j.model.Component
import net.fortuna.ical4j.model.Period
import net.fortuna.ical4j.model.Property
import net.fortuna.ical4j.model.component.VEvent
import net.fortuna.ical4j.model.property.DtStart
import net.fortuna.ical4j.model.property.RRule
import net.fortuna.ical4j.model.property.RecurrenceId
import net.fortuna.ical4j.model.property.Status
import net.fortuna.ical4j.model.property.Transp
import net.fortuna.ical4j.model.property.Uid
import net.fortuna.ical4j.transform.recurrence.Frequency
import java.io.ByteArrayInputStream
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.Temporal

/** The bytes are not an iCalendar file. Fixed message: the content never appears in it. */
class NotIcsException : Exception("Not an iCalendar file")

/** The calendar holds more busy intervals than the cap in the window: storing part of it would be wrong (`TOO_LARGE`). */
class TooManyIntervalsException : Exception("Too many busy intervals")

/**
 * ICS to busy intervals (ADR 0021 section 6.2), with ical4j. Reads only times, `STATUS`, `TRANSP`, `UID` and
 * `RECURRENCE-ID`: summaries, locations, descriptions and attendees are never looked at, so they cannot leak.
 *
 * - RRULE/RDATE/EXDATE are expanded inside the window; a changed instance (`RECURRENCE-ID`) replaces the master's.
 * - TZID and UTC times are exact; floating times and all-day dates are read in [zone] (the sync zone).
 * - An event blocks time unless `STATUS:CANCELLED` or `TRANSP:TRANSPARENT`. An all-day event blocks only with an
 *   explicit `TRANSP:OPAQUE` (holidays and birthdays are usually all-day).
 * - A recurrence with `FREQ=SECONDLY` or `MINUTELY` is ignored: it never blocks time, and expanding it over the window
 *   would exhaust memory (a feed is third-party content).
 * - More than [maxIntervals] intervals in the window is [TooManyIntervalsException], never a silently cut calendar.
 */
class IcsParser(private val zone: ZoneId, private val maxIntervals: Int = MAX_INTERVALS) {

    /** The busy intervals that overlap `[from, to)`, sorted, without duplicates. Throws [NotIcsException], [TooManyIntervalsException]. */
    fun busy(bytes: ByteArray, from: Instant, to: Instant): List<BusyInterval> {
        if (!looksLikeCalendar(bytes)) throw NotIcsException()
        val events = try {
            CalendarBuilder().build(ByteArrayInputStream(bytes)).getComponents<VEvent>(Component.VEVENT)
        } catch (_: ParserException) {
            throw NotIcsException()
        } catch (_: IOException) {
            throw NotIcsException()
        } catch (_: RuntimeException) {
            throw NotIcsException()
        }

        val replaced: Set<Pair<String?, Instant>> = events.mapNotNull { event ->
            val id = event.getProperty<RecurrenceId<Temporal>>(Property.RECURRENCE_ID).orElse(null) ?: return@mapNotNull null
            uid(event) to id.date.toInstant(zone)
        }.toSet()

        val result = LinkedHashSet<BusyInterval>()
        for (event in events) {
            if (!blocks(event) || tooFrequent(event, from, to)) continue
            val isOverride = event.getProperty<RecurrenceId<Temporal>>(Property.RECURRENCE_ID).isPresent
            for (interval in occurrences(event, from, to)) {
                if (!isOverride && (uid(event) to interval.start) in replaced) continue
                result += interval
                if (result.size > maxIntervals) throw TooManyIntervalsException()
            }
        }
        return result.sortedWith(compareBy({ it.start }, { it.end }))
    }

    private fun looksLikeCalendar(bytes: ByteArray): Boolean =
        String(bytes, 0, minOf(bytes.size, SNIFF_BYTES), Charsets.ISO_8859_1).contains("BEGIN:VCALENDAR", ignoreCase = true)

    /**
     * A recurrence that would expand to more than the cap in the window (R25.8) never blocks time and is not expanded: any
     * `BYSECOND`, `FREQ=SECONDLY|MINUTELY`, or an estimate (steps in the window x the sizes of its BY* lists, at most
     * COUNT) above [maxIntervals]. A feed is third-party content: ical4j expands in memory before we can count.
     */
    private fun tooFrequent(event: VEvent, from: Instant, to: Instant): Boolean = event.getProperties<RRule<Temporal>>(Property.RRULE).any { rule ->
        val recur = rule.recur
        if (recur.secondList.isNotEmpty()) return@any true
        val stepSeconds = when (recur.frequency) {
            Frequency.SECONDLY -> 1L
            Frequency.MINUTELY -> 60L
            Frequency.HOURLY -> 3_600L
            Frequency.DAILY -> 86_400L
            Frequency.WEEKLY -> 604_800L
            Frequency.MONTHLY -> 2_419_200L
            else -> 31_449_600L
        } * maxOf(recur.interval, 1)
        val steps = Duration.between(from, to).seconds / stepSeconds + 1
        val lists = listOf(
            recur.minuteList.size, recur.hourList.size, recur.dayList.size, recur.monthDayList.size,
            recur.yearDayList.size, recur.weekNoList.size, recur.monthList.size,
        ).map { maxOf(it, 1).toLong() }.reduce { a, b -> a * b }
        val estimate = steps * lists
        val limited = if (recur.count > 0) minOf(estimate, recur.count.toLong()) else estimate
        recur.frequency == Frequency.SECONDLY || recur.frequency == Frequency.MINUTELY || limited > maxIntervals
    }

    private fun uid(event: VEvent): String? = event.getProperty<Uid>(Property.UID).map { it.value }.orElse(null)

    private fun startOf(event: VEvent): Temporal? = event.getProperty<DtStart<Temporal>>(Property.DTSTART).map { it.date }.orElse(null)

    private fun isAllDay(event: VEvent): Boolean = startOf(event) is LocalDate

    private fun blocks(event: VEvent): Boolean {
        val cancelled = event.getProperty<Status>(Property.STATUS).map { it.value.equals(Status.VALUE_CANCELLED, ignoreCase = true) }.orElse(false)
        if (cancelled) return false
        val transp = event.getProperty<Transp>(Property.TRANSP).map { it.value.trim().uppercase() }.orElse(null)
        if (transp == Transp.VALUE_TRANSPARENT) return false
        return !isAllDay(event) || transp == Transp.VALUE_OPAQUE
    }

    private fun occurrences(event: VEvent, from: Instant, to: Instant): List<BusyInterval> {
        val start = startOf(event) ?: return emptyList()
        val allDay = start is LocalDate
        val periods = try {
            event.calculateRecurrenceSet<Temporal>(window(start, from, to))
        } catch (_: RuntimeException) {
            return emptyList() // one broken event must not hide the others
        }
        return periods.mapNotNull { period ->
            val s = period.start.toInstant(zone)
            val e = period.end.toInstant(zone)
            if (!e.isAfter(s) || !e.isAfter(from) || !s.isBefore(to)) null else BusyInterval(s, e, allDay)
        }
    }

    /** The window in the temporal type of the event's start, which ical4j needs to compare like with like. */
    private fun window(start: Temporal, from: Instant, to: Instant): Period<out Temporal> = when (start) {
        is LocalDate -> Period(from.atZone(zone).toLocalDate(), to.atZone(zone).toLocalDate())
        is LocalDateTime -> Period(from.atZone(zone).toLocalDateTime(), to.atZone(zone).toLocalDateTime())
        is ZonedDateTime -> Period(from.atZone(start.zone), to.atZone(start.zone))
        is OffsetDateTime -> Period(from.atOffset(ZoneOffset.UTC), to.atOffset(ZoneOffset.UTC))
        else -> Period(from, to)
    }

    private fun Temporal.toInstant(zone: ZoneId): Instant = when (this) {
        is Instant -> this
        is ZonedDateTime -> toInstant()
        is OffsetDateTime -> toInstant()
        is LocalDateTime -> atZone(zone).toInstant()
        is LocalDate -> atStartOfDay(zone).toInstant()
        else -> throw IllegalArgumentException("Unsupported temporal type")
    }

    companion object {
        const val MAX_INTERVALS = 5_000
        private const val SNIFF_BYTES = 2048
    }
}
