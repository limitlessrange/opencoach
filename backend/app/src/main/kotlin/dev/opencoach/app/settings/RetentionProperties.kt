package dev.opencoach.app.settings

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * `garmincoach.retention.*` for what the SERVER keeps of Garmin's data (ADR 0046 section 2.1 and 2.2; env `OPENCOACH_RETENTION_RAW_DAYS`,
 * `OPENCOACH_RETENTION_FIT_FILE_DAYS`, `OPENCOACH_RETENTION_FAILED_FIT_FILE_DAYS`, `OPENCOACH_RETENTION_GARMIN_CRON`). What a PERSON chooses to keep is
 * `data_retention` (ADR 0049) and `own-cron`, which is read by its own job and is not bound here.
 *
 * `0` = keep for ever, for each of the three periods. The deletes are final: a cleared raw value and a deleted FIT file are not fetched again.
 */
@ConfigurationProperties("garmincoach.retention")
class RetentionProperties(
    /** Raw Garmin JSON is cleared (set to NULL) when its day is older than this. 1 to 29 counts as 30 ([rawDaysEffective]). */
    val rawDays: Int = 90,
    /** A FIT file whose decoders are finished is deleted when it was stored longer ago than this many days. */
    val fitFileDays: Int = 1,
    /** A FIT file that a decoder failed on is deleted after this many days. */
    val failedFitFileDays: Int = 30,
    val garminCron: String = "0 45 3 * * *",
) {
    init {
        require(rawDays >= 0) { "garmincoach.retention.raw-days must be 0 (keep for ever) or a number of days" }
        require(fitFileDays >= 0) { "garmincoach.retention.fit-file-days must be 0 (keep for ever) or a number of days" }
        require(failedFitFileDays >= 0) { "garmincoach.retention.failed-fit-file-days must be 0 (keep for ever) or a number of days" }
    }

    /** The days raw JSON is kept, or null for ever. The journal reads the heart-rate series up to 17 days back, so less than 30 is not allowed. */
    val rawDaysEffective: Int? get() = if (rawDays == 0) null else maxOf(rawDays, MIN_RAW_DAYS)

    val fitFileDaysEffective: Int? get() = fitFileDays.takeIf { it > 0 }

    val failedFitFileDaysEffective: Int? get() = failedFitFileDays.takeIf { it > 0 }

    /** True when [rawDays] was raised to [MIN_RAW_DAYS] (one WARN at the start). */
    val rawDaysRaised: Boolean get() = rawDays in 1 until MIN_RAW_DAYS

    companion object {
        const val MIN_RAW_DAYS = 30
    }
}
