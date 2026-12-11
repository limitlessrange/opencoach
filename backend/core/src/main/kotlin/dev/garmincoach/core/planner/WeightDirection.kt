package dev.garmincoach.core.planner

/**
 * ADR 0022 F23 (design D77 section 1): what the person wants the weight to do. The pace is a magnitude in kg per week, never signed;
 * [paces] are the ones allowed with this direction and [defaultPace] is the one a switch to it selects when the stored pace is not
 * allowed for it. `null` in the profile means "not chosen": computed as [HOLD], no deficit and no surplus, until the person chooses.
 */
enum class WeightDirection(val paces: Set<Double>, val defaultPace: Double) {
    LOSE(setOf(0.25, 0.5, 0.75), 0.5),
    HOLD(setOf(0.0), 0.0),
    GAIN(setOf(0.25, 0.5), 0.25),
    ;

    companion object {
        /** The paces of a profile without a direction: only 0. */
        val UNSET_PACES: Set<Double> = setOf(0.0)

        /** Whether [direction] (null = not chosen) and [pace] are a valid pair (ADR 0022 F23). */
        fun valid(direction: WeightDirection?, pace: Double): Boolean = pace in (direction?.paces ?: UNSET_PACES)

        /** The wire name of a direction, parsed strictly (upper case); null for anything else. */
        fun parse(text: String?): WeightDirection? = entries.firstOrNull { it.name == text }
    }
}
