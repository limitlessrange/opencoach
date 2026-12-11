package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.model.ActivityFileStatus
import dev.garmincoach.core.model.HeartRateSample
import java.time.LocalDate
import java.time.LocalDateTime

/** Read model for one calendar day, joined across the wellness tables. */
data class DailyOverview(
    val date: LocalDate,
    val restingHeartRate: Int?,
    val steps: Int?,
    val stressAvg: Int?,
    val bodyBatteryMax: Int?,
    val bodyBatteryMin: Int?,
    val sleepScore: Int?,
    val sleepSeconds: Int?,
    val hrvLastNightAvg: Int?,
    val hrvStatus: String?,
)

data class ActivityOverview(
    val activityId: Long,
    val name: String?,
    val typeKey: String?,
    val startTimeLocal: LocalDateTime?,
    val durationSeconds: Double?,
    val averageHeartRate: Double?,
    val maxHeartRate: Double?,
    val trainingLoad: Double?,
    val fileStatus: ActivityFileStatus,
    val heartRateSampleCount: Int,
)

/** Outbound read port (CQRS-light): the web layer reads through this, never through the write repositories. */
interface OverviewQueries {
    /** Newest first; a day appears if any wellness table has a row for it. */
    fun recentDays(userId: UserId, limit: Int): List<DailyOverview>

    /** Newest first by start time. */
    fun recentActivities(userId: UserId, limit: Int): List<ActivityOverview>

    /** Ordered by timestamp; empty if unknown (also when the activity is another user's). */
    fun activityHeartRate(userId: UserId, activityId: Long): List<HeartRateSample>
}
