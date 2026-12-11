package dev.garmincoach.core.food

import dev.garmincoach.core.planner.PlanWorkout
import dev.garmincoach.core.planner.PlannedKind
import kotlin.math.roundToInt

/**
 * Food around one long session: carbs before and after in grams, carbs during in grams per hour (a range), protein after in grams.
 *
 * Fuelling around a long session (ADR 0022 F22 / proposal B5 section 5), pure. Only a counted RUN, CYCLING or SWIM session of
 * [TrainingDay.LONG_MINUTES] minutes or more gets advice, and only with the guide on and a reference weight known: a guideline
 * for athletes (ACSM 2016, Jeukendrup 2014, ISSN 2017), never a prescription.
 * Before: a meal 2 to 3 hours ahead with 1.0 g/kg carbs. During: 30 to 60 g/h up to 150 minutes, 60 to 90 g/h above. After: a meal
 * within 2 hours with 1.0 g/kg carbs and 0.3 g/kg protein.
 */
data class FuelAdvice(val beforeCarbsG: Int, val duringMinGPerHour: Int, val duringMaxGPerHour: Int, val afterCarbsG: Int, val afterProteinG: Int) {
    companion object {
        private val KINDS = setOf(PlannedKind.RUN, PlannedKind.CYCLING, PlannedKind.SWIM)
        const val LONG_DURING_FROM_MINUTES = 150
        private const val ROUND_CARBS = 10.0
        private const val ROUND_PROTEIN = 5.0
        private const val PROTEIN_G_PER_KG = 0.3
        private const val DURING_LOW = 30
        private const val DURING_LOW_TOP = 60
        private const val DURING_HIGH_TOP = 90

        /** The advice for a planned item, null when it is not counted (skipped or a rest item) or has none. */
        fun of(workout: PlanWorkout, guideOn: Boolean, refKg: Double?): FuelAdvice? =
            if (TrainingDay.isCounted(workout)) of(workout.kind, workout.minutes, guideOn, refKg) else null

        fun of(kind: PlannedKind, minutes: Int, guideOn: Boolean, refKg: Double?): FuelAdvice? {
            if (!guideOn || refKg == null || kind !in KINDS || minutes < TrainingDay.LONG_MINUTES) return null
            val (low, high) = if (minutes > LONG_DURING_FROM_MINUTES) DURING_LOW_TOP to DURING_HIGH_TOP else DURING_LOW to DURING_LOW_TOP
            return FuelAdvice(round(refKg, ROUND_CARBS), low, high, round(refKg, ROUND_CARBS), round(PROTEIN_G_PER_KG * refKg, ROUND_PROTEIN))
        }

        private fun round(value: Double, step: Double): Int = ((value / step).roundToInt() * step).toInt()
    }
}
