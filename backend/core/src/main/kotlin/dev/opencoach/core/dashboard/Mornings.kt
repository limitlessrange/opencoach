package dev.opencoach.core.dashboard

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToLong

/** Which morning follows an activity, and when it starts (ADR 0007 §1). All dates are local to the zone the caller passes in. */
object Mornings {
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
}
