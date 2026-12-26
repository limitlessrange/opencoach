package dev.opencoach.core.profile

import dev.opencoach.core.food.FixedMeal
import dev.opencoach.core.food.FixedMealSource
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.CoachSwitch
import dev.opencoach.core.profile.port.CoachProfileQueries

/** What `food` and `onboarding` read of the coach profile, through interfaces of their own (ADR 0047 step 6). */
class ProfileReads(private val profiles: CoachProfileQueries) : FixedMealSource, CoachSwitch {
    override fun fixedMeals(userId: UserId): List<FixedMeal> = profiles.find(userId)?.fixedMeals.orEmpty()

    override fun coachOn(userId: UserId): Boolean = profiles.find(userId)?.enabled ?: false
}
