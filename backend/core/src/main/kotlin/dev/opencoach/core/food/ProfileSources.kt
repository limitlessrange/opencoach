package dev.opencoach.core.food

import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.weight.WeightDirection
import java.time.LocalDate

/** The fixed meals of ADR 0022 F15. They live on the coach profile, which `food` does not know (ADR 0047 step 6). */
fun interface FixedMealSource {
    fun fixedMeals(userId: UserId): List<FixedMeal>
}

/**
 * What the targets need of the coach profile, from one read of it: the carb guide (ADR 0022 F22), the direction and pace of the
 * weight (F23), and [week], the sessions of the week that starts on the given Monday as Vandaag and Week show them (F22.2: accepted
 * plan, fixed sessions, one-offs, matched to activities). [week] reads only when it is asked.
 */
class TargetProfile(
    val carbGuide: Boolean,
    val weightPaceKgPerWeek: Double,
    val weightDirection: WeightDirection?,
    val week: (LocalDate) -> List<PlanWorkout>,
)

fun interface TargetProfileSource {
    fun targetProfile(userId: UserId): TargetProfile
}
