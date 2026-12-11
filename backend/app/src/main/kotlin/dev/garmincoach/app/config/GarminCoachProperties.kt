package dev.garmincoach.app.config

import dev.garmincoach.core.status.Phase
import dev.garmincoach.core.sync.ActivityPollSettings
import dev.garmincoach.core.sync.EnergyPullSettings
import dev.garmincoach.core.sync.SyncSettings
import dev.garmincoach.garmin.GarminClientConfig
import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId

/** `garmincoach.garmin.*`: how the Garmin Personal API is reached. */
@ConfigurationProperties("garmincoach.garmin")
data class GarminProperties(
    val baseUrl: URI = URI.create("https://personal.connectapi.garmin.com"),
    val requestTimeout: Duration = Duration.ofSeconds(30),
    val minRequestInterval: Duration = Duration.ofMillis(250),
    val maxRateLimitRetries: Int = 3,
    val initialBackoff: Duration = Duration.ofSeconds(2),
    val maxBackoff: Duration = Duration.ofSeconds(60),
) {
    fun toClientConfig() = GarminClientConfig(
        baseUrl = baseUrl,
        requestTimeout = requestTimeout,
        maxRateLimitRetries = maxRateLimitRetries,
        initialBackoff = initialBackoff,
        maxBackoff = maxBackoff,
        minRequestInterval = minRequestInterval,
    )
}

/** `garmincoach.sync.*`: what and when to sync. */
@ConfigurationProperties("garmincoach.sync")
data class SyncProperties(
    val enabled: Boolean = true,
    val zone: ZoneId = ZoneId.systemDefault(),
    val backfillDays: Int = 180,
    val perDayBackfillDays: Int = 14,
    val overlapDays: Int = 3,
    val activityPageSize: Int = 100,
    val maxActivityEnrichmentsPerRun: Int = 50,
    val maxActivityEnrichmentAttempts: Int = 3,
    val maxRouteDecodesPerRun: Int = 200,
    val maxStrengthDecodesPerRun: Int = 200,
    val runOnStartup: Boolean = true,
    val dailyCron: String = "0 30 7 * * *",
    val frequentCron: String = "0 0 */2 * * *",
    // Bound for validation and documentation; @Scheduled reads the placeholder, not this property.
    val snapshotCheckInterval: Duration = Duration.ofMinutes(5),
    val snapshotMaxAge: Duration = Duration.ofMinutes(55),
    val snapshotFailureBackoff: Duration = Duration.ofMinutes(15),
    /** ADR 0001 A1.8: the daytime activity poll. */
    val activityPoll: ActivityPollProperties = ActivityPollProperties(),
    /** ADR 0001 A2.8: a startup round skips a user whose last completed run is at most this old (0 = never; negative fails the startup). */
    val startupSkipWithin: Duration = Duration.ofMinutes(30),
    /** ADR 0001 A2.8: the food log is quiet without Garmin food in this many days (1-365). */
    val foodLogQuietDays: Int = 30,
    /**
     * ADR 0034 section 3.1: `chunks` of every Body Battery report request (intervals per day; Garmin answers the low and
     * the high of each). 0 = do not send the parameter (the switch-off if Garmin refuses it); otherwise 1..288.
     */
    val bodyBatteryChunks: Int = 96,
    /** ADR 0034 section 3.5: the 15-minute pull of Energie users. */
    val energyPull: EnergyPullProperties = EnergyPullProperties(),
) {
    init {
        require(bodyBatteryChunks == 0 || bodyBatteryChunks in 1..MAX_BODY_BATTERY_CHUNKS) {
            "garmincoach.sync.body-battery-chunks must be 0 or 1..$MAX_BODY_BATTERY_CHUNKS"
        }
    }

    fun toSettings() = SyncSettings(
        startupSkipWithin = startupSkipWithin,
        foodLogQuietDays = foodLogQuietDays,
        activityPoll = activityPoll.toSettings(),
        energyPull = energyPull.toSettings(),
        zone = zone,
        backfillDays = backfillDays,
        perDayBackfillDays = perDayBackfillDays,
        overlapDays = overlapDays,
        activityPageSize = activityPageSize,
        maxActivityEnrichmentsPerRun = maxActivityEnrichmentsPerRun,
        maxActivityEnrichmentAttempts = maxActivityEnrichmentAttempts,
        maxRouteDecodesPerRun = maxRouteDecodesPerRun,
        maxStrengthDecodesPerRun = maxStrengthDecodesPerRun,
    )

    companion object {
        /** The most intervals a day can be divided into (5 minutes each). */
        const val MAX_BODY_BATTERY_CHUNKS = 288
    }
}

/** `garmincoach.sync.activity-poll.*` (ADR 0001 A1.8); [toSettings] validates, so a bad value fails the startup. */
data class ActivityPollProperties(
    val enabled: Boolean = true,
    val interval: Duration = Duration.ofMinutes(20),
    val from: LocalTime = LocalTime.of(6, 0),
    val until: LocalTime = LocalTime.of(23, 0),
    val maxEnrichments: Int = 3,
) {
    fun toSettings() = ActivityPollSettings(enabled, interval, from, until, maxEnrichments)
}

/**
 * `garmincoach.sync.energy-pull.*` (ADR 0034 section 3.5): [maxAge] of the snapshot check for Energie users (at least 10 minutes) inside
 * `[from, until)` local time (no wrap past midnight). Validated when bound, so a bad value fails the startup.
 */
data class EnergyPullProperties(
    val maxAge: Duration = Duration.ofMinutes(15),
    val from: LocalTime = LocalTime.of(6, 0),
    val until: LocalTime = LocalTime.of(23, 0),
) {
    init {
        toSettings()
    }

    fun toSettings() = EnergyPullSettings(maxAge, from, until)
}

/**
 * `garmincoach.status.*` (ADR 0014 S17). [phaseOverride] is DEV-ONLY (the stub's evening/after-session scenarios):
 * unset by default, and a WARN is logged at startup when it is set.
 */
@ConfigurationProperties("garmincoach.status")
data class StatusProperties(val phaseOverride: Phase? = null)

/** `garmincoach.scheduling.enabled`: switch off all timers (tests, one-off runs). */
@ConfigurationProperties("garmincoach.scheduling")
data class SchedulingProperties(val enabled: Boolean = true)
