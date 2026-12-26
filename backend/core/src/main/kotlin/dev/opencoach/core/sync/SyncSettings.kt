package dev.opencoach.core.sync

import dev.opencoach.core.sync.port.FailedRetryRule
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId

/**
 * ADR 0001 A1.8: the activity poll between full runs. [from] and [until] are local times in the sync zone (the poll runs in
 * `[from, until)`, no wrap past midnight); [interval] is the least time between two polls of a user and after their full run.
 */
data class ActivityPollSettings(
    val enabled: Boolean = true,
    val interval: Duration = Duration.ofMinutes(DEFAULT_INTERVAL_MINUTES),
    val from: LocalTime = LocalTime.of(DEFAULT_FROM_HOUR, 0),
    val until: LocalTime = LocalTime.of(DEFAULT_UNTIL_HOUR, 0),
    /** Pending activities whose detail and FIT file one poll fetches, newest first. */
    val maxEnrichments: Int = DEFAULT_MAX_ENRICHMENTS,
) {
    init {
        require(interval >= MIN_INTERVAL) { "activity-poll.interval must be at least 10 minutes" }
        require(from.isBefore(until)) { "activity-poll.from must be before activity-poll.until (no wrap past midnight)" }
        require(maxEnrichments in 0..MAX_ENRICHMENTS) { "activity-poll.max-enrichments must be 0 to 10" }
    }

    companion object {
        const val DEFAULT_INTERVAL_MINUTES = 20L
        const val DEFAULT_FROM_HOUR = 6
        const val DEFAULT_UNTIL_HOUR = 23
        const val DEFAULT_MAX_ENRICHMENTS = 3
        const val MAX_ENRICHMENTS = 10
        val MIN_INTERVAL: Duration = Duration.ofMinutes(10)
    }
}

/**
 * ADR 0034 section 3.5: the energy pull. For a user with Energie on and the current consent, the snapshot check uses [maxAge] instead
 * of the hourly one while the local time (sync zone, DST by local time) is in `[from, until)`, no wrap past midnight. The scheduler
 * decides who is such a user; core never reads a switch.
 */
data class EnergyPullSettings(
    val maxAge: Duration = Duration.ofMinutes(DEFAULT_MAX_AGE_MINUTES),
    val from: LocalTime = LocalTime.of(DEFAULT_FROM_HOUR, 0),
    val until: LocalTime = LocalTime.of(DEFAULT_UNTIL_HOUR, 0),
) {
    init {
        require(maxAge >= MIN_MAX_AGE) { "energy-pull.max-age must be at least 10 minutes" }
        require(from.isBefore(until)) { "energy-pull.from must be before energy-pull.until (no wrap past midnight)" }
    }

    /** True when [instant], read as local time in [zone], is in `[from, until)`. */
    fun inWindow(instant: java.time.Instant, zone: ZoneId): Boolean {
        val local = instant.atZone(zone).toLocalTime()
        return !local.isBefore(from) && local.isBefore(until)
    }

    companion object {
        const val DEFAULT_MAX_AGE_MINUTES = 15L
        const val DEFAULT_FROM_HOUR = 6
        const val DEFAULT_UNTIL_HOUR = 23
        val MIN_MAX_AGE: Duration = Duration.ofMinutes(10)
    }
}

data class SyncSettings(
    /** Calendar dates are resolved in this zone (the zone the watch is set to). */
    val zone: ZoneId,
    /** How far back the initial import goes for RANGE streams. */
    val backfillDays: Int = 180,
    /** How far back the initial import goes for PER_DAY streams (1 request per day). */
    val perDayBackfillDays: Int = 14,
    /** Incremental sync re-fetches this many days before `newestSyncedDate` (late sleep/HRV, partial "today", calendar-date
     * mismatch with Garmin's zone). Must be >= 1. */
    val overlapDays: Int = 3,
    /** Page size for activity search. */
    val activityPageSize: Int = 100,
    /** Max activities whose detail/FIT is fetched per run; bounds request volume. */
    val maxActivityEnrichmentsPerRun: Int = 50,
    /** Failed attempts before an activity's detail, or its FIT file, is marked FAILED (counted separately). */
    val maxActivityEnrichmentAttempts: Int = 3,
    /** ADR 0048 R41: attempts at a day Garmin refuses before that day no longer fails its stream. */
    val maxRefusedDayAttempts: Int = 3,
    /** ADR 0048 R41: a run stops walking after this many refused days that were not known yet; bounds the calls into an outage. */
    val maxNewlyRefusedDaysPerRun: Int = 5,
    /** ADR 0048 R38: how a FAILED detail or file is tried again, and (R41) a day that was given up on. */
    val failedRetry: FailedRetryRule = FailedRetryRule(),
    /** Max stored FIT files re-decoded for their route per run (ADR 0009 §6); no Garmin call. */
    val maxRouteDecodesPerRun: Int = 200,
    /** Max stored FIT files re-decoded for their sets and workout per run (ADR 0015 section 3); no Garmin call. */
    val maxStrengthDecodesPerRun: Int = 200,
    /**
     * ADR 0031 A8.2: after a weigh-in refresh hit a Garmin rate limit, every refresh in the process answers FAILED without a
     * Garmin call for this long (the client's max back-off, ADR 0001/0019 U6).
     */
    val refreshRateLimitPause: Duration = Duration.ofSeconds(60),
    /** ADR 0001 A1: the daytime poll of the activity list. */
    val activityPoll: ActivityPollSettings = ActivityPollSettings(),
    /** ADR 0001 A2.5: a startup round skips a user whose last completed run is at most this old; zero = never skip. */
    val startupSkipWithin: Duration = Duration.ofMinutes(30),
    /** ADR 0001 A2.1: the food log is quiet when the user has no Garmin food in the last this many days. */
    val foodLogQuietDays: Int = 30,
    /** ADR 0034 section 3.5: the 15-minute pull for Energie users. */
    val energyPull: EnergyPullSettings = EnergyPullSettings(),
) {
    init {
        require(!startupSkipWithin.isNegative) { "startup-skip-within must not be negative (0 = never skip)" }
        require(foodLogQuietDays in 1..365) { "food-log-quiet-days must be 1 to 365" }
        require(backfillDays >= 1 && perDayBackfillDays >= 1)
        // At least one day: the zone of `today` can differ from the zone Garmin used for its calendar dates.
        require(overlapDays >= 1) { "overlapDays must be at least 1" }
        require(activityPageSize in 1..1000 && maxActivityEnrichmentsPerRun >= 0 && maxActivityEnrichmentAttempts >= 1)
        require(maxRefusedDayAttempts >= 1 && maxNewlyRefusedDaysPerRun >= 1)
        require(maxRouteDecodesPerRun >= 0 && maxStrengthDecodesPerRun >= 0)
    }
}
