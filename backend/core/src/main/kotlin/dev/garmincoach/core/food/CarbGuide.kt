package dev.garmincoach.core.food

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Which weight the guide is based on: the goal weight (like protein) or, without one, the current weight. */
enum class RefWeight { GOAL, WEIGHT }

/** Why a day has no carb number although the guide is on. */
enum class CarbNone { NO_WEIGHT, NO_ROOM }

/** `off`: the person has not turned it on; `offer`: off, but this week holds a run, ride or swim (clients show a door row). */
enum class CarbGuideState { OFF, OFFER, ON }

/** The carb guideline of a day: [g] is the number shown, [guideG] what the class asks (g/kg x weight), [capped] when [g] is less than that. */
data class CarbTarget(val g: Int, val gPerKg: Int, val guideG: Int, val capped: Boolean, val dayClass: DayClass, val refKg: RefWeight)

/** [target] or [none] is set when the guide is on and the day has a kcal target; both are null when it is off or there is no kcal target. */
data class CarbOutcome(val target: CarbTarget?, val none: CarbNone?) {
    companion object {
        val OFF = CarbOutcome(null, null)
    }
}

/**
 * S3, the carb guide (ADR 0022 F22 / proposal B5 section 3): the ONE function that turns a training day class into grams of
 * carbohydrate. It lives inside the kcal target: protein first (S2), a fat floor of 20 % of the kcal, carbs = the guideline
 * capped by what is left, so every number on the page can be met at once. The g/kg are the low end of the ACSM/AND/DC 2016
 * ranges. The API, the coach context and the planner all call it.
 */
object CarbGuide {
    const val MIN_CARBS_G = 130
    const val FAT_FLOOR_FRACTION = 0.20
    const val KCAL_PER_G_CARB = 4.0
    const val KCAL_PER_G_PROTEIN = 4.0
    const val KCAL_PER_G_FAT = 9.0
    const val LONGEST_MINUTES_FOR_TOP = 180
    private const val STEP = 5.0

    /** g/kg of a day class; a LONG day of [longestLongMinutes] or more minutes (3 hours) asks for the top value. */
    fun gPerKg(dayClass: DayClass, longestLongMinutes: Int?): Int = when (dayClass) {
        DayClass.REST -> 3
        DayClass.LIGHT -> 4
        DayClass.MODERATE -> 5
        DayClass.HARD -> 6
        DayClass.LONG -> if ((longestLongMinutes ?: 0) >= LONGEST_MINUTES_FOR_TOP) 8 else 7
    }

    /**
     * Null target and null none when [enabled] is false or [kcal] is null (no target to fit into). [refKg] null gives
     * [CarbNone.NO_WEIGHT]; room below [MIN_CARBS_G] gives [CarbNone.NO_ROOM] (the RDA minimum: below it we show nothing).
     */
    @Suppress("LongParameterList")
    fun of(enabled: Boolean, day: TrainingDayResult, kcal: Int?, proteinG: Int?, refKg: Double?, ref: RefWeight): CarbOutcome {
        if (!enabled || kcal == null) return CarbOutcome.OFF
        if (refKg == null) return CarbOutcome(null, CarbNone.NO_WEIGHT)
        val perKg = gPerKg(day.dayClass, day.longestLongMinutes)
        val guide = perKg * refKg
        val fatFloor = ceil(FAT_FLOOR_FRACTION * kcal / KCAL_PER_G_FAT)
        val room = (kcal - KCAL_PER_G_PROTEIN * (proteinG ?: 0) - KCAL_PER_G_FAT * fatFloor) / KCAL_PER_G_CARB
        if (room < MIN_CARBS_G) return CarbOutcome(null, CarbNone.NO_ROOM)
        val fitted = (floor(minOf(guide, room) / STEP) * STEP).toInt()
        val grams = if (guide < MIN_CARBS_G) MIN_CARBS_G else fitted
        return CarbOutcome(CarbTarget(grams, perKg, guide.roundToInt(), guide > room, day.dayClass, ref), null)
    }
}
