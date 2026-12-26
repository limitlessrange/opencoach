package dev.opencoach.core.profile

import dev.opencoach.core.food.FixedMeals
import dev.opencoach.core.model.UserId
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.food.FoodService
import java.time.Clock
import java.time.ZoneId

/** `GET/PUT /api/coach/profile` (ADR 0021 section 5, R5, R17). A user without a row reads the defaults. */
class CoachProfileService(
    private val profiles: CoachProfileRepository,
    private val clock: Clock,
    /** For `madeFrom` (ADR 0022 F15.4): does today's slot already hold entries. */
    private val food: FoodService,
    private val zone: ZoneId,
) {
    fun profile(userId: UserId): CoachProfile = profiles.find(userId) ?: CoachProfile()

    /** @throws InvalidProfileException. `setupDismissedAt` of [profile] is ignored. */
    fun save(userId: UserId, sent: CoachProfile): CoachProfile {
        // ADR 0022 F15.2: a fixed meal sent without an id gets one here, before the list is judged; F15.4: madeFrom is the server's.
        val today = clock.instant().atZone(zone).toLocalDate()
        val withIds = FixedMeals.withIds(sent.fixedMeals)
        val stamped = FixedMeals.stampMadeFrom(withIds, profile(userId).fixedMeals, today) { food.holdsEntries(userId, today, it) }
        val profile = sent.copy(fixedMeals = stamped).validated()
        profiles.save(userId, profile, clock.instant())
        return profile(userId)
    }
}
