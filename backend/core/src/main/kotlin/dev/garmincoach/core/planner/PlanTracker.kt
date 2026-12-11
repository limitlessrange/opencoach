package dev.garmincoach.core.planner

import dev.garmincoach.core.journal.JournalItem
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.JournalRepository
import dev.garmincoach.core.port.WeekPlanRepository
import dev.garmincoach.core.port.WorkoutQueries
import java.time.Clock
import java.time.ZoneId

/** Sets DONE on the items of the accepted plans that the user's activities show (ADR 0021 section 4.1), after each sync run. */
class PlanTracker(
    private val plans: WeekPlanRepository,
    private val workouts: WorkoutQueries,
    private val journal: JournalRepository,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /** Returns how many items changed. */
    fun syncDone(userId: UserId): Int {
        val today = clock.instant().atZone(zone).toLocalDate()
        val weeks = setOf(IsoWeeks.mondayOf(today), IsoWeeks.mondayOf(today).minusDays(7))
        val items = weeks.mapNotNull { w -> plans.plansOfWeek(userId, w).firstOrNull { it.status == PlanStatus.ACCEPTED } }
            .flatMap { plans.workouts(userId, it.id) }
        if (items.isEmpty()) return 0
        val from = items.minOf { it.date }
        val activities = workouts.startingBetween(userId, from.atStartOfDay(zone).toInstant(), today.plusDays(1).atStartOfDay(zone).toInstant())
            .map { it.toMatchActivity(zone) }
        val stretching = journal.entriesIn(userId, from, today).filter { it.item == JournalItem.STRETCHING }.map { it.date }.toSet()
        val results = DoneMatcher.match(items, activities, stretching, today)
        // Targeted writes: an item the user set by hand in the meantime (R9) is left alone by the database itself.
        return results.count { plans.matchWorkout(userId, it.workoutId, it.status, it.activityId) }
    }
}
