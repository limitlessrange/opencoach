package dev.opencoach.app.scheduling

import dev.opencoach.app.settings.RetentionProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.app.scope.UserScope
import jakarta.annotation.PostConstruct
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/** What one night's run may clear for one person (ADR 0046 section 2.1 and 2.2). A null cutoff means "keep for ever" for that part. */
data class GarminRetentionPlan(
    /** `calendar_date` strictly before this: the raw JSON goes. */
    val rawBeforeDate: LocalDate?,
    /** The same cutoff as an instant (`start_time`, `first_synced_at`, `synced_at`). */
    val rawBefore: Instant?,
    /** A finished FIT file stored before this goes. */
    val fitFileBefore: Instant?,
    /** A FIT file a decoder failed on, stored before this, goes. */
    val failedFitFileBefore: Instant?,
    val batchSize: Int,
    /** Rows (raw values plus files) one person loses in one night at most. */
    val maxRows: Int,
    /** FIT files one person has decoded a night at most, to cut their stored routes from the full track (ADR 0046 section 2.4); the rest waits a night. */
    val routeFileCuts: Int = ROUTE_FILE_CUTS_PER_NIGHT,
) {
    companion object {
        const val ROUTE_FILE_CUTS_PER_NIGHT = 200
    }
}

/**
 * [partsFailed]: parts (a table, the files) that a failure ended early; what they did before is counted and stays done.
 * [locationsStripped]: activities whose stored JSON lost its location keys; [routesTrimmed]: stored routes cut (ADR 0046 section 2.3 and 2.4).
 */
data class GarminRetentionResult(
    val rawCleared: Int,
    val filesDeleted: Int,
    val partsFailed: Int = 0,
    val locationsStripped: Int = 0,
    val routesTrimmed: Int = 0,
) {
    val total: Int get() = rawCleared + filesDeleted + locationsStripped + routesTrimmed
}

/** The deletes of [GarminDataRetention]. The caller runs in the person's `UserScope`. */
fun interface GarminRetentionStore {
    fun purge(userId: Long, plan: GarminRetentionPlan): GarminRetentionResult
}

/**
 * ADR 0046 section 2.1 and 2.2: a nightly job clears the raw Garmin JSON of rows older than `garmincoach.retention.raw-days` (to NULL, never `{}`) and
 * deletes the FIT files whose decoders are finished, for EVERY user, disabled ones too, each under its own [UserScope]. A failing user never stops
 * the others. The rules (which rows, 200 to a transaction, 20 000 per person per night) are the store's. Logs counts only, never a row's content.
 */
@Component
class GarminDataRetention(
    private val store: GarminRetentionStore,
    private val users: SyncUsers,
    private val settings: RetentionProperties,
    private val sync: SyncProperties,
    private val clock: Clock,
) {

    @PostConstruct
    fun warnWhenRaised() {
        if (settings.rawDaysRaised) {
            log.warn(
                "garmincoach.retention.raw-days={} is below {}: {} days are kept (the journal reads the heart-rate series up to 17 days back)",
                settings.rawDays, RetentionProperties.MIN_RAW_DAYS, RetentionProperties.MIN_RAW_DAYS,
            )
        }
    }

    @Scheduled(cron = "\${garmincoach.retention.garmin-cron:0 45 3 * * *}", zone = "\${garmincoach.sync.zone:}")
    fun purge(): Int {
        // Never returns early on "all three at 0": the parts that are not settings (location keys, the cut of stored routes, the files of a person whose
        // routes are off: ADR 0046 section 2.3 and 2.4) run every night, so a host that keeps raw and files for ever still gets them.
        val plan = plan()
        var done = 0
        for (userId in users.allUserIds()) {
            if (Thread.currentThread().isInterrupted) break
            try {
                val result = UserScope.run(userId.value) { store.purge(userId.value, plan) }
                if (result.total > 0 || result.partsFailed > 0) {
                    log.info(
                        "Garmin data retention: cleared raw of {} rows, deleted {} FIT files, took the location out of {} activities, cut {} routes " +
                            "of user {} ({} parts failed)",
                        result.rawCleared, result.filesDeleted, result.locationsStripped, result.routesTrimmed, userId.value, result.partsFailed,
                    )
                }
                done += result.total
            } catch (e: RuntimeException) {
                log.warn("Garmin data retention of user {} failed ({})", userId.value, e.javaClass.simpleName)
            }
        }
        return done
    }

    fun plan(): GarminRetentionPlan {
        val now = clock.instant()
        val today = LocalDate.now(clock.withZone(sync.zone))
        val rawDays = settings.rawDaysEffective?.toLong()
        return GarminRetentionPlan(
            rawBeforeDate = rawDays?.let { today.minusDays(it) },
            // A day is "older than N days" when its local midnight lies before the start of today minus N.
            rawBefore = rawDays?.let { today.minusDays(it).atStartOfDay(sync.zone).toInstant() },
            fitFileBefore = settings.fitFileDaysEffective?.let { now.minusSeconds(it * SECONDS_PER_DAY) },
            failedFitFileBefore = settings.failedFitFileDaysEffective?.let { now.minusSeconds(it * SECONDS_PER_DAY) },
            batchSize = BATCH,
            maxRows = MAX_ROWS_PER_PERSON,
        )
    }

    companion object {
        const val BATCH = 200
        const val MAX_ROWS_PER_PERSON = 20_000
        private const val SECONDS_PER_DAY = 86_400L
        private val log = LoggerFactory.getLogger(GarminDataRetention::class.java)
    }
}
