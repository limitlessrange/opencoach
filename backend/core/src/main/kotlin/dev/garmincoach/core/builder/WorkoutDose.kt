package dev.garmincoach.core.builder

import dev.garmincoach.core.coach.ActionCards

/**
 * The dose of a step as ADR 0026 section 6 and ruling B11 spell it, for the cards and the tool results: reps `{sets} × {reps}`,
 * hold `{sets} × {holdSeconds} s`, duration `{minutes} min` (whole minutes) or `{seconds} s`, with `{sets} × ` in front when
 * there is more than one set; ` per kant` / ` per side` appended when `perSide`; ` · {weightKg} kg` when set. Numbers use the
 * language's format (NL `12,5 kg`). The clients format the same way.
 */
object WorkoutDose {
    fun format(step: WorkoutStep, language: String): String {
        val lang = if (language == "en") "en" else "nl"
        fun n(v: Int) = ActionCards.number(v.toDouble(), lang, 0)
        val base = when {
            step.reps != null -> "${n(step.sets)} $TIMES ${n(step.reps)}"
            step.holdSeconds != null -> "${n(step.sets)} $TIMES ${n(step.holdSeconds)} s"
            step.durationSeconds != null -> {
                val time = if (step.durationSeconds % SECONDS_PER_MINUTE == 0) "${n(step.durationSeconds / SECONDS_PER_MINUTE)} min" else "${n(step.durationSeconds)} s"
                if (step.sets > 1) "${n(step.sets)} $TIMES $time" else time
            }
            else -> n(step.sets)
        }
        val side = if (step.perSide) " " + (if (lang == "en") "per side" else "per kant") else ""
        val weight = step.weightKg?.let { " · ${ActionCards.number(it, lang)} kg" }.orEmpty()
        return base + side + weight
    }

    private const val TIMES = "×"
    private const val SECONDS_PER_MINUTE = 60
}

/**
 * What a change of the steps does, for the WORKOUT_CHANGE card (ADR 0026 section 3, ruling B10): [added] steps, [removed] names,
 * [changed] steps (the new step, whose dose, instructions or reason is not the old one), [restChanged] steps (the new step, its
 * rest differs) and [reordered] (the steps that stayed are in another order). Steps are compared as a whole, in order; the same
 * exercise twice is compared by position (first with first), never collapsed.
 */
data class StepDiff(
    val added: List<WorkoutStep>,
    val removed: List<String>,
    val changed: List<WorkoutStep>,
    val restChanged: List<WorkoutStep> = emptyList(),
    val reordered: Boolean = false,
) {
    val isEmpty: Boolean get() = added.isEmpty() && removed.isEmpty() && changed.isEmpty() && restChanged.isEmpty() && !reordered

    companion object {
        fun of(before: List<WorkoutStep>, after: List<WorkoutStep>): StepDiff {
            val old = keyed(before)
            val now = keyed(after)
            val oldByKey = old.toMap()
            val nowKeys = now.map { it.first }.toSet()
            val oldKeys = old.map { it.first }.toSet()
            val kept = now.filter { it.first in oldByKey }
            return StepDiff(
                added = now.filter { it.first !in oldKeys }.map { it.second },
                removed = old.filter { it.first !in nowKeys }.map { it.second.name },
                changed = kept.filter { (k, s) -> oldByKey.getValue(k).let { dose(it) != dose(s) || it.how != s.how || it.why != s.why } }.map { it.second },
                restChanged = kept.filter { (k, s) -> oldByKey.getValue(k).restSeconds != s.restSeconds }.map { it.second },
                reordered = kept.map { it.first } != old.filter { it.first in nowKeys }.map { it.first },
            )
        }

        /** Each step with its identity and which occurrence of it this is (`Squat#0`, `Squat#1`). */
        private fun keyed(steps: List<WorkoutStep>): List<Pair<String, WorkoutStep>> {
            val seen = mutableMapOf<String, Int>()
            return steps.map { s ->
                val id = WorkoutValidator.identity(s)
                val n = seen.merge(id, 1, Int::plus) ?: 1
                "$id#${n - 1}" to s
            }
        }

        private fun dose(s: WorkoutStep) = listOf(s.sets, s.reps, s.holdSeconds, s.durationSeconds, s.perSide, s.weightKg)
    }
}
