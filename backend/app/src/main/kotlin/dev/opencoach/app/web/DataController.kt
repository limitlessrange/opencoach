package dev.opencoach.app.web

import dev.opencoach.core.history.port.ActivityOverview
import dev.opencoach.core.history.port.DailyOverview
import dev.opencoach.core.history.port.OverviewQueries
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

data class DayResponse(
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

data class ActivityResponse(
    val activityId: Long,
    val name: String?,
    val typeKey: String?,
    val startTimeLocal: LocalDateTime?,
    val durationSeconds: Double?,
    val averageHeartRate: Double?,
    val maxHeartRate: Double?,
    val trainingLoad: Double?,
    val fileStatus: String,
    val heartRateSampleCount: Int,
)

data class HeartRateSampleResponse(val timestamp: Instant, val bpm: Int)

@RestController
@RequestMapping("/api")
class DataController(private val queries: OverviewQueries) {

    @GetMapping("/days")
    fun days(@RequestParam(defaultValue = "14") limit: Int, http: HttpServletRequest): List<DayResponse> =
        queries.recentDays(http.userId(), validLimit(limit)).map { it.toResponse() }

    @GetMapping("/activities")
    fun activities(@RequestParam(defaultValue = "20") limit: Int, http: HttpServletRequest): List<ActivityResponse> =
        queries.recentActivities(http.userId(), validLimit(limit)).map { it.toResponse() }

    @GetMapping("/activities/{id}/heart-rate")
    fun heartRate(@PathVariable id: Long, http: HttpServletRequest): List<HeartRateSampleResponse> =
        queries.activityHeartRate(http.userId(), id).map { HeartRateSampleResponse(it.timestamp, it.bpm) }

    private fun validLimit(limit: Int): Int {
        if (limit !in LIMIT_RANGE) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be between ${LIMIT_RANGE.first} and ${LIMIT_RANGE.last}")
        }
        return limit
    }

    private fun DailyOverview.toResponse() = DayResponse(
        date, restingHeartRate, steps, stressAvg, bodyBatteryMax, bodyBatteryMin, sleepScore, sleepSeconds, hrvLastNightAvg, hrvStatus,
    )

    private fun ActivityOverview.toResponse() = ActivityResponse(
        activityId, name, typeKey, startTimeLocal, durationSeconds, averageHeartRate, maxHeartRate, trainingLoad,
        fileStatus.name, heartRateSampleCount,
    )

    private companion object {
        val LIMIT_RANGE = 1..366
    }
}
