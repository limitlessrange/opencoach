package dev.garmincoach.core.food

import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.PlanWorkout
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.planner.WorkoutStatus
import dev.garmincoach.core.status.Fits
import dev.garmincoach.core.workout.WorkoutActivity
import kotlin.math.roundToInt
import dev.garmincoach.core.status.Intensity as MeasuredIntensity

/** The class of a day by its training (ADR 0022 F22, proposal B5 section 2). */
enum class DayClass { REST, LIGHT, MODERATE, HARD, LONG }

/**
 * What [TrainingDay.classify] says about one day. [minutes] is M, the minutes of every counted non-MOBILITY session;
 * [weightedMinutes] is w; [longestLongMinutes] is the longest counted RUN, CYCLING or SWIM session of at least
 * [TrainingDay.LONG_MINUTES] minutes (null on a day that is not LONG); [strongest] is the strongest intensity of any counted
 * session (the training add of S2 reads it; null = no counted session).
 */
data class TrainingDayResult(
    val dayClass: DayClass,
    val weightedMinutes: Double,
    val minutes: Int,
    val longestLongMinutes: Int?,
    val strongest: Intensity?,
) {
    companion object {
        val REST = TrainingDayResult(DayClass.REST, 0.0, 0, null, null)
    }
}

/**
 * The training day (ADR 0022 F22 / proposal B5 section 2), pure: the class of a day from the items Vandaag and Week show for
 * it (accepted plan, fixed sessions, one-offs) and the Garmin activities done that day.
 *
 * A counted session has a status other than SKIPPED and an intensity other than REST. Its minutes are the matched activity's
 * duration when it is DONE with an `activityId` of [activities], else the planned minutes. An activity no counted session holds
 * counts as a session of its own: its kind from the type key (unknown = OTHER), its intensity from the training effect.
 * Weighted minutes `w = sum(minutes x f)` with f = EASY 0.5, NORMAL 1.0, HARD 1.5; MOBILITY counts 0.
 * LONG when a counted RUN, CYCLING or SWIM session lasts [LONG_MINUTES] or more; else REST when w = 0, LIGHT below 30,
 * MODERATE below 75, HARD otherwise.
 */
object TrainingDay {
    const val LONG_MINUTES = 90
    const val LIGHT_BELOW = 30.0
    const val MODERATE_BELOW = 75.0
    const val LONG_KCAL_PER_MINUTE = 5
    const val LONG_FREE_MINUTES = 60
    const val LONG_KCAL_MAX = 1000
    private const val SECONDS = 60.0
    private val LONG_KINDS = setOf(PlannedKind.RUN, PlannedKind.CYCLING, PlannedKind.SWIM)
    private val EASY_BY_DEFAULT = setOf(PlannedKind.WALK, PlannedKind.YOGA, PlannedKind.MOBILITY)

    /** One counted session: [kind], [intensity] and [minutes] are what the class reads. */
    private data class Counted(val kind: PlannedKind, val intensity: Intensity, val minutes: Int)

    /** True for an item that counts toward the training day: not skipped, not a rest item. */
    fun isCounted(workout: PlanWorkout): Boolean = workout.status != WorkoutStatus.SKIPPED && workout.intensity != Intensity.REST

    /** [items] and [activities] must all belong to the one day that is classified. */
    fun classify(items: List<PlanWorkout>, activities: List<WorkoutActivity>): TrainingDayResult {
        val byId = activities.associateBy { it.id }
        val counted = items.filter(::isCounted)
        val held = counted.mapNotNull { it.activityId }.toSet()
        // A session marked DONE by hand has no activityId (DoneMatcher skips it): pair it with its own free activity by kind.
        val free = activities.filter { it.id !in held }.sortedWith(compareBy({ it.startTime }, { it.id })).toMutableList()
        // By position in [counted]: derived items (fixed sessions, one-offs) all have id 0.
        val paired = mutableMapOf<Int, WorkoutActivity>()
        counted.indices.filter { counted[it].status == WorkoutStatus.DONE && counted[it].activityId == null }
            .sortedWith(compareBy({ counted[it].start }, { counted[it].id })).forEach { i ->
                val match = free.firstOrNull { it.typeKey in counted[i].kind.typeKeys }
                if (match != null) {
                    free.remove(match)
                    paired[i] = match
                }
            }
        val sessions = counted.mapIndexed { i, w ->
            val activity = if (w.status == WorkoutStatus.DONE) w.activityId?.let { byId[it] } ?: paired[i] else null
            Counted(w.kind, w.intensity, activity?.let(::minutesOf) ?: w.minutes)
        } + free.map { a ->
            val kind = PlannedKind.ofTypeKey(a.typeKey) ?: PlannedKind.OTHER
            Counted(kind, intensityOf(a, kind), minutesOf(a))
        }
        if (sessions.isEmpty()) return TrainingDayResult.REST
        val weighted = sessions.filter { it.kind != PlannedKind.MOBILITY }.sumOf { it.minutes * factor(it.intensity) }
        val total = sessions.filter { it.kind != PlannedKind.MOBILITY }.sumOf { it.minutes }
        val longest = sessions.filter { it.kind in LONG_KINDS && it.minutes >= LONG_MINUTES }.maxOfOrNull { it.minutes }
        val dayClass = when {
            longest != null -> DayClass.LONG
            weighted == 0.0 -> DayClass.REST
            weighted < LIGHT_BELOW -> DayClass.LIGHT
            weighted < MODERATE_BELOW -> DayClass.MODERATE
            else -> DayClass.HARD
        }
        return TrainingDayResult(dayClass, weighted, total, longest, sessions.maxOf { it.intensity })
    }

    /** tLong of S2 (proposal section 4): the kcal training add of a LONG day, `min(1000, 5 x max(0, M - 60))`; 0 on any other day. */
    fun longKcal(day: TrainingDayResult): Int =
        if (day.dayClass != DayClass.LONG) 0 else minOf(LONG_KCAL_MAX, LONG_KCAL_PER_MINUTE * maxOf(0, day.minutes - LONG_FREE_MINUTES))

    private fun minutesOf(a: WorkoutActivity): Int = a.durationSeconds?.let { (it / SECONDS).roundToInt() } ?: 0

    private fun factor(intensity: Intensity): Double = when (intensity) {
        Intensity.REST -> 0.0
        Intensity.EASY -> 0.5
        Intensity.NORMAL -> 1.0
        Intensity.HARD -> 1.5
    }

    private fun intensityOf(a: WorkoutActivity, kind: PlannedKind): Intensity = when (Fits.intensity(a.aerobicTrainingEffect, a.anaerobicTrainingEffect)) {
        MeasuredIntensity.LIGHT -> Intensity.EASY
        MeasuredIntensity.MODERATE -> Intensity.NORMAL
        MeasuredIntensity.HARD -> Intensity.HARD
        MeasuredIntensity.UNKNOWN -> if (kind in EASY_BY_DEFAULT) Intensity.EASY else Intensity.NORMAL
    }
}
