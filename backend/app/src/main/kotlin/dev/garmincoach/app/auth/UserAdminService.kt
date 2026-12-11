package dev.garmincoach.app.auth

import dev.garmincoach.app.persistence.UserScope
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
)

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
) {

    fun list(): List<UserAccount> = repository.listUsers().map { account(it) }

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
        // The cascade into the data tables is a referential action, which row-level security does not filter: no scope needed.
        repository.deleteUser(target.id)
        try {
            keyCleanup.remove(target.id)
        } catch (e: Exception) {
            // The user is gone already; the cleanup is idempotent. Logged without the message, which may name a path.
            log.error("Admin deleted user {}, but removing their Garmin key failed: {}", target.id, e.javaClass.simpleName)
            return
        }
        log.info("Admin deleted user {} with all their data", target.id)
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
