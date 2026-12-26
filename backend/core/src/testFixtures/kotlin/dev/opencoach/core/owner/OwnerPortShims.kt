package dev.opencoach.core.owner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.DayInputs
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.HeartRateSample
import dev.opencoach.core.model.HeartRateZoneRow
import dev.opencoach.core.model.RoutePoint
import dev.opencoach.core.history.port.ActivityOverview
import dev.opencoach.core.history.port.DailyOverview
import dev.opencoach.core.fitness.port.FitnessAgePoint
import dev.opencoach.core.effect.port.InsightSession
import dev.opencoach.core.effect.port.InsightsQueries
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.history.port.OverviewQueries
import dev.opencoach.core.status.port.ProgressPoint
import dev.opencoach.core.status.port.StatusQueries
import dev.opencoach.core.status.port.StatusSession
import dev.opencoach.core.journal.port.StoredBbEvent
import dev.opencoach.core.fitness.port.Vo2Point
import dev.opencoach.core.workout.port.WorkoutQueries
import dev.opencoach.core.workout.TypeCount
import dev.opencoach.core.workout.WorkoutActivity
import dev.opencoach.core.workout.WorkoutCursor
import java.time.Instant
import java.time.LocalDate
import dev.opencoach.core.journal.port.HeartRateSample as JournalHeartRateSample

/*
 * Read ports as the owner (the first user), for tests written before ADR 0019 made every read port take a UserId.
 * A test about isolation calls the port with an explicit UserId instead.
 */

fun OverviewQueries.recentDays(limit: Int): List<DailyOverview> = recentDays(TEST_USER, limit)
fun OverviewQueries.recentActivities(limit: Int): List<ActivityOverview> = recentActivities(TEST_USER, limit)
fun OverviewQueries.activityHeartRate(activityId: Long): List<HeartRateSample> = activityHeartRate(TEST_USER, activityId)

fun InsightsQueries.sessions(): List<InsightSession> = sessions(TEST_USER)

fun StatusQueries.sleepArrivals(range: DateRange): Map<LocalDate, Instant> = sleepArrivals(TEST_USER, range)
fun StatusQueries.vo2Max(range: DateRange): List<Vo2Point> = vo2Max(TEST_USER, range)
fun StatusQueries.fitnessAge(range: DateRange): List<FitnessAgePoint> = fitnessAge(TEST_USER, range)
fun StatusQueries.sessions(range: DateRange): List<StatusSession> = sessions(TEST_USER, range)
fun StatusQueries.progressSnapshots(range: DateRange): List<ProgressPoint> = progressSnapshots(TEST_USER, range)

fun DashboardInputs.days(range: DateRange): List<DayInputs> = days(TEST_USER, range)
fun DashboardInputs.bodyBatterySamples(from: Instant, to: Instant): List<BodyBatterySample> =
    bodyBatterySamples(TEST_USER, listOf(from..to))
fun DashboardInputs.dailyTrainingLoad(range: DateRange): Map<LocalDate, Double> = dailyTrainingLoad(TEST_USER, range)
fun DashboardInputs.firstStoredDay(): LocalDate? = firstStoredDay(TEST_USER)
fun DashboardInputs.lastSyncedAt(): Instant? = lastSyncedAt(TEST_USER)

fun JournalQueries.bodyBatteryEvents(from: LocalDate, to: LocalDate): List<StoredBbEvent> =
    bodyBatteryEvents(TEST_USER, from, to)
fun JournalQueries.bodyBatteryDays(from: LocalDate, to: LocalDate): Set<LocalDate> = bodyBatteryDays(TEST_USER, from, to)
fun JournalQueries.heartRateSamples(from: Instant, to: Instant): List<JournalHeartRateSample> =
    heartRateSamples(TEST_USER, from, to)

fun WorkoutQueries.activity(id: Long): WorkoutActivity? = activity(TEST_USER, id)
fun WorkoutQueries.activities(type: String?, before: WorkoutCursor?, limit: Int): List<WorkoutActivity> =
    activities(TEST_USER, type, before, limit)
fun WorkoutQueries.typeCounts(): List<TypeCount> = typeCounts(TEST_USER)
fun WorkoutQueries.earlierOfType(typeKey: String, before: Instant, beforeId: Long, limit: Int): List<WorkoutActivity> =
    earlierOfType(TEST_USER, typeKey, before, beforeId, limit)
fun WorkoutQueries.startingBetween(from: Instant, toExclusive: Instant): List<WorkoutActivity> =
    startingBetween(TEST_USER, from, toExclusive)
fun WorkoutQueries.startingOnLocalDate(date: LocalDate): List<WorkoutActivity> = startingOnLocalDate(TEST_USER, date)
fun WorkoutQueries.heartRate(activityId: Long): List<HeartRateSample> = heartRate(TEST_USER, activityId)
fun WorkoutQueries.lastHeartRateTimestamps(activityIds: Collection<Long>): Map<Long, Instant> =
    lastHeartRateTimestamps(TEST_USER, activityIds)
fun WorkoutQueries.routePoints(activityId: Long): List<RoutePoint> = routePoints(TEST_USER, activityId)
fun WorkoutQueries.heartRateZones(sport: String): HeartRateZoneRow? = heartRateZones(TEST_USER, sport)
fun WorkoutQueries.sleepEnds(from: LocalDate, to: LocalDate): Map<LocalDate, Instant> = sleepEnds(TEST_USER, from, to)
