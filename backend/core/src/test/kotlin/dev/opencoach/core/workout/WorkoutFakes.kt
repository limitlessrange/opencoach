package dev.opencoach.core.workout

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.HeartRateSample
import dev.opencoach.core.model.HeartRateZoneRow
import dev.opencoach.core.workout.port.WorkoutQueries
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/** In-memory [WorkoutQueries] keyed by [UserId]; the plain properties are [TEST_USER]'s rows, [of] reaches others. */
class FakeWorkoutQueries : WorkoutQueries {
    class Rows {
        val activities = mutableListOf<WorkoutActivity>()
        val samples = mutableMapOf<Long, List<HeartRateSample>>()
        val routes = mutableMapOf<Long, List<dev.opencoach.core.model.RoutePoint>>()
        val zones = mutableMapOf<String, HeartRateZoneRow>()
        val sleepEnds = sortedMapOf<LocalDate, Instant>()
        /** ADR 0027 N4: the latest arrival or feel change of the activities of a local date, set by the test. */
        val changes = mutableMapOf<LocalDate, Instant>()
        /** When the feel of an activity of a local date was last saved, set by the test; the port reports the later of this and [changes]. */
        val feels = mutableMapOf<LocalDate, Instant>()
    }

    private val rows = mutableMapOf<UserId, Rows>()

    fun of(user: UserId): Rows = rows.getOrPut(user) { Rows() }

    val activities get() = of(TEST_USER).activities
    val samples get() = of(TEST_USER).samples
    val routes get() = of(TEST_USER).routes
    val zones get() = of(TEST_USER).zones
    val sleepEnds get() = of(TEST_USER).sleepEnds

    override fun activity(userId: UserId, id: Long) = of(userId).activities.firstOrNull { it.id == id }

    override fun activities(userId: UserId, type: String?, before: WorkoutCursor?, limit: Int) = of(userId).activities
        .filter { (type == null || it.typeKey == type) && (before == null || it.startTime.isBefore(before.startTime) ||
            (before.id?.let { id -> it.startTime == before.startTime && it.id < id } == true)) }
        .sortedWith(compareByDescending<WorkoutActivity> { it.startTime }.thenByDescending { it.id }).take(limit)

    var typeCountCalls = 0

    override fun typeCounts(userId: UserId) = also { typeCountCalls++ }.of(userId).activities.mapNotNull { it.typeKey }
        .groupingBy { it }.eachCount()
        .map { TypeCount(it.key, it.value) }.sortedWith(compareByDescending<TypeCount> { it.count }.thenBy { it.typeKey })

    override fun earlierOfType(userId: UserId, typeKey: String, before: Instant, beforeId: Long, limit: Int) = of(userId).activities
        .filter { it.typeKey == typeKey && (it.startTime.isBefore(before) || (it.startTime == before && it.id < beforeId)) }
        .sortedWith(compareByDescending<WorkoutActivity> { it.startTime }.thenByDescending { it.id }).take(limit)

    override fun startingBetween(userId: UserId, from: Instant, toExclusive: Instant) = of(userId).activities
        .filter { !it.startTime.isBefore(from) && it.startTime.isBefore(toExclusive) }.sortedBy { it.startTime }

    override fun startingOnLocalDate(userId: UserId, date: LocalDate) = of(userId).activities
        .filter { it.startTimeLocal?.toLocalDate() == date }.sortedBy { it.startTime }

    var latestChangeCalls = 0

    override fun latestChangeOn(userId: UserId, date: LocalDate, from: Instant, toExclusive: Instant): Instant? =
        also { latestChangeCalls++ }.of(userId).let { listOfNotNull(it.changes[date], it.feels[date]).maxOrNull() }

    override fun heartRate(userId: UserId, activityId: Long) = of(userId).samples[activityId].orEmpty().sortedBy { it.timestamp }

    override fun lastHeartRateTimestamps(userId: UserId, activityIds: Collection<Long>) =
        activityIds.mapNotNull { id -> of(userId).samples[id]?.maxOfOrNull { it.timestamp }?.let { id to it } }.toMap()

    override fun routePoints(userId: UserId, activityId: Long) = of(userId).routes[activityId].orEmpty()

    override fun heartRateZones(userId: UserId, sport: String) = of(userId).zones[sport]

    override fun sleepEnds(userId: UserId, from: LocalDate, to: LocalDate) = of(userId).sleepEnds.filterKeys { it in from..to }
}

fun at(text: String): Instant = Instant.parse(text)

fun workout(
    id: Long,
    start: String,
    typeKey: String? = "basketball",
    durationSeconds: Double? = 3600.0,
    averageHeartRate: Double? = 140.0,
    trainingLoad: Double? = 100.0,
    zoneSeconds: List<Double?>? = null,
    hasRoute: Boolean = false,
) = WorkoutActivity(
    id = id, name = "W$id", typeKey = typeKey, startTime = at(start),
    startTimeLocal = LocalDateTime.ofInstant(at(start), ZoneOffset.UTC), durationSeconds = durationSeconds,
    distanceMeters = null, averageHeartRate = averageHeartRate, maxHeartRate = 180.0, calories = 800.0,
    aerobicTrainingEffect = 3.0, anaerobicTrainingEffect = 1.0, trainingEffectLabel = "TEMPO",
    trainingLoad = trainingLoad, bodyBatteryDifference = -10.0, recoveryHeartRate = null,
    hrTimeInZoneSeconds = zoneSeconds, hasHeartRate = true, hasRoute = hasRoute,
)
