package dev.opencoach.core.planner

import dev.opencoach.core.food.TargetProfile
import dev.opencoach.core.food.TargetProfileSource
import dev.opencoach.core.model.UserId
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.port.CoachProfileQueries

/** What the food targets read of the coach profile and the week's sessions (ADR 0047 step 6). A person without a profile has the defaults. */
class TargetProfiles(private val profiles: CoachProfileQueries, private val sessions: WeekSessions) : TargetProfileSource {
    override fun targetProfile(userId: UserId): TargetProfile {
        val profile = profiles.find(userId) ?: CoachProfile()
        return TargetProfile(profile.carbGuide, profile.weightPaceKgPerWeek, profile.weightDirection) { monday -> sessions.week(userId, monday, profile) }
    }
}
