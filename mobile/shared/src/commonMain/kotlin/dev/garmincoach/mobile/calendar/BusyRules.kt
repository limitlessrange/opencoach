package dev.garmincoach.mobile.calendar

import dev.garmincoach.mobile.format.CalendarDate

/**
 * One busy interval as it leaves the phone (ADR 0023 sections 2 and 9): a timed `start` + `end` (instants with offset), optionally the
 * [sport] (a `PlannedKind` name) its title named, or an all-day `date` (never a sport). Nothing else.
 */
data class BusyInterval(val start: String? = null, val end: String? = null, val date: String? = null, val sport: String? = null)

/** The window one push covers: `from` .. `to` as "yyyy-MM-dd" (ADR 0023 section 4: today to today + 21 days). */
data class PushWindow(val from: String, val to: String)

/**
 * Which events count and what is sent of them (ADR 0023 sections 2, 3 and 5, rulings R2 and R3). Pure: the platform bridge hands over raw
 * [DeviceEvent]s, this decides. Tested in `:shared`.
 */
object BusyRules {
    const val WINDOW_DAYS = 21L
    /** The server's limits (section 5): at most 2000 intervals, none longer than 7 days. */
    const val MAX_INTERVALS = 2000
    private const val MAX_SPAN_SECONDS = 7L * 86_400

    fun window(today: String): PushWindow? {
        val d = CalendarDate.parse(today) ?: return null
        return PushWindow(d.toString(), d.plusDays(WINDOW_DAYS).toString())
    }

    /** Section 3: a timed event is busy unless free, declined or cancelled; an all-day one only when shown as Busy or Unavailable. */
    fun counts(e: DeviceEvent): Boolean =
        if (e.allDay) e.availability == EventAvailability.BUSY || e.availability == EventAvailability.UNAVAILABLE
        else e.availability != EventAvailability.FREE && !e.declined && !e.cancelled

    /**
     * The intervals to send for [window]: timed events clipped to the window's days (the server takes `from - 1` .. `to + 1`), cut into
     * pieces of at most 7 days, all-day events as one `date` per day inside the window; identical ones once, in start order, at most 2000.
     */
    fun intervals(events: List<DeviceEvent>, window: PushWindow): List<BusyInterval> {
        val from = CalendarDate.parse(window.from) ?: return emptyList()
        val to = CalendarDate.parse(window.to) ?: return emptyList()
        data class Timed(val start: Long, val end: Long, val offset: Int, val sport: String?)
        val timed = mutableListOf<Timed>()
        val days = linkedSetOf<CalendarDate>()
        for (e in events.filter(::counts)) {
            if (e.allDay) {
                val first = CalendarDate.parse(e.firstDate) ?: continue
                val last = CalendarDate.parse(e.lastDate) ?: first
                var d = maxOf(first, from)
                val end = minOf(last, to)
                while (d <= end) { days += d; d = d.plusDays(1) }
            } else {
                // The window's days in the event's own zone: from 00:00 of `from` to 00:00 after `to`.
                val lo = from.epochDay * 86_400 - e.offsetSeconds
                val hi = (to.epochDay + 1) * 86_400 - e.offsetSeconds
                var start = maxOf(e.startEpoch, lo)
                val end = minOf(e.endEpoch, hi)
                while (start < end) {
                    val pieceEnd = minOf(end, start + MAX_SPAN_SECONDS)
                    timed += Timed(start, pieceEnd, e.offsetSeconds, e.sport)
                    start = pieceEnd
                }
            }
        }
        // Identical intervals are sent once; when one of them names a sport, that one is kept (section 9).
        val out = timed.groupBy { it.start to it.end }.values.map { same -> same.firstOrNull { it.sport != null } ?: same.first() }
            .sortedBy { it.start }
            .map { BusyInterval(start = iso(it.start, it.offset), end = iso(it.end, it.offset), sport = it.sport) } +
            days.sorted().map { BusyInterval(date = it.toString()) }
        return out.take(MAX_INTERVALS)
    }

    /** An instant as "2026-12-01T09:00:00+01:00" in the zone of [offsetSeconds]. */
    fun iso(epoch: Long, offsetSeconds: Int): String {
        val local = epoch + offsetSeconds
        val date = CalendarDate.fromEpochDay(local.floorDiv(86_400L))
        val s = local.mod(86_400L).toInt()
        val sign = if (offsetSeconds < 0) "-" else "+"
        val o = kotlin.math.abs(offsetSeconds)
        return "${date}T${two(s / 3600)}:${two(s % 3600 / 60)}:${two(s % 60)}$sign${two(o / 3600)}:${two(o % 3600 / 60)}"
    }

    private fun two(n: Int) = n.toString().padStart(2, '0')
}
