package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.CoachProfile
import dev.garmincoach.mobile.api.GoalSource
import dev.garmincoach.mobile.api.WeightResponse
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.i18n.Lang
import kotlin.math.floor

/** Half-up tenths with the app's nudge (ADR 0038 F9), so two goals that print the same never differ. */
private fun tenths(x: Double): Long = floor(x * 10.0 + 0.5 + 1e-9).toLong()

/** ADR 0040 R2: the app's goal wins ([GoalSource.PROFILE]) and Garmin still holds another one (a different tenth). */
fun goalDiffersInGarmin(goalKg: Double?, goalSource: GoalSource?, garminGoalKg: Double?): Boolean {
    if (goalSource != GoalSource.PROFILE || goalKg == null || garminGoalKg == null) return false
    return tenths(goalKg) != tenths(garminGoalKg)
}

fun goalDiffersInGarmin(weight: WeightResponse): Boolean = goalDiffersInGarmin(weight.goalKg, weight.goalSource, weight.garminGoalKg)

/**
 * ADR 0040 R5: the value of Gewicht's Streefgewicht row, or null = no row. The profile's goal (with its date) when it has one, else the
 * goal the weight response carries (Garmin's own), one decimal like the profile line.
 */
fun goalRowValue(profile: CoachProfile?, weight: WeightResponse?, lang: Lang): String? {
    if (profile?.weightGoalKg != null) return PlanText.weightGoalLine(profile, lang)
    val kg = weight?.goalKg ?: return null
    return "${formatNumber(kg, lang, 1)}${Char(0xA0)}kg"
}

/** The kg to name in the hint when [goalDiffersInGarmin] holds, else null. */
fun garminGoalToName(weight: WeightResponse?): Double? = weight?.takeIf { goalDiffersInGarmin(it) }?.garminGoalKg
