package dev.opencoach.core.food.port

import dev.opencoach.core.food.BodyProfile
import dev.opencoach.core.model.UserId

/** V47 `body_profile` (ADR 0033 section 5.4): one row per user, all four fields required. Sensitive: never logged (`BodyProfile.toString` redacts). */
interface BodyProfiles {
    /** The user's row, or null without one. */
    fun find(userId: UserId): BodyProfile?

    /** Inserts or replaces the user's row. */
    fun save(userId: UserId, profile: BodyProfile)

    /** Removes the user's row; a no-op when there is none. */
    fun delete(userId: UserId)
}
