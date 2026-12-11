package dev.garmincoach.core.food

import java.time.LocalDate

/**
 * The calorie start from body data (ADR 0033 section 5.4): [restingKcal] is the Mifflin-St Jeor resting expenditure `RMR` (the floor's `B`
 * fallback, section 5.4.2), [expenditureKcal] is `E_b = min(5000, RMR * PAL)`. Derived numbers only: no body value is in here, so it may be
 * logged and stored like any other expenditure.
 */
data class BodyEstimateResult(val restingKcal: Double, val expenditureKcal: Double)

/** What a missing calorie start needs (`targetNeeds` of `GET /api/food`, ADR 0033 sections 5.4.5 and 9). */
enum class TargetNeeds { BODY, WEIGHT }

/**
 * ADR 0033 section 5.4, pure and the one place the formula lives:
 * ```
 * A    = year(today in the user's zone) - birthYear
 * RMR  = 10*W + 6.25*heightCm - 5*A + s        s: MALE +5, FEMALE -161, UNSAID -78
 * PAL  = SITTING 1.3, STANDING 1.5, HEAVY 1.7
 * E_b  = min(5000, RMR * PAL)
 * ```
 * `W` is S2's weight (the 7-day average, else the latest weigh-in) and only counts with the latest weigh-in at most [WEIGH_IN_MAX_DAYS]
 * days before today; else there is no estimate (`targetNeeds: WEIGHT`).
 */
object BodyEstimate {
    const val MAX_KCAL = 5000.0
    const val WEIGH_IN_MAX_DAYS = 30L
    const val MIN_AGE = 18
    const val MAX_AGE = 100

    /**
     * The estimate of [today], or null without a usable weight ([weightKg] null, no [latestWeighIn], or one older than 30 days) or for an
     * age under 18 (refused at save, section 5.4.6; checked again so a clock that went back can never give a minor a target).
     */
    fun of(profile: BodyProfile, weightKg: Double?, latestWeighIn: LocalDate?, today: LocalDate): BodyEstimateResult? {
        val w = weightKg ?: return null
        if (!hasRecentWeighIn(latestWeighIn, today)) return null
        val age = ageIn(today, profile.birthYear)
        if (age < MIN_AGE) return null
        val resting = 10.0 * w + 6.25 * profile.heightCm - 5.0 * age + sexTerm(profile.sex)
        return BodyEstimateResult(resting, minOf(MAX_KCAL, resting * pal(profile.activity)))
    }

    /** Section 5.4: "the latest weigh-in at most 30 days before today". */
    fun hasRecentWeighIn(latestWeighIn: LocalDate?, today: LocalDate): Boolean =
        latestWeighIn != null && !latestWeighIn.isBefore(today.minusDays(WEIGH_IN_MAX_DAYS))

    /** `A = year(today) - birthYear` (birth year only, never a date, section 7). */
    fun ageIn(today: LocalDate, birthYear: Int): Int = today.year - birthYear

    private fun sexTerm(sex: BodySex): Double = when (sex) {
        BodySex.MALE -> 5.0
        BodySex.FEMALE -> -161.0
        BodySex.UNSAID -> -78.0
    }

    private fun pal(activity: BodyActivity): Double = when (activity) {
        BodyActivity.SITTING -> 1.3
        BodyActivity.STANDING -> 1.5
        BodyActivity.HEAVY -> 1.7
    }
}
