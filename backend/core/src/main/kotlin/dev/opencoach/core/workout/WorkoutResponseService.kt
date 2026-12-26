package dev.opencoach.core.workout

import dev.opencoach.core.model.UserId
import dev.opencoach.core.dashboard.Dashboard
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.dashboard.Mornings
import dev.opencoach.core.model.HeartRateSample
import dev.opencoach.core.model.HeartRateZoneRow
import dev.opencoach.core.workout.port.WorkoutQueries
import dev.opencoach.core.route.Route
import dev.opencoach.core.route.RouteProjection
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * ADR 0007: how did the body respond to a workout. Computed on read; the mornings reuse [DashboardService] so the
 * numbers are exactly the ADR 0004 dashboard of that date.
 */
class WorkoutResponseService(
    private val queries: WorkoutQueries,
    private val dashboards: DashboardService,
    private val clock: Clock,
    private val zone: ZoneId,
) {

    fun list(userId: UserId, type: String?, before: WorkoutCursor?, limit: Int): WorkoutPage {
        val rows = queries.activities(userId, type?.takeIf { it.isNotBlank() }, before, limit + 1)
        val page = rows.take(limit)
        return WorkoutPage(
            workouts = page.map { it.toSummary() },
            nextBefore = if (rows.size > limit) page.last().let { WorkoutCursor(it.startTime, it.id) } else null,
            types = queries.typeCounts(userId),
        )
    }

    /** The newest [limit] activities as summaries, newest first; unlike [list] without the type counts (a GROUP BY). */
    fun recentSummaries(userId: UserId, limit: Int): List<WorkoutSummary> =
        queries.activities(userId, null, null, limit).map { it.toSummary() }

    fun onLocalDate(userId: UserId, date: LocalDate): List<WorkoutSummary> =
        queries.startingOnLocalDate(userId, date).map { it.toSummary() }

    /**
     * The ADR 0007 section 1 end of [id], exactly as [detail] computes it (raw duration, else the last HR sample), without
     * the detail's other reads; null when the activity is absent.
     */
    fun endTime(userId: UserId, id: Long): Instant? {
        val activity = queries.activity(userId, id) ?: return null
        val lastHeartRate = if (activity.durationSeconds != null) null else queries.lastHeartRateTimestamps(userId, listOf(id))[id]
        return Mornings.activityEnd(activity.startTime, activity.durationSeconds, lastHeartRate)
    }

    fun detail(userId: UserId, id: Long): WorkoutDetail? = detail(userId, id, HashMap())

    /**
     * [known] holds the dashboards of this request by date: every date the detail shows (`before`, morning 1 and 2, and the
     * next morning of each compared session) comes from one batched read, minus those the caller (e.g. the home) has already.
     */
    internal fun detail(userId: UserId, id: Long, known: MutableMap<LocalDate, Dashboard>): WorkoutDetail? {
        val activity = queries.activity(userId, id) ?: return null
        val samples = queries.heartRate(userId, id)
        val end = Mornings.activityEnd(activity.startTime, activity.durationSeconds, samples.lastOrNull()?.timestamp)
        val zones = zoneRow(userId, activity)
        val comparisonRows = comparisonRows(userId, activity)
        val ends = entryEnds(userId, comparisonRows, activity, end)
        val sleepEnds = sleepEndsFor(userId, ends.values)

        val morning1 = Mornings.firstMorning(end, zone, sleepEnds[localDate(end)])
        val morning2 = morning1.plusDays(1)
        val wake1 = Mornings.wake(morning1, sleepEnds[morning1], zone)
        val wake2 = Mornings.wake(morning2, sleepEnds[morning2], zone)
        val overlaps = queries.startingBetween(userId, end, wake2).filter { it.id != id }
        val today = LocalDate.now(clock.withZone(zone))
        val beforeDate = morning1.minusDays(1)
        val nextMornings = ends.mapValues { (_, sessionEnd) -> Mornings.firstMorning(sessionEnd, zone, sleepEnds[localDate(sessionEnd)]) }
        val batch = (listOf(beforeDate, morning1, morning2) + nextMornings.values).filter { !it.isAfter(today) && it !in known }
        if (batch.isNotEmpty()) known += dashboards.dashboards(userId, batch)
        val dashboardOf = { date: LocalDate -> known.getValue(date) }

        val mornings = listOf(
            morningView(1, morning1, today, overlaps.filter { it.startTime.isBefore(wake1) }, dashboardOf),
            morningView(2, morning2, today, overlaps.filter { !it.startTime.isBefore(wake1) }, dashboardOf),
        )
        val (drop60, drop120) = WorkoutRules.recoveryDrops(samples, end)
        return WorkoutDetail(
            workout = activity.toSummary(),
            endTime = end,
            calories = activity.calories?.let(WorkoutRules::roundInt),
            bodyBatteryDifference = activity.bodyBatteryDifference?.let(WorkoutRules::roundInt),
            heartRate = heartRate(activity, samples, zones),
            recovery = Recovery(activity.recoveryHeartRate, drop60, drop120),
            response = ResponseView(ResponseWindow(end, wake2), before(beforeDate, today, dashboardOf), mornings),
            comparison = comparison(activity, comparisonRows, nextMornings, today, dashboardOf),
            route = route(userId, activity, zones),
        )
    }

    private fun route(userId: UserId, activity: WorkoutActivity, zones: HeartRateZoneRow?): Route? =
        if (!activity.hasRoute) null else RouteProjection.project(queries.routePoints(userId, activity.id), activity.startTime, zones)

    /** ADR 0007: the zone row is `upper(type_key)`, else DEFAULT. */
    private fun zoneRow(userId: UserId, activity: WorkoutActivity): HeartRateZoneRow? =
        activity.typeKey?.let { queries.heartRateZones(userId, it.uppercase()) } ?: queries.heartRateZones(userId, DEFAULT_SPORT)

    private fun heartRate(activity: WorkoutActivity, samples: List<HeartRateSample>, zones: HeartRateZoneRow?): HeartRateView {
        return HeartRateView(
            points = WorkoutRules.downsample(samples, activity.startTime),
            sampleCount = samples.size,
            zones = zones?.let { ZoneFloors(it.sport, it.floors) },
            timeInZoneSeconds = activity.timeInZone(),
        )
    }

    private fun before(date: LocalDate, today: LocalDate, dashboardOf: (LocalDate) -> Dashboard) =
        BeforeView(date, if (date.isAfter(today)) null else dashboardOf(date).readiness)

    private fun morningView(
        index: Int,
        date: LocalDate,
        today: LocalDate,
        overlaps: List<WorkoutActivity>,
        dashboardOf: (LocalDate) -> Dashboard,
    ): MorningView {
        val overlapViews = overlaps.map { OverlapView(it.id, it.typeKey, it.name, it.startTime, it.startTimeLocal) }
        if (date.isAfter(today)) {
            return MorningView(index, date, MorningStatus.NOT_YET, null, null, null, null, null, null, null, overlapViews)
        }
        val d = dashboardOf(date)
        return MorningView(
            index, date, MorningStatus.OK, d.readiness, d.sleep.score, d.sleep.duration, d.hrv.lastNight, d.hrv.band,
            d.restingHeartRate, d.bodyBattery.atWake, overlapViews,
        )
    }

    // --- comparison -------------------------------------------------------------------------------------------

    /** Earlier sessions of the same type, oldest first, at most [WorkoutRules.COMPARISON_SIZE] - 1; empty without a type. */
    private fun comparisonRows(userId: UserId, activity: WorkoutActivity): List<WorkoutActivity> {
        val typeKey = activity.typeKey ?: return emptyList()
        return queries.earlierOfType(userId, typeKey, activity.startTime, activity.id, WorkoutRules.COMPARISON_SIZE - 1).reversed()
    }

    private fun entryEnds(userId: UserId, rows: List<WorkoutActivity>, current: WorkoutActivity, currentEnd: Instant): Map<Long, Instant> {
        val needLastHr = rows.filter { it.durationSeconds == null }.map { it.id }
        val lastHr = if (needLastHr.isEmpty()) emptyMap() else queries.lastHeartRateTimestamps(userId, needLastHr)
        val earlier = rows.associate { it.id to Mornings.activityEnd(it.startTime, it.durationSeconds, lastHr[it.id]) }
        return earlier + (current.id to currentEnd)
    }

    private fun sleepEndsFor(userId: UserId, ends: Collection<Instant>): Map<LocalDate, Instant> {
        val dates = ends.map(::localDate)
        return queries.sleepEnds(userId, dates.min(), dates.max().plusDays(2))
    }

    private fun comparison(
        current: WorkoutActivity,
        earlier: List<WorkoutActivity>,
        nextMornings: Map<Long, LocalDate>,
        today: LocalDate,
        dashboardOf: (LocalDate) -> Dashboard,
    ): Comparison {
        val entries = (earlier + current).map { entry -> entry to nextMorning(nextMornings.getValue(entry.id), today, dashboardOf) }
        val sessions = entries.map { (a, next) ->
            ComparisonSession(
                id = a.id,
                startTimeLocal = a.startTimeLocal,
                current = a.id == current.id,
                durationSeconds = a.durationSeconds?.let(WorkoutRules::roundInt),
                averageHeartRate = a.averageHeartRate?.let(WorkoutRules::roundInt),
                maxHeartRate = a.maxHeartRate?.let(WorkoutRules::roundInt),
                timeInZoneSeconds = a.timeInZone(),
                aerobicTrainingEffect = a.aerobicTrainingEffect?.let(WorkoutRules::round1),
                anaerobicTrainingEffect = a.anaerobicTrainingEffect?.let(WorkoutRules::round1),
                trainingLoad = a.trainingLoad?.let(WorkoutRules::round1),
                nextMorning = next,
            )
        }
        if (current.typeKey == null) return Comparison(null, sessions, null)
        val others = entries.filter { it.first.id != current.id }
        val typical = Typical(
            durationSeconds = WorkoutRules.typicalMean(others.map { it.first.durationSeconds }),
            averageHeartRate = WorkoutRules.typicalMean(others.map { it.first.averageHeartRate }),
            maxHeartRate = WorkoutRules.typicalMean(others.map { it.first.maxHeartRate }),
            aerobicTrainingEffect = WorkoutRules.typicalMean(others.map { it.first.aerobicTrainingEffect }),
            anaerobicTrainingEffect = WorkoutRules.typicalMean(others.map { it.first.anaerobicTrainingEffect }),
            trainingLoad = WorkoutRules.typicalMean(others.map { it.first.trainingLoad }),
            nextMorningReadinessScore = WorkoutRules.typicalMean(others.map { it.second.readinessScore?.toDouble() }),
        )
        return Comparison(current.typeKey, sessions, typical)
    }

    private fun nextMorning(date: LocalDate, today: LocalDate, dashboardOf: (LocalDate) -> Dashboard): NextMorning {
        if (date.isAfter(today)) return NextMorning(date, MorningStatus.NOT_YET, null, null)
        val readiness = dashboardOf(date).readiness
        return NextMorning(date, MorningStatus.OK, readiness.score, readiness.band)
    }

    private fun localDate(instant: Instant): LocalDate = instant.atZone(zone).toLocalDate()

    private fun WorkoutActivity.timeInZone(): List<Int?>? = hrTimeInZoneSeconds?.map { it?.let(WorkoutRules::roundInt) }

    private fun WorkoutActivity.toSummary() = WorkoutSummary(
        id = id, name = name, typeKey = typeKey, startTime = startTime, startTimeLocal = startTimeLocal,
        durationSeconds = durationSeconds?.let(WorkoutRules::roundInt),
        distanceMeters = distanceMeters?.let(WorkoutRules::roundInt),
        averageHeartRate = averageHeartRate?.let(WorkoutRules::roundInt),
        maxHeartRate = maxHeartRate?.let(WorkoutRules::roundInt),
        aerobicTrainingEffect = aerobicTrainingEffect?.let(WorkoutRules::round1),
        anaerobicTrainingEffect = anaerobicTrainingEffect?.let(WorkoutRules::round1),
        trainingEffectLabel = trainingEffectLabel,
        trainingLoad = trainingLoad?.let(WorkoutRules::round1),
        hasHeartRate = hasHeartRate,
        hasRoute = hasRoute,
    )

    private companion object {
        const val DEFAULT_SPORT = "DEFAULT"
    }
}
