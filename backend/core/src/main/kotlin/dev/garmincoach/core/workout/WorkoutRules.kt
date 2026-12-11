package dev.garmincoach.core.workout

import dev.garmincoach.core.dashboard.Rounding
import dev.garmincoach.core.model.HeartRateSample
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToLong

/** The pure definitions of ADR 0007 §1. All dates are local to the zone the caller passes in. */
object WorkoutRules {
    const val MAX_POINTS = 300
    const val MIN_TYPICAL_VALUES = 3
    const val COMPARISON_SIZE = 10
    val RECOVERY_TOLERANCE: Duration = Duration.ofSeconds(15)
    private val WAKE_FALLBACK: LocalTime = LocalTime.NOON

    /** `start + duration`; without a duration the last HR sample, without samples the start. */
    fun activityEnd(start: Instant, durationSeconds: Double?, lastHeartRate: Instant?): Instant =
        if (durationSeconds != null) start.plusMillis((durationSeconds * 1000).roundToLong()) else lastHeartRate ?: start

    /**
     * Morning 1: the end's local date `E` when that date's sleep ended after the activity (it ended before the
     * wake, e.g. after midnight), else the day after. [sleepEndOnEndDate] is `sleep_end` of the row for `E`.
     */
    fun firstMorning(end: Instant, zone: ZoneId, sleepEndOnEndDate: Instant?): LocalDate {
        val endDate = end.atZone(zone).toLocalDate()
        return if (sleepEndOnEndDate != null && sleepEndOnEndDate.isAfter(end)) endDate else endDate.plusDays(1)
    }

    /** `sleep_end` of the morning, or 12:00 local when there is no row or no value. */
    fun wake(morning: LocalDate, sleepEnd: Instant?, zone: ZoneId): Instant =
        sleepEnd ?: morning.atTime(WAKE_FALLBACK).atZone(zone).toInstant()

    /** Positive = HR fell; each drop is null when the series has no usable sample (15 s tolerance after the target). */
    fun recoveryDrops(samples: List<HeartRateSample>, end: Instant): Pair<Int?, Int?> {
        val atEnd = samples.lastOrNull { !it.timestamp.isAfter(end) } ?: return null to null
        return drop(samples, end, atEnd.bpm, 60) to drop(samples, end, atEnd.bpm, 120)
    }

    private fun drop(samples: List<HeartRateSample>, end: Instant, hrAtEnd: Int, seconds: Long): Int? {
        val target = end.plusSeconds(seconds)
        val sample = samples.firstOrNull { !it.timestamp.isBefore(target) } ?: return null
        if (sample.timestamp.isAfter(target.plus(RECOVERY_TOLERANCE))) return null
        return hrAtEnd - sample.bpm
    }

    /** At most [MAX_POINTS] points: all samples, or one mean per non-empty equal time bucket (one point when all share a timestamp). [samples] ascending. */
    fun downsample(samples: List<HeartRateSample>, start: Instant): List<HeartRatePoint> {
        if (samples.size <= MAX_POINTS) return samples.map { HeartRatePoint(offset(start, it.timestamp), it.bpm) }
        val first = samples.first().timestamp
        val spanMillis = Duration.between(first, samples.last().timestamp).toMillis()
        val buckets = samples.groupBy { s ->
            val position = if (spanMillis == 0L) 0L else Duration.between(first, s.timestamp).toMillis() * MAX_POINTS / spanMillis
            minOf(position, (MAX_POINTS - 1).toLong())
        }
        return buckets.toSortedMap().values.map { bucket ->
            val sum = bucket.sumOf { it.bpm.toLong() }
            HeartRatePoint(offset(start, bucket.first().timestamp), BigDecimal(sum).divide(BigDecimal(bucket.size), 0, RoundingMode.HALF_UP).intValueExact())
        }
    }

    private fun offset(start: Instant, ts: Instant): Int = Duration.between(start, ts).seconds.toInt()

    /** Mean over the non-null [values], 1 decimal HALF_UP; null when fewer than [MIN_TYPICAL_VALUES] values. */
    fun typicalMean(values: List<Double?>): Double? {
        val present = values.filterNotNull()
        if (present.size < MIN_TYPICAL_VALUES) return null
        val sum = present.fold(BigDecimal.ZERO) { acc, v -> acc + BigDecimal.valueOf(v) }
        return sum.divide(BigDecimal(present.size), 1, RoundingMode.HALF_UP).toDouble()
    }

    fun roundInt(value: Double): Int = Rounding.roundToInt(BigDecimal.valueOf(value))

    fun round1(value: Double): Double = Rounding.round(value, 1)
}
