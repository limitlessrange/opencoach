package dev.opencoach.core.home

import dev.opencoach.core.model.UserId
import dev.opencoach.core.body.Body
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.body.PainPatterns
import dev.opencoach.core.call.Call
import dev.opencoach.core.call.CallAssembler
import dev.opencoach.core.checkin.CheckIn
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.dashboard.KeyedRange
import dev.opencoach.core.fitness.WeekVerdictService
import dev.opencoach.core.journal.Journal
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.workout.WorkoutResponseService
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Everything of `GET /api/home` (ADR 0009 section 7) as core types. */
data class Home(
    val date: LocalDate,
    val lastSyncedAt: Instant?,
    val checkin: CheckIn?,
    val body: Body,
    val call: Call,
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
    modes: dev.opencoach.core.garmin.GarminModes? = null,
) {
    private val callAssembler = CallAssembler(workouts, modes)

    fun home(userId: UserId): Home {
        val now = Instant.now(clock)
        val today = LocalDate.ofInstant(now, zone)
        val both = dashboards.dashboards(userId, listOf(today, today.minusDays(1))) // one read of the inputs for both days
        val dashboard = both.getValue(today)
        val yesterdayDashboard = both.getValue(today.minusDays(1))
        val bodyOfToday = body.body(userId, today, now)
        val checkin = checkins.find(userId, today)
        val call = callAssembler.assemble(userId, today, dashboard, yesterdayDashboard, bodyOfToday, checkin, weeks.current(userId, today).call()).call
        return Home(
            date = today,
            lastSyncedAt = dashboard.lastSyncedAt,
            checkin = checkin,
            body = bodyOfToday,
            call = call,
            painPatterns = body.painPatterns(userId, today),
            journal = journal.journal(userId, today, now),
            ranges = dashboard.ranges,
        )
    }
}
