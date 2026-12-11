package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.Comparison
import dev.garmincoach.mobile.api.ComparisonSession
import dev.garmincoach.mobile.api.DataStatus
import dev.garmincoach.mobile.api.HeartRatePoint
import dev.garmincoach.mobile.api.HrvBand
import dev.garmincoach.mobile.api.Metric
import dev.garmincoach.mobile.api.MorningResponse
import dev.garmincoach.mobile.api.WorkoutDetail
import dev.garmincoach.mobile.api.WorkoutHeartRate
import dev.garmincoach.mobile.api.WorkoutResponse
import dev.garmincoach.mobile.api.WorkoutSummary
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.PACE_TYPES
import dev.garmincoach.mobile.format.formatPace
import dev.garmincoach.mobile.format.dateTimeParts
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.format.formatHoursMinutes
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.format.formatSigned
import dev.garmincoach.mobile.format.formatTypeKey
import dev.garmincoach.mobile.format.formatZoneTime
import dev.garmincoach.mobile.format.formatWeekdayShort
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.workoutsScreen
import kotlin.math.abs
import kotlin.math.roundToInt

// Trainingen in design v2 form (system.md §3 "Training", §8; mock `workout`). Structured API fields in, words and
// chart geometry out; nothing here invents a value the API did not send.

/** One ISO week (Monday first) of the list, newest week first, its workouts newest first. */
data class WorkoutWeek(val monday: CalendarDate, val items: List<WorkoutSummary>)

/** The four measurements of the mornings after, in the mock's order. */
enum class MorningMetric { HRV, RHR, SLEEP, BB }

/**
 * One row of the slope plot (§8.7): the value the morning BEFORE the session (from morning 1's `last7Days`), morning 1,
 * morning 2 (null while `NOT_YET`), and the row's own band ("your normal": Garmin's balanced HRV band, else the 28-day
 * mean ± 1 SD as ADR 0011 serialises it).
 */
data class SlopeRow(
    val metric: MorningMetric,
    val before: Double?,
    val morning1: Double?,
    val morning2: Double?,
    val morning2Pending: Boolean,
    val low: Double?,
    val high: Double?,
) {
    /** Morning 1 outside the band; null when either is unknown. */
    val outside: Boolean? get() = if (morning1 == null || low == null || high == null) null else morning1 < low || morning1 > high
    val diff: Double? get() = if (before == null || morning1 == null) null else morning1 - before
}

/** One bar of "Tijd per zone": zone 1..5, its bpm range in words, its seconds. */
data class ZoneRow(val zone: Int, val range: String, val seconds: Double?)

/** The heart-rate chart's y-domain (bpm) and x-ticks (minutes). */
data class HrScale(val low: Double, val high: Double, val tickMinutes: List<Int>, val totalSeconds: Double)

object WorkoutText {
    // ---------------------------------------------------------------- list

    /** Groups [items] (newest first, as the API sends them) by ISO week of their local start date. */
    fun weeks(items: List<WorkoutSummary>): List<WorkoutWeek> {
        val groups = LinkedHashMap<CalendarDate, MutableList<WorkoutSummary>>()
        items.forEach { w ->
            val date = localDate(w) ?: return@forEach
            val monday = date.plusDays(-(date.isoDayOfWeek - 1).toLong())
            groups.getOrPut(monday) { mutableListOf() } += w
        }
        return groups.map { (monday, list) -> WorkoutWeek(monday, list) }
    }

    /** "16–22 nov", or "26 okt – 1 nov" when the week spans two months. */
    fun weekRange(monday: CalendarDate, lang: Lang): String {
        val sunday = monday.plusDays(6)
        return if (monday.month == sunday.month) "${monday.day}–${formatDayShort(sunday.toString(), lang)}"
        else "${formatDayShort(monday.toString(), lang)} – ${formatDayShort(sunday.toString(), lang)}"
    }

    fun weekHeader(week: WorkoutWeek, lang: Lang): String {
        val total = week.items.mapNotNull { it.durationSeconds }.sum()
        return lang.workoutsScreen.weekHeader(weekRange(week.monday, lang), week.items.size, formatHoursMinutes(total))
    }

    /** D84: the pace "5:45" of a run or walk type (≥ 100 m, ≤ 30:00 /km), else null; never for a ride. */
    fun pace(w: WorkoutSummary): String? =
        if (w.typeKey in PACE_TYPES) formatPace(w.distanceMeters, w.durationSeconds) else null

    /** The parts of the meta line, in order: "za 21 nov" · "0:43" · "7,5 km" · "5:44 /km" (units keep a non-breaking space). */
    fun rowParts(w: WorkoutSummary, lang: Lang): List<String> {
        val date = localDate(w)?.toString()
        return listOfNotNull(
            "${formatWeekdayShort(date, lang)} ${formatDayShort(date, lang)}",
            w.durationSeconds?.let { formatHoursMinutes(it) },
            w.distanceMeters?.takeIf { it > 0 }?.let { "${formatNumber(it / 1000.0, lang, 1)}${Char(0xA0)}km" },
            pace(w)?.let { lang.workoutsScreen.pace(it) },
        )
    }

    /** The list row's meta line: "za 21 nov · 0:43 · 7,5 km · 5:44 /km" (the pace only for run and walk types). */
    fun rowMeta(w: WorkoutSummary, lang: Lang): String = rowParts(w, lang).joinToString(" · ")

    /**
     * The meta as drawn: a separator never starts a line (a non-breaking space before the dot), and at an accessibility size
     * ([stacked]) every part gets its own line.
     */
    fun rowDisplay(w: WorkoutSummary, lang: Lang, stacked: Boolean): String =
        rowParts(w, lang).joinToString(if (stacked) "\n" else "${Char(0xA0)}· ")

    /** The row's spoken label: the meta with the pace as "tempo 5:44 per kilometer" (D84). */
    fun rowSpoken(w: WorkoutSummary, lang: Lang): String {
        val parts = rowParts(w, lang).toMutableList()
        pace(w)?.let { parts[parts.lastIndex] = lang.workoutsScreen.paceSpoken(it) }
        return "${formatTypeKey(w.typeKey, lang)}, ${parts.joinToString(" · ")}"
    }

    fun localDate(w: WorkoutSummary): CalendarDate? =
        CalendarDate.parse((w.startTimeLocal ?: dateTimeParts(w.startTime)?.first)?.take(10))

    /** "19:00–19:56": the local start and start + duration (wrapping past midnight). */
    fun timeSpan(w: WorkoutSummary): String? {
        val start = w.startTimeLocal?.let { dateTimeParts(it) } ?: dateTimeParts(w.startTime) ?: return null
        val (h, m) = start.second.split(':').map { it.toInt() }
        val end = w.durationSeconds?.let { d ->
            val total = (h * 60 + m + (d / 60.0).roundToInt()).mod(24 * 60)
            "${(total / 60).toString().padStart(2, '0')}:${(total % 60).toString().padStart(2, '0')}"
        }
        return if (end == null) start.second else "${start.second}–$end"
    }

    // ---------------------------------------------------------------- zones and heart rate

    /** Minutes in zones 4 and 5; null when Garmin sent no time in zone 4 or 5. */
    fun zone45Minutes(timeInZone: List<Double?>?): Int? {
        val z4 = timeInZone?.getOrNull(3) ?: return null
        val z5 = timeInZone.getOrNull(4) ?: return null
        return ((z4 + z5) / 60.0).roundToInt()
    }

    /** "Zone 1 104–118" … "Zone 5 163+" from the five floors; a missing floor leaves the range empty. */
    /**
     * The footnote under "Tijd per zone". "Samen h:mm" only when the zones add up to the session (within a minute);
     * otherwise how much fell in the zones and that the rest was below zone 1 (a walk: 40 s of 0:20). Null without zone times.
     */
    fun zonesFoot(zones: List<ZoneRow>, durationSeconds: Double?, lang: Lang): String? {
        val times = zones.mapNotNull { it.seconds }
        if (times.isEmpty()) return null
        val t = lang.workoutsScreen
        val sum = times.sum()
        val head = when {
            durationSeconds == null || !durationSeconds.isFinite() || durationSeconds <= 0 -> t.zonesOnly(formatZoneTime(sum, lang))
            abs(durationSeconds - sum) <= 60.0 -> t.zonesTotal(formatHoursMinutes(durationSeconds))
            else -> t.zonesPartial(formatZoneTime(sum, lang), formatHoursMinutes(durationSeconds))
        }
        return "$head ${t.zonesNote}"
    }

    fun zoneRows(hr: WorkoutHeartRate): List<ZoneRow> {
        val floors = hr.zones?.floors.orEmpty()
        val times = hr.timeInZoneSeconds
        if (floors.isEmpty() && times == null) return emptyList()
        return (1..5).map { z ->
            val floor = floors.getOrNull(z - 1)
            val next = floors.getOrNull(z)
            val range = when {
                floor == null -> ""
                z == 5 || next == null -> "${floor.roundToInt()}+"
                else -> "${floor.roundToInt()}–${next.roundToInt() - 1}"
            }
            ZoneRow(z, range, times?.getOrNull(z - 1))
        }
    }

    /** The bpm floor of zone 4, the start of the hard minutes; null without zones. */
    private fun zone4Floor(hr: WorkoutHeartRate): Double? = hr.zones?.floors?.getOrNull(3)

    /**
     * HR never starts at zero (§8.5): about 90–195 bpm, widened to the data, so the zone 4–5 areas and the line both show.
     * Ticks every 5/10/15/30/60 minutes, at most five.
     */
    fun hrScale(hr: WorkoutHeartRate, durationSeconds: Double?): HrScale {
        val bpm = hr.points.map { it.bpm }
        val floors = hr.zones?.floors.orEmpty().filterNotNull()
        val low = minOf(90.0, (bpm.minOrNull() ?: 90.0) - 6)
        val top = maxOf((bpm.maxOrNull() ?: 150.0) + 8, (floors.maxOrNull() ?: 0.0) + 14)
        val total = maxOf(durationSeconds ?: 0.0, hr.points.lastOrNull()?.t ?: 0.0, 60.0)
        val minutes = total / 60.0
        val step = listOf(5, 10, 15, 30, 60, 120).first { minutes / it <= 4.0 }
        val ticks = (0..(minutes / step).toInt()).map { it * step }
        return HrScale(low, top, ticks, total)
    }

    /** The highest point (first one when tied). */
    fun peak(points: List<HeartRatePoint>): HeartRatePoint? = points.maxByOrNull { it.bpm }

    /**
     * Seconds at or above zone 4 in the first and second half of the session, each point counting until the next.
     */
    fun hardSecondsByHalf(hr: WorkoutHeartRate, durationSeconds: Double?): Pair<Double, Double>? {
        val floor = zone4Floor(hr) ?: return null
        val pts = hr.points
        if (pts.isEmpty()) return null
        val end = maxOf(durationSeconds ?: 0.0, pts.last().t)
        val half = end / 2
        var first = 0.0
        var second = 0.0
        pts.forEachIndexed { i, p ->
            if (p.bpm < floor) return@forEachIndexed
            val until = pts.getOrNull(i + 1)?.t ?: end
            // Split a stretch that crosses the middle.
            first += (minOf(until, half) - minOf(p.t, half)).coerceAtLeast(0.0)
            second += (maxOf(until, half) - maxOf(p.t, half)).coerceAtLeast(0.0)
        }
        return first to second
    }

    /** The takeaway above the HR chart: it names where the hard minutes fell (§8.1). */
    fun hrTakeaway(detail: WorkoutDetail, lang: Lang): String? {
        val t = lang.workoutsScreen
        val hr = detail.heartRate
        val peak = peak(hr.points) ?: return null
        val max = formatNumber(detail.workout.maxHeartRate ?: peak.bpm, lang)
        val halves = hardSecondsByHalf(hr, detail.workout.durationSeconds)
            ?: return t.hrNoZones(max, formatNumber(detail.workout.averageHeartRate ?: hr.points.map { it.bpm }.average(), lang))
        val (first, second) = halves
        val hard = first + second
        return when {
            hard < 60 -> t.hrBelowZone4(max)
            second / hard >= 0.6 -> t.hrSecondHalf()
            first / hard >= 0.6 -> t.hrFirstHalf()
            else -> t.hrSpread
        }
    }

    fun hrExplain(detail: WorkoutDetail, lang: Lang): String {
        val t = lang.workoutsScreen
        val peak = peak(detail.heartRate.points)
        val base = if (detail.heartRate.zones?.floors?.getOrNull(3) != null) t.hrExplain else t.hrExplainNoZones
        return if (peak == null) base else "$base ${t.hrPeak(formatNumber(peak.bpm, lang), (peak.t / 60).roundToInt())}"
    }

    // ---------------------------------------------------------------- the mornings after

    private fun metricOf(m: MorningResponse, metric: MorningMetric): Metric? = when (metric) {
        MorningMetric.HRV -> m.hrv
        MorningMetric.RHR -> m.restingHeartRate
        MorningMetric.SLEEP -> m.sleepScore
        MorningMetric.BB -> m.bodyBatteryAtWake
    }

    /** ADR 0011: HRV uses Garmin's balanced band when complete and not inverted, else the 28-day mean ± 1 SD. */
    fun band(metric: MorningMetric, m: Metric?, hrvBand: HrvBand?): Pair<Double, Double>? {
        if (metric == MorningMetric.HRV) {
            val lo = hrvBand?.balancedLow
            val hi = hrvBand?.balancedUpper
            if (lo != null && hi != null && lo <= hi) return lo to hi
        }
        val b = m?.baseline28d ?: return null
        val mean = b.mean ?: return null
        val sd = b.sd ?: return null
        if (!b.valid) return null
        return round1(mean - sd) to round1(mean + sd)
    }

    private fun round1(x: Double) = (x * 10).roundToInt() / 10.0

    fun slopeRows(response: WorkoutResponse): List<SlopeRow> {
        val m1 = response.mornings.firstOrNull { it.index == 1 } ?: response.mornings.getOrNull(0)
        val m2 = response.mornings.firstOrNull { it.index == 2 } ?: response.mornings.getOrNull(1)
        val m1Ok = m1?.status == DataStatus.OK
        val m2Ok = m2?.status == DataStatus.OK
        return MorningMetric.entries.map { metric ->
            val first = if (m1Ok) metricOf(m1, metric) else null
            val second = if (m2Ok) metricOf(m2, metric) else null
            // The value before = the morning-1 metric's own day before (its last7Days ends at morning 1).
            val before = first?.last7Days?.firstOrNull { it.date == response.before.date }?.value
            val band = band(metric, first ?: second, if (first != null) m1?.hrvBand else m2?.hrvBand)
            SlopeRow(
                metric = metric,
                before = before,
                morning1 = first?.value,
                morning2 = second?.value,
                morning2Pending = m2?.status == DataStatus.NOT_YET,
                low = band?.first,
                high = band?.second,
            )
        }
    }

    fun bothPending(response: WorkoutResponse): Boolean =
        response.mornings.isNotEmpty() && response.mornings.all { it.status == DataStatus.NOT_YET }

    /** "Ochtend 1: alle vier buiten je normaal. Ochtend 2 zie je na het synchroniseren op ma 23 nov." */
    fun morningsTakeaway(response: WorkoutResponse, lang: Lang): String {
        val t = lang.workoutsScreen
        val rows = slopeRows(response)
        val parts = mutableListOf<String>()
        response.mornings.sortedBy { it.index }.forEach { m ->
            when (m.status) {
                DataStatus.NOT_YET -> parts += t.morningPending(m.index, "${formatWeekdayShort(m.date, lang)} ${formatDayShort(m.date, lang)}")
                DataStatus.OK -> {
                    val judged = rows.mapNotNull { r ->
                        val v = if (m.index == 1) r.morning1 else r.morning2
                        if (v == null || r.low == null || r.high == null) null else v < r.low || v > r.high
                    }
                    if (judged.isNotEmpty()) parts += t.morningOutside(m.index, judged.count { it }, judged.size)
                }
                else -> Unit
            }
        }
        return parts.joinToString(" ")
    }

    // ---------------------------------------------------------------- recap

    /** The sentence(s) at the top of the detail (§3 "recap sentence"); null when there is nothing worth saying. */
    fun recap(detail: WorkoutDetail, lang: Lang): String? {
        val t = lang.workoutsScreen
        val type = formatTypeKey(detail.workout.typeKey, lang).lowercase()
        val current = detail.comparison.sessions.firstOrNull { it.current }
        val minutes = zone45Minutes(current?.timeInZoneSeconds ?: detail.heartRate.timeInZoneSeconds)
        val others = detail.comparison.sessions.filter { !it.current }.mapNotNull { zone45Minutes(it.timeInZoneSeconds) }
        val first = when {
            minutes == null -> null
            others.size >= 2 -> {
                val typical = others.average().roundToInt()
                val n = others.size + 1
                when {
                    others.all { minutes > it } -> t.recapHardest(type, n, minutes, typical)
                    others.all { minutes < it } -> t.recapLightest(type, n, minutes, typical)
                    else -> t.recapTypical(type, minutes, typical)
                }
            }
            minutes > 0 -> t.recapMinutes(minutes)
            else -> null
        }
        val m1 = detail.response.mornings.firstOrNull { it.index == 1 }
        val second = when (m1?.status) {
            DataStatus.NOT_YET -> t.recapMorningPending("${formatWeekdayShort(m1.date, lang)} ${formatDayShort(m1.date, lang)}")
            DataStatus.OK -> {
                val judged = slopeRows(detail.response).mapNotNull { it.outside }
                if (judged.isEmpty()) null else t.recapMorning(judged.count { it }, judged.size)
            }
            else -> null
        }
        return listOfNotNull(first, second).joinToString(" ").ifEmpty { null }
    }

    // ---------------------------------------------------------------- comparison

    /** Newest first, at most [limit], always including the current session. */
    fun comparisonRows(comparison: Comparison, limit: Int = 5): List<ComparisonSession> {
        val newest = comparison.sessions.asReversed()
        val shown = newest.take(limit)
        val current = newest.firstOrNull { it.current }
        return if (current == null || current in shown) shown else shown.dropLast(1) + current
    }

    fun comparisonTakeaway(comparison: Comparison, typeKey: String?, lang: Lang): String {
        val t = lang.workoutsScreen
        val type = formatTypeKey(typeKey ?: comparison.typeKey, lang).lowercase()
        val ordered = comparison.sessions
        val index = ordered.indexOfFirst { it.current }
        val current = ordered.getOrNull(index)
        // The sessions before this one, newest first, at most four (the table's other rows).
        val previous = (if (index >= 0) ordered.subList(0, index) else ordered).asReversed().take(4)
        if (current == null || previous.isEmpty()) return t.compareFirst(type)
        val parts = mutableListOf<String>()
        val mine = zone45Minutes(current.timeInZoneSeconds)
        val theirs = previous.mapNotNull { zone45Minutes(it.timeInZoneSeconds) }
        if (mine != null && theirs.isNotEmpty()) {
            parts += when {
                theirs.all { mine > it } -> t.compareMore(theirs.size)
                theirs.all { mine < it } -> t.compareLess(theirs.size)
                else -> t.compareSome(theirs.count { it > mine }, theirs.size)
            }
        }
        val score = current.nextMorning?.takeIf { it.status == DataStatus.OK }?.readinessScore
        val typical = comparison.typical?.nextMorningReadinessScore
        if (score != null && typical != null) {
            val diff = score - typical
            val direction = if (abs(diff) < 3) 0 else if (diff < 0) -1 else 1
            parts += t.compareReadiness(formatNumber(score, lang), formatNumber(typical, lang), direction)
        }
        return parts.joinToString(" ").ifEmpty { t.compareFirst(type) }
    }

    // ---------------------------------------------------------------- formatting

    /** A slope/table value in its unit's natural precision: whole numbers for all four measurements. */
    fun value(v: Double?, lang: Lang): String = formatNumber(v, lang)

    fun diff(v: Double?, lang: Lang): String = formatSigned(v, lang, 0)
}
