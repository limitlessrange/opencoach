package dev.garmincoach.app.auth

import java.time.Instant

/** An account as the admin sees it (ADR 0019 section 6, U8): account facts only, never a password hash or a key. */
data class ManagedUser(
    val id: Long,
    val username: String,
    val role: Role,
    val createdAt: Instant,
    val disabledAt: Instant?,
    val mustChangePassword: Boolean,
)

/** Port of the user-management adapter (table `app_user`, its sessions, and the sync runs it reports). */
interface UserAdminRepository {
    /** Every user, ordered by id. */
    fun listUsers(): List<ManagedUser>

    fun findUser(id: Long): ManagedUser?

    fun usernameExists(username: String): Boolean

    /** Creates a user that must change [passwordHash]'s password at first login; returns the new id. */
    fun createUser(username: String, passwordHash: String, role: Role, at: Instant): Long

    /** Disables the user at [at] (a no-op when already disabled) and ends all their sessions. */
    fun disable(id: Long, at: Instant)

    fun enable(id: Long)

    /** Sets the password, requires a change at the next login and ends all the user's sessions. */
    fun resetPassword(id: Long, passwordHash: String)

    /** Deletes the user; the database cascades to their sessions and ALL their data. */
    fun deleteUser(id: Long)

    /** Enabled ADMIN accounts other than [exceptId]. */
    fun countEnabledAdminsExcept(exceptId: Long): Long

    /**
     * The `finishedAt` of the newest SUCCEEDED or PARTIAL sync run of [userId], else null. `sync_run` is under
     * row-level security: the caller runs this in that user's [dev.garmincoach.app.persistence.UserScope].
     */
    fun lastSuccessfulSyncAt(userId: Long): Instant?
}

/**
 * Removes what a deleted user leaves outside the database (ADR 0019 U5): their key file and its directory, their Garmin
 * client with its token, and the sync's in-memory state of that user. Never called for the owner, who cannot be deleted.
 */
fun interface UserKeyCleanup {
    fun remove(userId: Long)
}

/**
 * Whether a Garmin key source exists for a user (ADR 0019 U8 `hasGarminKey`): for the owner the environment variable
 * or the key file, for any other user only their own key file. Never returns or reads out the key.
 */
fun interface GarminKeyPresence {
    fun hasKey(userId: Long): Boolean
}
