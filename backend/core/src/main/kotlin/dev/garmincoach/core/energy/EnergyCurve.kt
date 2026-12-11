package dev.garmincoach.core.energy

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One Body Battery reading: Garmin's report point (its own timestamp) or our own sample (the minute we first saw the value). */
data class CurvePoint(val at: Instant, val level: Int)

/** ADR 0034 section 3.6: `GARMIN` = the report is fine (the line is Garmin's), `MIXED` = Garmin's night and wake, then our own samples. */
enum class CurveSource { GARMIN, MIXED }

/**
 * What [EnergyCurve.build] returns. [line] is the full-resolution line, [points] the display series (the last point of the line per local
 * quarter hour, at most one per slot), [now] the last point of the line. [source] is null exactly when [line] is empty.
 */
data class EnergyLine(
    val source: CurveSource?,
    val line: List<CurvePoint>,
    val points: List<CurvePoint>,
    val now: CurvePoint?,
    /** The time of the first own sample in the line; null for a `GARMIN` line and for a line without an own point. */
    val firstOwnAt: Instant? = null,
)

/**
 * ADR 0034 section 3.6 (pure): the day's Body Battery line from the Garmin report points `G` and our own samples `O`.
 *
 * - `G` is **fine** with at least [FINE_MIN_POINTS] points and a median gap between consecutive points of at most [FINE_MEDIAN_GAP] (the `chunks`
 *   request works). Then the line is `G` plus the newest `O` point when it is at least [OWN_APPEND_AFTER] newer than the last `G` point.
 * - Otherwise the line is the `G` points before the first `O` point, then `O`.
 * - A value outside 0..100 (either source) and a point after [asOf] are ignored (ADR 0034 section 9, V49 amendment).
 */
object EnergyCurve {
    const val FINE_MIN_POINTS = 3
    val FINE_MEDIAN_GAP: Duration = Duration.ofMinutes(60)
    val OWN_APPEND_AFTER: Duration = Duration.ofMinutes(5)
    const val SLOT_MINUTES = 15
    const val MAX_LEVEL = 100

    fun build(report: List<CurvePoint>, own: List<CurvePoint>, asOf: Instant, zone: ZoneId): EnergyLine {
        val g = clean(report, asOf)
        val o = clean(own, asOf)
        val fine = isFine(g)
        val line = when {
            fine -> {
                val newest = o.lastOrNull()
                val lastG = g.last()
                if (newest != null && !newest.at.isBefore(lastG.at.plus(OWN_APPEND_AFTER))) g + newest else g
            }
            o.isEmpty() -> g
            else -> g.filter { it.at.isBefore(o.first().at) } + o
        }
        val source = when {
            line.isEmpty() -> null
            fine -> CurveSource.GARMIN
            else -> CurveSource.MIXED
        }
        // A coarse line keeps every own sample, so its first own point is the first own sample; a fine line is Garmin's.
        val firstOwnAt = if (source == CurveSource.MIXED) o.firstOrNull()?.at else null
        return EnergyLine(source, line, slots(line, zone), line.lastOrNull(), firstOwnAt)
    }

    /** In time order, one point per instant (the last one given wins), levels 0..100 only, nothing after [asOf]. */
    private fun clean(points: List<CurvePoint>, asOf: Instant): List<CurvePoint> = points
        .filter { it.level in 0..MAX_LEVEL && !it.at.isAfter(asOf) }
        .sortedBy { it.at }
        .associateBy { it.at }
        .values.toList()

    private fun isFine(g: List<CurvePoint>): Boolean {
        if (g.size < FINE_MIN_POINTS) return false
        val gaps = g.zipWithNext { a, b -> Duration.between(a.at, b.at).toMillis() }.sorted()
        val mid = gaps.size / 2
        val median = if (gaps.size % 2 == 1) gaps[mid].toDouble() else (gaps[mid - 1] + gaps[mid]) / 2.0
        return median <= FINE_MEDIAN_GAP.toMillis()
    }

    /** The last point of the line per local quarter hour; an hour that repeats at the end of summer time shares its slots. */
    private fun slots(line: List<CurvePoint>, zone: ZoneId): List<CurvePoint> {
        val bySlot = LinkedHashMap<LocalDateTime, CurvePoint>()
        for (p in line) bySlot[slotOf(p.at, zone)] = p
        return bySlot.values.sortedBy { it.at }
    }

    private fun slotOf(at: Instant, zone: ZoneId): LocalDateTime {
        val local = LocalDateTime.ofInstant(at, zone).truncatedTo(ChronoUnit.MINUTES)
        return local.minusMinutes((local.minute % SLOT_MINUTES).toLong())
    }
}
