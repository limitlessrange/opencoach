package dev.garmincoach.core.port

import dev.garmincoach.core.food.GarminFoodLog
import dev.garmincoach.core.model.ActivityDetail
import dev.garmincoach.core.model.ActivityFile
import dev.garmincoach.core.model.ActivitySummary
import dev.garmincoach.core.model.BodyBatteryRecord
import dev.garmincoach.core.model.DailyHeartRate
import dev.garmincoach.core.model.DailySummary
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.model.FitnessAgeRecord
import dev.garmincoach.core.model.HeartRateZones
import dev.garmincoach.core.model.HrvRecord
import dev.garmincoach.core.model.SleepRecord
import dev.garmincoach.core.model.StressRecord
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.model.Vo2MaxRecord
import dev.garmincoach.core.model.WeightEntry
import dev.garmincoach.core.model.WeightGoal
import java.time.LocalDate

/**
 * Outbound port: where Garmin data comes from. Implemented in `app` on top of `garmin-client`.
 *
 * Callers pass ranges that respect [dev.garmincoach.core.sync.SyncStream.maxChunkDays]; implementations
 * do not split ranges. Failures are reported as [GarminSourceException] subtypes only.
 */
interface GarminDataSource {
    fun dailySummaries(range: DateRange): List<DailySummary>
    fun sleep(range: DateRange): List<SleepRecord>
    fun hrv(range: DateRange): List<HrvRecord>
    fun bodyBattery(range: DateRange): List<BodyBatteryRecord>
    fun stress(range: DateRange): List<StressRecord>
    fun vo2Max(range: DateRange): List<Vo2MaxRecord>
    fun dailyHeartRate(date: LocalDate): DailyHeartRate?
    fun fitnessAge(asOf: LocalDate): FitnessAgeRecord?
    fun heartRateZones(): List<HeartRateZones>

    /** Every weigh-in whose local calendar date is within [range] (ADR 0021 section 7). */
    fun weight(range: DateRange): List<WeightEntry>

    /** The latest effective weight goal in grams as of [asOf] (looking one year ahead); null when Garmin has none. */
    fun weightGoal(asOf: LocalDate): WeightGoal?

    /**
     * Garmin's food log of one calendar day (ADR 0022 section 4): day totals and every logged item. Null when Garmin
     * has nothing for the day (an empty body); a day with a log but no items is a log with no items.
     */
    fun foodLog(date: LocalDate): GarminFoodLog?

    /**
     * One page of activities whose local start date is within [range], newest first. [offset] and [limit] count
     * RAW elements of Garmin's list: see [ActivityPage.fetched].
     */
    fun activities(range: DateRange, offset: Int, limit: Int): ActivityPage
    fun activityDetail(activityId: Long): ActivityDetail

    /** Downloads the original file and decodes its HR series. Throws [GarminSourceException.NotFound] or [GarminSourceException.Forbidden] if Garmin has none for us. */
    fun activityFile(activityId: Long): ActivityFile
}

/**
 * Outbound port: the [GarminDataSource] of one user, which uses only that user's own Garmin key (ADR 0019 section 3).
 * A key is never used for another user's sync.
 */
fun interface GarminDataSources {
    fun forUser(userId: UserId): GarminDataSource
}

/**
 * A page of activity search results. [fetched] is the number of elements Garmin returned, including records the
 * adapter had to skip (no id), so it is the only number that may advance the paging offset. A page is the last one
 * only when [fetched] is 0: this stays correct even if Garmin caps `limit` below what was asked.
 */
data class ActivityPage(val activities: List<ActivitySummary>, val fetched: Int) {
    init {
        require(fetched >= activities.size) { "fetched ($fetched) cannot be smaller than the mapped activities (${activities.size})" }
    }
}

sealed class GarminSourceException(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {
    /** Key missing, invalid or expired (also a 401 that persisted after one token refresh). Aborts the whole run. */
    class Unauthorized(message: String, cause: Throwable? = null) : GarminSourceException(message, cause)

    /** Still throttled after the client's own back-off. Aborts the whole run; next scheduled run resumes. */
    class RateLimited(message: String, cause: Throwable? = null) : GarminSourceException(message, cause)

    /** The thread running the sync was interrupted (shutdown). Aborts the whole run. */
    class Interrupted(message: String, cause: Throwable? = null) : GarminSourceException(message, cause)

    /** The requested resource does not exist (HTTP 404). */
    class NotFound(message: String, cause: Throwable? = null) : GarminSourceException(message, cause)

    /** This one resource is not accessible (HTTP 403 on a data request). The credentials are fine: never aborts the run. */
    class Forbidden(message: String, cause: Throwable? = null) : GarminSourceException(message, cause)

    /** Anything else (5xx, timeouts, unparseable payload). Fails the current stream only. */
    class Unavailable(message: String, cause: Throwable? = null) : GarminSourceException(message, cause)
}
