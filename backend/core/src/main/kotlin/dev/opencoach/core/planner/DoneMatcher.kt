package dev.opencoach.core.planner

import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.workout.WorkoutActivity
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** A finished activity as the matcher needs it: [start] is the local start time of day (null when unknown). */
data class MatchActivity(val id: Long, val date: LocalDate, val typeKey: String?, val start: LocalTime?)

/** The activity as the matcher needs it: local date and time of day from `startTimeLocal`, else from the start instant in [zone]. */
fun WorkoutActivity.toMatchActivity(zone: ZoneId): MatchActivity {
    val local = startTimeLocal ?: startTime.atZone(zone).toLocalDateTime()
    return MatchActivity(id, local.toLocalDate(), typeKey, local.toLocalTime())
}

/** What the matcher decided for one item. [activityId] is null for a PLANNED item and for a journal-matched MOBILITY item. */
data class MatchResult(val workoutId: Long, val status: WorkoutStatus, val activityId: Long?)

/**
 * ADR 0021 section 4.1 and R9: DONE is set automatically when an activity on the same local date has a matching
 * `typeKey`; each activity matches at most one item (items in order of planned start, earliest first). A MOBILITY item
 * is also matched by a STRETCHING journal entry of its date (one entry per day). A manual status is never changed, and
 * the activity of a manual item is not offered to another one. Pure.
 */
object DoneMatcher {

    /** The items whose status or activity changes; an item that is already right is not listed. */
    fun match(
        items: List<PlanWorkout>,
        activities: List<MatchActivity>,
        stretchingDates: Set<LocalDate>,
        today: LocalDate,
    ): List<MatchResult> {
        val taken = items.filter { it.statusManual }.mapNotNull { it.activityId }.toMutableSet()
        val journalTaken = items.filter { it.statusManual && it.status == WorkoutStatus.DONE && it.kind == PlannedKind.MOBILITY }.map { it.date }.toMutableSet()
        val results = mutableListOf<MatchResult>()
        for (item in items.filter { !it.statusManual }.sortedWith(compareBy({ it.date }, { it.start }, { it.id }))) {
            val matched = if (item.date > today) null else findActivity(item, activities, taken)
            if (matched != null) {
                taken += matched.id
                results += MatchResult(item.id, WorkoutStatus.DONE, matched.id)
            } else if (item.date <= today && item.kind == PlannedKind.MOBILITY && item.date in stretchingDates && journalTaken.add(item.date)) {
                results += MatchResult(item.id, WorkoutStatus.DONE, null)
            } else if (item.status == WorkoutStatus.DONE) {
                // Its activity is gone; a moved item is still a moved one.
                results += MatchResult(item.id, if (item.moved) WorkoutStatus.MOVED else WorkoutStatus.PLANNED, null)
            }
        }
        return results.filter { r -> items.first { it.id == r.workoutId }.let { it.status != r.status || it.activityId != r.activityId } }
    }

    private fun findActivity(item: PlanWorkout, activities: List<MatchActivity>, taken: Set<Long>): MatchActivity? =
        activities.filter { it.date == item.date && it.id !in taken && it.typeKey in item.kind.typeKeys }
            .minWithOrNull(compareBy({ it.start ?: LocalTime.MAX }, { it.id }))
}
