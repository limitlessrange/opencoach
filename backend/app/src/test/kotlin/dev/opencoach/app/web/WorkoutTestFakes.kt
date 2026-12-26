package dev.opencoach.app.web

import dev.opencoach.core.model.HeartRateSample
import dev.opencoach.core.model.HeartRateZoneRow
import dev.opencoach.core.model.UserId
import dev.opencoach.core.owner.*
import dev.opencoach.core.workout.TypeCount
import dev.opencoach.core.workout.WorkoutActivity
import dev.opencoach.core.workout.WorkoutCursor
import dev.opencoach.core.workout.port.WorkoutQueries
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** In-memory [WorkoutQueries] for the web slice tests. */
class FakeWorkoutQueries : WorkoutQueries {
    val activities = mutableListOf<WorkoutActivity>()
    val samples = mutableMapOf<Long, List<HeartRateSample>>()
    val routes = mutableMapOf<Long, List<dev.opencoach.core.model.RoutePoint>>()
    val zones = mutableMapOf<String, HeartRateZoneRow>()
    val sleepEnds = mutableMapOf<LocalDate, Instant>()

    fun reset() {
        activities.clear(); samples.clear(); routes.clear(); zones.clear(); sleepEnds.clear()
    }

    override fun activity(userId: UserId, id: Long) = activities.firstOrNull { it.id == id }
    override fun activities(userId: UserId, type: String?, before: WorkoutCursor?, limit: Int) = activities
        .filter { (type == null || it.typeKey == type) && (before == null || it.startTime.isBefore(before.startTime) ||
            (before.id?.let { id -> it.startTime == before.startTime && it.id < id } == true)) }
        .sortedWith(compareByDescending<WorkoutActivity> { it.startTime }.thenByDescending { it.id }).take(limit)
    override fun typeCounts(userId: UserId) = activities.mapNotNull { it.typeKey }.groupingBy { it }.eachCount()
        .map { TypeCount(it.key, it.value) }.sortedWith(compareByDescending<TypeCount> { it.count }.thenBy { it.typeKey })
    override fun earlierOfType(userId: UserId, typeKey: String, before: Instant, beforeId: Long, limit: Int) = activities
        .filter { it.typeKey == typeKey && (it.startTime.isBefore(before) || (it.startTime == before && it.id < beforeId)) }
        .sortedWith(compareByDescending<WorkoutActivity> { it.startTime }.thenByDescending { it.id }).take(limit)
    override fun startingBetween(userId: UserId, from: Instant, toExclusive: Instant) = activities
        .filter { !it.startTime.isBefore(from) && it.startTime.isBefore(toExclusive) }.sortedBy { it.startTime }
    override fun startingOnLocalDate(userId: UserId, date: LocalDate) = activities
        .filter { it.startTimeLocal?.toLocalDate() == date }.sortedBy { it.startTimeLocal }
    override fun latestChangeOn(userId: UserId, date: LocalDate, from: Instant, toExclusive: Instant): Instant? = null
    override fun heartRate(userId: UserId, activityId: Long) = samples[activityId].orEmpty().sortedBy { it.timestamp }
    override fun lastHeartRateTimestamps(userId: UserId, activityIds: Collection<Long>) =
        activityIds.mapNotNull { id -> samples[id]?.maxOfOrNull { it.timestamp }?.let { id to it } }.toMap()
    override fun routePoints(userId: UserId, activityId: Long) = routes[activityId].orEmpty()
    override fun heartRateZones(userId: UserId, sport: String) = zones[sport]
    override fun sleepEnds(userId: UserId, from: LocalDate, to: LocalDate) = sleepEnds.filterKeys { it in from..to }
}

/** Local time is the given text; start_time is the same wall clock read as UTC. */
fun sampleWorkout(id: Long, local: String, typeKey: String?, durationSeconds: Double?) = WorkoutActivity(
    id = id, name = "W$id", typeKey = typeKey,
    startTime = LocalDateTime.parse(local).toInstant(java.time.ZoneOffset.UTC),
    startTimeLocal = LocalDateTime.parse(local),
    durationSeconds = durationSeconds, distanceMeters = null, averageHeartRate = 142.4, maxHeartRate = 181.0,
    calories = 820.0, aerobicTrainingEffect = 3.44, anaerobicTrainingEffect = 1.9, trainingEffectLabel = "TEMPO",
    trainingLoad = 168.0, bodyBatteryDifference = -18.0, recoveryHeartRate = 31,
    hrTimeInZoneSeconds = listOf(600.0, 1500.0, 1800.0, 1200.0, 300.0), hasHeartRate = true,
)
