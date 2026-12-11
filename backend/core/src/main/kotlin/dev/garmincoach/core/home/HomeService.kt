package dev.garmincoach.core.home

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.body.Body
import dev.garmincoach.core.body.BodyService
import dev.garmincoach.core.body.PainPatterns
import dev.garmincoach.core.call.Call
import dev.garmincoach.core.call.CallAssembler
import dev.garmincoach.core.checkin.CheckIn
import dev.garmincoach.core.checkin.CheckinService
import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.dashboard.KeyedRange
import dev.garmincoach.core.fitness.WeekVerdictService
import dev.garmincoach.core.journal.Journal
import dev.garmincoach.core.journal.JournalService
import dev.garmincoach.core.route.Route
import dev.garmincoach.core.workout.ResponseView
import dev.garmincoach.core.workout.WorkoutDetail
import dev.garmincoach.core.workout.WorkoutResponseService
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The last ended activity: the ADR 0007 detail (workout + response incl. W7 `before`) plus its route (ADR 0009 section 6). */
data class LastWorkout(val detail: WorkoutDetail) {
    val route: Route? get() = detail.route
    val response: ResponseView get() = detail.response
}

/** Everything of `GET /api/home` (ADR 0009 section 7) as core types. */
data class Home(
    val date: LocalDate,
    val lastSyncedAt: Instant?,
    val checkin: CheckIn?,
    val body: Body,
    val call: Call,
    val lastWorkout: LastWorkout?,
    val painPatterns: PainPatterns,
    /** ADR 0010 section 7: additive `journal`. */
    val journal: Journal,
    /** ADR 0011 section 1: always 5, factor order. */
    val ranges: List<KeyedRange>,
)

/** ADR 0009 sections 5.1, 6 and 7: assembles the home in one pass with one `today`. Pure orchestration. */
class HomeService(
    private val body: BodyService,
    private val dashboards: DashboardService,
    private val workouts: WorkoutResponseService,
    private val checkins: CheckinService,
    private val journal: JournalService,
    private val weeks: WeekVerdictService,
    private val clock: Clock,
    private val zone: ZoneId,
    /** ADR 0033 section 5.2: the call is check-in only without a key; null = CONNECTED. */
    modes: dev.garmincoach.core.port.GarminModes? = null,
) {
    private val callAssembler = CallAssembler(workouts, modes)

    fun home(userId: UserId): Home {
        val now = Instant.now(clock)
        val today = LocalDate.ofInstant(now, zone)
        val both = dashboards.dashboards(userId, listOf(today, today.minusDays(1))) // one read of the inputs for both days
        val dashboard = both.getValue(today)
        val yesterdayDashboard = both.getValue(today.minusDays(1))
        val known = hashMapOf(today to dashboard, today.minusDays(1) to yesterdayDashboard) // shared with the last workout's detail (its mornings are often today)
        val bodyOfToday = body.body(userId, today, now)
        val checkin = checkins.find(userId, today)
        val call = callAssembler.assemble(userId, today, dashboard, yesterdayDashboard, bodyOfToday, checkin, weeks.current(userId, today).call()).call
        return Home(
            date = today,
            lastSyncedAt = dashboard.lastSyncedAt,
            checkin = checkin,
            body = bodyOfToday,
            call = call,
            lastWorkout = lastWorkout(userId, now, known),
            painPatterns = body.painPatterns(userId, today),
            journal = journal.journal(userId, today, now),
            ranges = dashboard.ranges,
        )
    }

    /**
     * Latest start_time whose end (ADR 0007 section 1) is <= [now]; walks back over at most [SCAN] activities. Only the
     * end is computed while walking; the full detail only for the chosen activity.
     */
    private fun lastWorkout(userId: UserId, now: Instant, known: MutableMap<LocalDate, Dashboard>): LastWorkout? {
        for (summary in workouts.recentSummaries(userId, SCAN)) {
            if (summary.startTime.isAfter(now)) continue
            val end = workouts.endTime(userId, summary.id) ?: continue
            if (end.isAfter(now)) continue
            val detail = workouts.detail(userId, summary.id, known) ?: continue
            if (!detail.endTime.isAfter(now)) return LastWorkout(detail)
        }
        return null
    }

    private companion object {
        const val SCAN = 20
    }
}
