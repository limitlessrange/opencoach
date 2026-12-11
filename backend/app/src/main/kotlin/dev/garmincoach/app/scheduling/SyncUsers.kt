package dev.garmincoach.app.scheduling

import dev.garmincoach.core.model.UserId

/** The users as the sync sees them (`app_user`, ADR 0019 U6). Read on every call: a user added, disabled or deleted counts at once. */
interface SyncUsers {
    /** Users that are not disabled, ordered by id: the candidates of a round. */
    fun enabledUserIds(): List<UserId>

    /** Every user, disabled or not, ordered by id (stale-run cleanup at startup). */
    fun allUserIds(): List<UserId>

    /** True while [userId] exists and is not disabled. */
    fun isEnabled(userId: UserId): Boolean

    /** The owner (U1): the user with the lowest id, or null while there is no user. */
    fun ownerId(): UserId?
}
