package dev.garmincoach.core.builder

import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.bodycoach.ExerciseLibrary
import dev.garmincoach.core.bodycoach.Mappings
import dev.garmincoach.core.bodycoach.SuggestionMode
import dev.garmincoach.core.planner.OpenSpot

/** Why a workout was refused: [field] names the part (`name`, `minutes`, `steps`, `steps[2].reps`), [reason] the rule. Never a value. */
class WorkoutIssue(val field: String, val reason: Reason) {
    enum class Reason { LIMIT, UNKNOWN_EXERCISE, OPEN_SPOT, DOSE, FORMAT }

    override fun toString() = "$field: $reason"
}

class InvalidWorkoutException(val issue: WorkoutIssue) : RuntimeException("The workout has a value that is out of range")

/**
 * The ONE validation of a workout (ADR 0026 section 2 and ruling B8), used for the coach's cards (when they are made and when they
 * are tapped) and for the person's edits: the limits, the library, and the open body spots with the rules of ADR 0016 in full:
 *
 * - `avoidParts` of the exercise holding an open spot: refused;
 * - a step whose primary or secondary muscles overlap the muscles of a spot in REST mode: refused;
 * - a step that overlaps a GENTLE spot, or a spot that holds weight (PAIN, or SORE above MILD): refused unless the exercise is `gentle`.
 *
 * Own steps (no `exerciseId`) are judged by their Garmin key when they have one (primary muscles only, never `gentle`); a step
 * with free text only cannot be judged here, the prompt tells the coach so.
 *
 * A step that is already in the workout (same identity) and whose dose does not go up is not judged again, so that a person can
 * still rename, reorder or remove other steps after a spot opened; the coach's change re-judges every step whose dose goes up.
 */
class WorkoutValidator(private val library: ExerciseLibrary, private val mappings: Mappings) {

    /**
     * Checks [name], [minutes] and [steps] and returns the steps with the library's name and Garmin key filled in.
     * @throws InvalidWorkoutException with the first problem.
     */
    fun validate(name: String, minutes: Int, steps: List<WorkoutStep>, spots: List<OpenSpot>, existing: List<WorkoutStep> = emptyList()): List<WorkoutStep> {
        checkName(name)
        if (minutes !in BuilderLimits.MINUTES_MIN..BuilderLimits.MINUTES_MAX) refuse("minutes", WorkoutIssue.Reason.LIMIT)
        if (steps.size !in BuilderLimits.STEPS_MIN..BuilderLimits.STEPS_MAX) refuse("steps", WorkoutIssue.Reason.LIMIT)
        // One-to-one: an existing step exempts at most ONE new step (three copies of a step that was there once are two new ones).
        val pool = existing.toMutableList()
        return steps.mapIndexed { i, step -> validateStep(i, step, spots, pool) }
    }

    fun checkName(name: String) {
        if (name.isBlank() || name.length > BuilderLimits.NAME_MAX) refuse("name", WorkoutIssue.Reason.LIMIT)
    }

    private fun validateStep(index: Int, raw: WorkoutStep, spots: List<OpenSpot>, pool: MutableList<WorkoutStep>): WorkoutStep {
        val at = "steps[$index]"
        val exercise = raw.exerciseId?.let { library.find(it) ?: refuse("$at.exerciseId", WorkoutIssue.Reason.UNKNOWN_EXERCISE) }
        val step = if (exercise == null) raw else raw.copy(name = exercise.name, garmin = exercise.garmin)
        if (step.name.isBlank() || step.name.length > BuilderLimits.NAME_MAX) refuse("$at.name", WorkoutIssue.Reason.LIMIT)
        if (step.garmin != null && !GARMIN.matches(step.garmin)) refuse("$at.garmin", WorkoutIssue.Reason.FORMAT)
        if (step.sets !in BuilderLimits.SETS_MIN..BuilderLimits.SETS_MAX) refuse("$at.sets", WorkoutIssue.Reason.LIMIT)
        if (listOfNotNull(step.reps, step.holdSeconds, step.durationSeconds).size != 1) refuse("$at.reps", WorkoutIssue.Reason.DOSE)
        if (step.reps != null && step.reps !in BuilderLimits.REPS_MIN..BuilderLimits.REPS_MAX) refuse("$at.reps", WorkoutIssue.Reason.LIMIT)
        if (step.holdSeconds != null && step.holdSeconds !in BuilderLimits.HOLD_MIN..BuilderLimits.HOLD_MAX) refuse("$at.holdSeconds", WorkoutIssue.Reason.LIMIT)
        if (step.durationSeconds != null && step.durationSeconds !in BuilderLimits.DURATION_MIN..BuilderLimits.DURATION_MAX) {
            refuse("$at.durationSeconds", WorkoutIssue.Reason.LIMIT)
        }
        if (step.weightKg != null && !(step.weightKg.isFinite() && step.weightKg in 0.0..BuilderLimits.WEIGHT_MAX)) refuse("$at.weightKg", WorkoutIssue.Reason.LIMIT)
        if (step.restSeconds !in 0..BuilderLimits.REST_MAX) refuse("$at.restSeconds", WorkoutIssue.Reason.LIMIT)
        if (step.how != null && step.how.length > BuilderLimits.HOW_MAX) refuse("$at.how", WorkoutIssue.Reason.LIMIT)
        if (step.why.isBlank() || step.why.length > BuilderLimits.WHY_MAX) refuse("$at.why", WorkoutIssue.Reason.LIMIT)
        val match = pool.indexOfFirst { identity(it) == identity(step) && !raised(it, step) }
        val unchanged = match >= 0
        if (unchanged) pool.removeAt(match)
        if (!unchanged && loadedPart(step, spots) != null) refuse(if (exercise != null) "$at.exerciseId" else "$at.garmin", WorkoutIssue.Reason.OPEN_SPOT)
        return step
    }

    /** True when the library exercise [exerciseId] would be refused for [spots] (the coach's search leaves such exercises out). */
    fun blocked(exerciseId: String, spots: List<OpenSpot>): Boolean {
        val e = library.find(exerciseId) ?: return false
        return loadedPart(WorkoutStep(e.id, e.name, e.garmin, 1, 1, null, null, false, null, 0, null, "-"), spots) != null
    }

    /**
     * The base id of the part (ADR 0009, no side) whose open spot [step] loads by the rules above, or null when none. The step as
     * it is: no exemption for steps already in a workout (the workout page marks them with it, ruling B13).
     */
    fun loadedPart(step: WorkoutStep, spots: List<OpenSpot>): String? {
        if (spots.isEmpty()) return null
        val exercise = step.exerciseId?.let { library.find(it) }
        val open = spots.map { base(it.part) }
        exercise?.avoidParts?.firstOrNull { it in open }?.let { return it }
        val touched = if (exercise != null) exercise.primaryMuscles + exercise.secondaryMuscles else garminMuscles(step.garmin)
        val gentle = exercise?.gentle ?: false
        for (spot in spots) {
            val part = base(spot.part)
            if (mappings.partMuscles[part].orEmpty().none { it in touched }) continue
            if (spot.mode == SuggestionMode.REST) return part
            if ((spot.mode == SuggestionMode.GENTLE || holdsWeight(spot)) && !gentle) return part
        }
        return null
    }

    /** ADR 0016: PAIN of any severity, or SORE above MILD, holds weight back. */
    private fun holdsWeight(spot: OpenSpot) = spot.kind == BodyKind.PAIN || (spot.kind == BodyKind.SORE && spot.severity != BodySeverity.MILD)

    private fun garminMuscles(garmin: String?): List<String> {
        garmin ?: return emptyList()
        return mappings.garminNameMuscles[garmin] ?: mappings.garminCategoryMuscles[garmin.substringBefore('.')].orEmpty()
    }

    private fun base(part: String) = part.removeSuffix("-left").removeSuffix("-right")

    private fun refuse(field: String, reason: WorkoutIssue.Reason): Nothing = throw InvalidWorkoutException(WorkoutIssue(field, reason))

    companion object {
        private val GARMIN = Regex("^[A-Z0-9_]+\\.[A-Z0-9_]+$")

        /** The identity of a step across edits: its exercise, or for the coach's own step its Garmin key and name. */
        fun identity(step: WorkoutStep): String = step.exerciseId ?: "${step.garmin}|${step.name.lowercase()}"

        /** True when [now] asks more of the body than [before]: more sets, reps, hold, duration or weight, or another kind of dose. */
        fun raised(before: WorkoutStep, now: WorkoutStep): Boolean =
            now.sets > before.sets ||
                (before.reps == null) != (now.reps == null) || (before.holdSeconds == null) != (now.holdSeconds == null) ||
                (before.durationSeconds == null) != (now.durationSeconds == null) ||
                (now.reps ?: 0) > (before.reps ?: 0) || (now.holdSeconds ?: 0) > (before.holdSeconds ?: 0) ||
                (now.durationSeconds ?: 0) > (before.durationSeconds ?: 0) || (now.weightKg ?: 0.0) > (before.weightKg ?: 0.0)
    }
}
