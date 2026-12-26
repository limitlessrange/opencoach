package dev.opencoach.core.planner

import dev.opencoach.core.builder.Workout
import dev.opencoach.core.builder.WorkoutService
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.OverrideKind
import dev.opencoach.core.planner.port.OverrideSession
import dev.opencoach.core.planner.port.PlanOverrideRepository
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.profile.port.CoachProfileQueries
import java.time.Clock
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * ADR 0025 A15: the items of a week that are not plan rows. `PATCH /api/week/occurrences/{occurrenceId}` and the coach's
 * `set_workout_status` and scheduled WORKOUT_NEW card go through here. An occurrence is `fx:<date>:<HH:mm>` (a fixed session of the
 * profile on that date, derived by [PlanSessions]) or `ov:<id>` (a one-off session). Nothing here creates or accepts a plan.
 */
class OccurrenceService(
    private val overrides: PlanOverrideRepository,
    private val profiles: CoachProfileQueries,
    private val plans: WeekPlanRepository,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private fun today(): LocalDate = LocalDate.now(clock.withZone(zone))

    private fun retainFrom(): LocalDate = today().minus(RETAIN_WEEKS, ChronoUnit.WEEKS)

    /**
     * The item as it is now, or null when there is no such occurrence: a malformed id, a date without such a fixed session, another
     * user's row, a week before the current one, or (for `fx:`) a week that has an ACCEPTED plan (A17 b, c: then the plan row is the item).
     */
    fun find(userId: UserId, occurrenceId: String): PlanWorkout? {
        if (occurrenceId.startsWith(FIXED_PREFIX)) {
            val (date, _) = parseFixed(occurrenceId) ?: return null
            val monday = IsoWeeks.mondayOf(date)
            if (!PlanSessions.derivesFixed(monday, today())) return null
            if (plans.plansOfWeek(userId, monday).any { it.status == PlanStatus.ACCEPTED }) return null
            val profile = profiles.find(userId) ?: return null
            return PlanSessions.effective(profile, monday, null, overrides.inRange(userId, date, date), today()).firstOrNull { it.occurrenceId == occurrenceId }
        }
        if (occurrenceId.startsWith(EXTRA_PREFIX)) {
            val id = occurrenceId.removePrefix(EXTRA_PREFIX).toLongOrNull() ?: return null
            val row = overrides.find(userId, id)?.takeIf { it.kind == OverrideKind.EXTRA } ?: return null
            return PlanSessions.extras(IsoWeeks.mondayOf(row.date), listOf(row)).firstOrNull()
        }
        return null
    }

    /** @throws PlannerException PLANNED_WORKOUT_NOT_FOUND, INVALID_STATUS (MOVED) */
    fun setStatus(userId: UserId, occurrenceId: String, status: WorkoutStatus): PlanWorkout {
        if (status == WorkoutStatus.MOVED) throw PlannerException(PlannerError.INVALID_STATUS)
        val current = find(userId, occurrenceId) ?: throw PlannerException(PlannerError.PLANNED_WORKOUT_NOT_FOUND)
        if (occurrenceId.startsWith(FIXED_PREFIX)) {
            if (status == WorkoutStatus.PLANNED) overrides.clearFixed(userId, current.date, current.start)
            else overrides.markFixed(userId, current.date, current.start, status, clock.instant(), retainFrom())
        } else {
            val id = occurrenceId.removePrefix(EXTRA_PREFIX).toLong()
            if (!overrides.setExtraStatus(userId, id, status)) throw PlannerException(PlannerError.PLANNED_WORKOUT_NOT_FOUND)
        }
        return checkNotNull(find(userId, occurrenceId)) { "the occurrence vanished inside its own write" }
    }

    /**
     * WORKOUT_NEW with a schedule: puts [workout] on [date] at [start] (today to the Sunday of this week) as a one-off item.
     * @throws IllegalArgumentException when the date is not in that range (the card is FAILED)
     */
    fun scheduleExtra(userId: UserId, date: LocalDate, start: LocalTime, workout: Workout): PlanWorkout {
        val today = today()
        require(!date.isBefore(today) && !date.isAfter(IsoWeeks.mondayOf(today).plusDays(6))) { "the date is outside this week" }
        val kind = WorkoutService.plannedKind(workout.kind)
        require(WorkoutService.schedulable(kind, workout.minutes)) { "the workout's length cannot be scheduled" }
        val session = OverrideSession(kind, workout.name, Intensity.NORMAL, start, workout.minutes)
        val row = overrides.addExtra(userId, date, session, workout.id, clock.instant(), retainFrom())
        return checkNotNull(find(userId, PlanSessions.extraId(row.id)))
    }

    companion object {
        const val RETAIN_WEEKS = 8L
        private const val FIXED_PREFIX = "fx:"
        private const val EXTRA_PREFIX = "ov:"

        /** `fx:2026-12-01:21:00` to its date and start; null when it is not that form. */
        fun parseFixed(occurrenceId: String): Pair<LocalDate, LocalTime>? {
            val rest = occurrenceId.removePrefix(FIXED_PREFIX)
            val at = rest.indexOf(':')
            if (at != DATE_LENGTH) return null
            return try {
                LocalDate.parse(rest.substring(0, at)) to LocalTime.parse(rest.substring(at + 1))
            } catch (_: DateTimeException) {
                null
            }
        }

        private const val DATE_LENGTH = 10
    }
}
