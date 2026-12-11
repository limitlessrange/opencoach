package dev.garmincoach.mobile.format

import dev.garmincoach.mobile.api.MetricUnit
import dev.garmincoach.mobile.i18n.Lang
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToLong

// Number and date formatting as frontend/lib/format.ts does it with Intl for nl-NL and en-GB. No Intl here, so the
// two locales are spelled out: nl-NL "1.234,5", en-GB "1,234.5"; dates never shift with the device's zone except
// instants (with Z or an offset), which are shown in the device's zone like the browser does.

const val DASH = "—"

/** Half away from zero, like Intl's default rounding. */
private fun roundHalfUp(x: Double, digits: Int): Long {
    val scaled = abs(x) * 10.0.pow(digits)
    // A tiny nudge so 1.005 * 100 = 100.49999 rounds like the decimal it was written as.
    return floor(scaled + 0.5 + 1e-9).toLong()
}

fun formatNumber(value: Double?, lang: Lang, fractionDigits: Int = 0): String {
    if (value == null || !value.isFinite()) return DASH
    val units = roundHalfUp(value, fractionDigits)
    val factor = 10.0.pow(fractionDigits).roundToLong()
    val whole = (units / factor).toString()
    val fraction = (units % factor).toString().padStart(fractionDigits, '0')
    val (group, decimal) = if (lang == Lang.NL) '.' to ',' else ',' to '.'
    val grouped = whole.reversed().chunked(3).joinToString(group.toString()).reversed()
    val negative = value < 0 && units != 0L
    return (if (negative) "-" else "") + grouped + if (fractionDigits > 0) "$decimal$fraction" else ""
}


/** Seconds to h:mm (27000 -> "7:30"). */
fun formatHoursMinutes(seconds: Double?): String {
    if (seconds == null || !seconds.isFinite() || seconds < 0) return DASH
    val totalMinutes = roundHalfUp(seconds / 60.0, 0)
    return "${totalMinutes / 60}:${(totalMinutes % 60).toString().padStart(2, '0')}"
}

/** Seconds to m:ss under an hour, h:mm:ss otherwise. */
fun formatDuration(seconds: Double?): String {
    if (seconds == null || !seconds.isFinite() || seconds < 0) return DASH
    val total = roundHalfUp(seconds, 0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val ss = (total % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$ss" else "$m:$ss"
}

/**
 * Types that get a pace (ADR 0014 S16c, D84: PlannedKind RUN + WALK). Never a speed for rides: one unit, not asked for.
 * Mirrors the web's `PACE_TYPES` (frontend/lib/workouts.ts).
 */
val PACE_TYPES: Set<String> = setOf("running", "treadmill_running", "trail_running", "walking", "hiking")

/**
 * Minutes per kilometre as "5:45" (D84): at least 100 m, and a pace of at most 30:00 per km (slower is a pause, not a pace);
 * null otherwise. Seconds are rounded half up.
 */
fun formatPace(distanceMeters: Double?, durationSeconds: Double?): String? {
    if (distanceMeters == null || durationSeconds == null || !distanceMeters.isFinite() || !durationSeconds.isFinite()) return null
    if (distanceMeters < 100.0 || durationSeconds <= 0.0) return null
    val perKm = roundHalfUp(durationSeconds / (distanceMeters / 1000.0), 0)
    if (perKm > 30 * 60) return null
    return "${perKm / 60}:${(perKm % 60).toString().padStart(2, '0')}"
}

/** Signed with a real minus: 3.6 -> "+3,6", -2.1 -> "−2,1", 0 -> "0,0". */
fun formatSigned(value: Double?, lang: Lang, fractionDigits: Int = 1): String {
    if (value == null || !value.isFinite()) return DASH
    val size = formatNumber(abs(value), lang, fractionDigits)
    if (roundHalfUp(value, fractionDigits) == 0L) return size
    return if (value > 0) "+$size" else "−$size"
}

/** A metric value with its unit: seconds as h:mm, "58 ms", "55 bpm", "50 min", bare otherwise. */
fun formatMetricValue(value: Double?, unit: MetricUnit, lang: Lang): String {
    if (value == null || !value.isFinite()) return DASH
    return when (unit) {
        MetricUnit.seconds -> formatHoursMinutes(value)
        MetricUnit.ms -> "${formatNumber(value, lang)} ms"
        MetricUnit.bpm -> "${formatNumber(value, lang)} bpm"
        MetricUnit.minutes -> "${formatNumber(value, lang)} min"
        MetricUnit.ratio -> formatNumber(value, lang, 2)
        else -> formatNumber(value, lang)
    }
}

/** "8,4 km" from metres. */
fun formatDistanceKm(meters: Double?, lang: Lang): String = if (meters == null) DASH else "${formatNumber(meters / 1000.0, lang, 1)} km"

/** Zone time (lib/workouts.ts formatZoneTime): "45 s", "12 min", "1 u 05 min". */
fun formatZoneTime(seconds: Double?, lang: Lang): String {
    if (seconds == null || !seconds.isFinite() || seconds < 0) return DASH
    val total = roundHalfUp(seconds, 0).toInt()
    val f = lang.dict.workouts
    if (total < 60) return f.zoneSeconds(total)
    val minutes = roundHalfUp(total / 60.0, 0).toInt()
    if (minutes < 60) return f.zoneMinutes(minutes)
    return f.zoneHours(minutes / 60, (minutes % 60).toString().padStart(2, '0'))
}

/** A Garmin code in words: a known name, else "SOME_CODE" -> "Some code". */
fun formatCode(value: String?, lang: Lang): String {
    if (value.isNullOrEmpty()) return DASH
    lang.dict.day.codes[value]?.let { return it }
    val words = value.split('_').filter { it.isNotEmpty() }.joinToString(" ").lowercase()
    return if (words.isEmpty()) value else words.replaceFirstChar { it.uppercaseChar() }
}

/** A Garmin open-set label (sleep qualifier): a known name, else the humanised code. */
fun formatLabel(value: String?, lang: Lang): String = lang.dict.day.labels[value] ?: formatCode(value, lang)

/** The long name of a workout type ("strength_training" -> "Krachttraining" / "Strength training"); null -> Other. */
fun formatTypeKey(typeKey: String?, lang: Lang): String {
    val w = lang.dict.workouts
    if (typeKey.isNullOrEmpty()) return w.other
    return w.types[typeKey] ?: formatCode(typeKey, lang)
}
