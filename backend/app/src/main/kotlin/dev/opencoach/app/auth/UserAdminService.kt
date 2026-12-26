package dev.opencoach.app.auth

import dev.opencoach.app.scope.UserScope
import org.slf4j.LoggerFactory
import org.springframework.dao.DuplicateKeyException
import java.time.Clock
import java.time.Instant

/** One row of `GET /api/admin/users` (ADR 0019 U8): account facts, never a key or a hash. */
data class UserAccount(
    val id: Long,
    val username: String,
    val role: Role,
    val createdAt: Instant,
    val disabled: Boolean,
    val hasGarminKey: Boolean,
    val lastSyncAt: Instant?,
    val mustChangePassword: Boolean,
    /** Whether the person has the second step on (ADR 0049 section 3.5). */
    val secondFactor: Boolean = false,
)

/** `GET /api/account` `delete` (ADR 0049 section 1.3). */
enum class OwnDeletion { ALLOWED, OWNER, LAST_ADMIN }

/**
 * User management for admins (ADR 0019 section 6, U8). The caller ([actor]) has been checked to be an enabled ADMIN by
 * the web layer. Protects the caller's own account, the owner (the lowest id: the env key and the legacy key file
 * belong to it) and the last enabled admin. An admin sees account facts only, never another user's data: the one data
 * table it reads, `sync_run`, is read per user in that user's [UserScope].
 */
class UserAdminService(
    private val repository: UserAdminRepository,
    private val auth: AuthRepository,
    private val passwords: AuthService,
    private val keys: GarminKeyPresence,
    private val keyCleanup: UserKeyCleanup,
    private val clock: Clock,
    private val secondFactor: SecondFactorService? = null,
) {

    fun list(): List<UserAccount> {
        val users = repository.listUsers()
        val withStep = secondFactor?.withSecondFactor(users.map { it.id }).orEmpty()
        return users.map { account(it).copy(secondFactor = it.id in withStep) }
    }

    /**
     * ADR 0049 section 3.5: an admin takes the second step off for a person who lost the phone and the codes. Never for yourself (`409
     * CANNOT_CHANGE_SELF`: use the codes or another admin), `204` also when it was off. Both tables are emptied and every session of the person
     * ends, so whoever holds one is out. The password stays.
     */
    fun resetSecondFactor(actor: CurrentUser, id: Long) {
        val target = repository.findUser(id) ?: throw AuthException.userNotFound()
        if (target.id == actor.id) throw AuthException.cannotChangeSelf()
        // One transaction: a failure never leaves the step off with the stolen phone still signed in.
        auth.endSecondFactorAndSessions(target.id)
        log.info("Admin took the second step off for user {} and ended their sessions", target.id)
    }

    /** [rawUsername] is normalised as at login. Validation order: name, password, then whether the name is taken. */
    fun create(rawUsername: String, initialPassword: String, role: Role): UserAccount {
        val username = normalizeUsername(rawUsername) ?: throw AuthException.invalidUsername()
        passwords.validateNewPassword(initialPassword)
        if (repository.usernameExists(username)) throw AuthException.usernameTaken()
        val id = try {
            repository.createUser(username, passwords.hash(initialPassword), role, clock.instant())
        } catch (_: DuplicateKeyException) {
            throw AuthException.usernameTaken() // created by a parallel request in between
        }
        log.info("Admin created user {}", id)
        return account(checkNotNull(repository.findUser(id)) { "The user just created is gone" })
    }

    /** Disabling ends the user's sessions; enabling again is allowed for anyone but yourself. */
    fun setDisabled(actor: CurrentUser, id: Long, disabled: Boolean) {
        val target = repository.findUser(id) ?: throw AuthException.userNotFound()
        if (target.id == actor.id) throw AuthException.cannotChangeSelf()
        if (!disabled) {
            repository.enable(target.id)
            log.info("Admin enabled user {}", target.id)
            return
        }
        requireRemovable(target)
        repository.disable(target.id, clock.instant())
        log.info("Admin disabled user {} and ended their sessions", target.id)
    }

    /** [id] names an existing user (ADR 0019 U17: USER_NOT_FOUND comes before the shape of the request body). */
    fun requireUser(id: Long) {
        repository.findUser(id) ?: throw AuthException.userNotFound()
    }

    /**
     * Deletes the user and ALL their data, then their key directory, Garmin client and in-memory sync state
     * ([UserKeyCleanup]). ADR 0019 U18: the row (and with it every session) goes first. A key save the user still had
     * in flight writes only under the key store's lock and only while the row exists (UserKeyStore.storeKey), so it
     * either writes before the cleanup, which then deletes the file, or writes nothing.
     */
    fun delete(actor: CurrentUser, id: Long) {
        val target = repository.findUser(id) ?: throw AuthException.userNotFound()
        if (target.id == actor.id) throw AuthException.cannotChangeSelf()
        requireRemovable(target)
        remove(target, "Admin deleted")
    }

    /**
     * ADR 0049 section 1.3: a person deletes their own account. The same as [delete] without the "not yourself" rule: the same guards, the same
     * row delete that cascades to every table and session, the same [keyCleanup].
     */
    fun deleteOwn(user: CurrentUser) {
        val target = repository.findUser(user.id) ?: throw AuthException.unauthenticated()
        requireRemovable(target)
        remove(target, "User deleted their own account:")
    }

    /** The account facts of the person themselves (the export's `account.json`); the account is gone: `401`. */
    fun own(user: CurrentUser): ManagedUser = repository.findUser(user.id) ?: throw AuthException.unauthenticated()

    /** What deleting [user]'s own account would do: [OwnDeletion.OWNER] and [OwnDeletion.LAST_ADMIN] are the two guards of [requireRemovable]. */
    fun ownDeletion(user: CurrentUser): OwnDeletion {
        val target = repository.findUser(user.id) ?: throw AuthException.unauthenticated()
        return try {
            requireRemovable(target)
            OwnDeletion.ALLOWED
        } catch (e: AuthException) {
            when (e.code) {
                "OWNER_PROTECTED" -> OwnDeletion.OWNER
                "LAST_ADMIN" -> OwnDeletion.LAST_ADMIN
                else -> throw e
            }
        }
    }

    private fun remove(target: ManagedUser, who: String) {
        // The cascade into the data tables is a referential action, which row-level security does not filter: no scope needed.
        repository.deleteUser(target.id)
        try {
            keyCleanup.remove(target.id)
        } catch (e: Exception) {
            // The user is gone already; the cleanup is idempotent. Logged without the message, which may name a path.
            log.error("{} user {}, but removing their Garmin key failed: {}", who, target.id, e.javaClass.simpleName)
            return
        }
        log.info("{} user {} with all their data", who, target.id)
    }

    /** Sets a new initial password: the user must change it at the next login, and all their sessions end. */
    fun resetPassword(id: Long, initialPassword: String) {
        val target = repository.findUser(id) ?: throw AuthException.userNotFound()
        passwords.validateNewPassword(initialPassword)
        repository.resetPassword(target.id, passwords.hash(initialPassword))
        log.info("Admin set a new initial password for user {} and ended their sessions", target.id)
    }

    private fun requireRemovable(target: ManagedUser) {
        if (target.id == auth.findOwner()?.id) throw AuthException.ownerProtected()
        val enabledAdmin = target.role == Role.ADMIN && target.disabledAt == null
        if (enabledAdmin && repository.countEnabledAdminsExcept(target.id) == 0L) throw AuthException.lastAdmin()
    }

    private fun account(user: ManagedUser): UserAccount = UserAccount(
        id = user.id,
        username = user.username,
        role = user.role,
        createdAt = user.createdAt,
        disabled = user.disabledAt != null,
        hasGarminKey = keys.hasKey(user.id),
        lastSyncAt = UserScope.run(user.id) { repository.lastSuccessfulSyncAt(user.id) },
        mustChangePassword = user.mustChangePassword,
    )

    private companion object {
        val log = LoggerFactory.getLogger(UserAdminService::class.java)
    }
}
