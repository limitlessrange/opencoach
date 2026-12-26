package dev.opencoach.core.planner

import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.workout.PlanItemMarker
import java.time.LocalDate

/** The plan item behind a typed workout, through the existing status paths: [WeekPlannerService] for a plan row, [OccurrenceService] for the rest. */
class PlanItems(
    private val plans: WeekPlanRepository,
    private val planner: WeekPlannerService,
    private val occurrences: OccurrenceService,
) : PlanItemMarker {

    override fun markDone(userId: UserId, item: Long, date: LocalDate): Boolean {
        if (item > 0) {
            val stored = plans.workout(userId, item)
            val ok = stored != null && stored.planStatus == PlanStatus.ACCEPTED && stored.workout.date == date && stored.workout.status.open()
            if (ok) planner.setWorkoutStatus(userId, item, WorkoutStatus.DONE)
            return ok
        }
        val occurrence = PlanSessions.occurrenceIdOf(item) ?: return false
        val current = occurrences.find(userId, occurrence)
        if (current == null || current.date != date || !current.status.open()) return false
        occurrences.setStatus(userId, occurrence, WorkoutStatus.DONE)
        return true
    }

    override fun putBack(userId: UserId, item: Long) {
        if (item > 0) {
            val stored = plans.workout(userId, item) ?: return
            if (stored.planStatus != PlanStatus.ACCEPTED || stored.workout.status != WorkoutStatus.DONE) return
            plans.setWorkoutStatus(userId, item, if (stored.workout.moved) WorkoutStatus.MOVED else WorkoutStatus.PLANNED)
        } else {
            val occurrence = PlanSessions.occurrenceIdOf(item) ?: return
            val current = occurrences.find(userId, occurrence) ?: return
            if (current.status == WorkoutStatus.DONE) occurrences.setStatus(userId, occurrence, WorkoutStatus.PLANNED)
        }
    }

    private fun WorkoutStatus.open(): Boolean = this == WorkoutStatus.PLANNED || this == WorkoutStatus.MOVED
}
