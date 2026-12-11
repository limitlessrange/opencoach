package dev.garmincoach.core.planner

import dev.garmincoach.core.body.BodyService
import dev.garmincoach.core.bodycoach.BodyCoachService
import dev.garmincoach.core.call.CallAssembler
import dev.garmincoach.core.checkin.CheckinService
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.fitness.WeekVerdictService
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.CheckinRepository
import dev.garmincoach.core.workout.WorkoutResponseService
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The planner's body signals, composed from the services that already decide them (today's call exactly as
 * `/api/home` decides it, the effective week verdict, the load ratio, the check-ins, the open spots with their mode and
 * the held strength exercises). Nothing is re-derived here (ADR 0021 section 3.2).
 */
class HomePlannerSignals(
    private val body: BodyService,
    private val dashboards: DashboardService,
    workouts: WorkoutResponseService,
    private val checkins: CheckinService,
    private val checkinRepository: CheckinRepository,
    private val weeks: WeekVerdictService,
    private val bodyCoach: BodyCoachService,
    private val clock: Clock,
    private val zone: ZoneId,
    /** ADR 0033 section 5.2: the call is check-in only without a key; null = CONNECTED. */
    modes: dev.garmincoach.core.port.GarminModes? = null,
) : PlannerSignalSource {
    private val callAssembler = CallAssembler(workouts, modes)

    override fun signals(userId: UserId): PlannerSignals {
        val now: Instant = clock.instant()
        val today: LocalDate = LocalDate.ofInstant(now, zone)
        val both = dashboards.dashboards(userId, listOf(today, today.minusDays(1))) // one read of the inputs for both days
        val dashboard = both.getValue(today)
        val yesterday = both.getValue(today.minusDays(1))
        val checkin = checkins.find(userId, today)
        val week = weeks.current(userId, today)
        val call = callAssembler.assemble(userId, today, dashboard, yesterday, body.body(userId, today, now), checkin, week.call()).call
        val suggestions = bodyCoach.suggestions(userId)
        return PlannerSignals(
            today = today,
            callLevel = call.level,
            callReasons = call.reasons.map { it.code.name },
            callBasis = call.basis,
            weekVerdict = week.effective,
            loadRatio = dashboard.load.ratio,
            acute7d = dashboard.load.acute7d,
            chronic28dWeekly = dashboard.load.chronic28dWeekly,
            energyToday = checkin?.energy,
            energies = checkinRepository.range(userId, DateRange(today.minusDays(ENERGY_DAYS - 1), today)).map { it.date to it.energy },
            spots = suggestions.spots.map { OpenSpot(it.part.id, it.kind, it.severity, it.mode) },
            heldExercises = suggestions.held.map { it.exerciseKey }.distinct(),
        )
    }

    private companion object {
        const val ENERGY_DAYS = 7L
    }
}
