package dev.opencoach.app.auth

import dev.opencoach.app.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * The rules of ADR 0019 U8 that need a state the API cannot reach in one step, with in-memory fakes: the last enabled
 * admin (the caller is always an enabled admin and cannot target themselves, so through HTTP this only happens when
 * the other admins are disabled in the meantime), and the key cleanup that runs only for a delete that is allowed.
 */
class UserAdminServiceTest {
    private val now = Instant.parse("2026-11-24T09:00:00Z")
    private val auth = InMemoryAuthRepository()
    private val admin = FakeUserAdminRepository(auth)
    private val removedKeys = mutableListOf<Long>()

    /** What the key cleanup saw of its user when it ran: "row" and/or "sessions" while they still existed. */
    private val leftAtCleanup = mutableListOf<String>()
    private var cleanupFails = false
    private val service = UserAdminService(
        repository = admin,
        auth = auth,
        passwords = AuthService(auth, MutableClock(now), LoginThrottle(), cost = 4),
        keys = { userId -> userId == auth.findOwner()?.id },
        keyCleanup = { id ->
            if (auth.users.any { it.id == id }) leftAtCleanup += "row"
            if (auth.sessions.any { it.userId == id }) leftAtCleanup += "sessions"
            if (cleanupFails) error("disk full")
            removedKeys += id
        },
        clock = MutableClock(now),
    )

    private fun user(name: String, role: Role): Long = auth.createUser(name, "hash", role, now)

    private fun actor(id: Long) = auth.users.first { it.id == id }.let { CurrentUser(it.id, it.username, it.role) }

    private fun error(block: () -> Unit): String? =
        runCatching(block).exceptionOrNull().let { (it as? AuthException)?.code ?: it?.let { e -> "unexpected $e" } }

    @Test
    fun `disabling or deleting the only enabled admin that would be left is 409 LAST_ADMIN`() {
        val owner = user("owner", Role.ADMIN)
        val caller = user("caller", Role.ADMIN)
        val target = user("target", Role.ADMIN)
        val acting = actor(caller)
        // Both other admins were disabled after the caller's request was authenticated.
        auth.disable("owner", now)
        auth.disable("caller", now)

        assertThat(error { service.setDisabled(acting, target, disabled = true) }).isEqualTo("LAST_ADMIN")
        assertThat(error { service.delete(acting, target) }).isEqualTo("LAST_ADMIN")
        assertThat(auth.users.first { it.id == target }.disabledAt).isNull()
        assertThat(removedKeys).isEmpty()
        assertThat(auth.users.first { it.id == owner }.disabledAt).isNotNull()

        auth.users.replaceAll { if (it.id == caller) it.copy(disabledAt = null) else it }
        assertThat(error { service.setDisabled(acting, target, disabled = true) }).describedAs("the caller remains").isNull()
    }

    @Test
    fun `a USER or an already disabled admin never counts as the last admin`() {
        user("owner", Role.ADMIN)
        val caller = user("caller", Role.ADMIN)
        val plain = user("plain", Role.USER)
        val sleeping = user("sleeping", Role.ADMIN)
        auth.disable("sleeping", now)
        auth.disable("owner", now)
        auth.disable("caller", now)

        assertThat(error { service.setDisabled(actor(caller), plain, disabled = true) }).isNull()
        assertThat(error { service.delete(actor(caller), sleeping) }).isNull()
        assertThat(removedKeys).containsExactly(sleeping)
    }

    @Test
    fun `the key directory is removed only for a delete that is allowed`() {
        val owner = user("owner", Role.ADMIN)
        val caller = user("caller", Role.ADMIN)
        val plain = user("plain", Role.USER)

        assertThat(error { service.delete(actor(caller), owner) }).isEqualTo("OWNER_PROTECTED")
        assertThat(error { service.delete(actor(caller), caller) }).isEqualTo("CANNOT_CHANGE_SELF")
        assertThat(error { service.delete(actor(caller), 99) }).isEqualTo("USER_NOT_FOUND")
        assertThat(removedKeys).isEmpty()

        service.delete(actor(caller), plain)
        assertThat(removedKeys).containsExactly(plain)
        assertThat(auth.users.map { it.id }).containsExactly(owner, caller)
    }

    @Test
    fun `a delete ends the sessions and deletes the row before the key is removed, so no key save can come after it`() {
        user("owner", Role.ADMIN)
        val caller = user("caller", Role.ADMIN)
        val plain = user("plain", Role.USER)
        auth.createSession(plain, "token-of-plain", ClientType.WEB, null, now, now.plusSeconds(3600))
        assertThat(auth.sessions.map { it.userId }).containsExactly(plain)

        service.delete(actor(caller), plain)

        assertThat(removedKeys).containsExactly(plain)
        assertThat(leftAtCleanup).describedAs("row or sessions still there when the key was removed").isEmpty()
    }

    @Test
    fun `a failing key cleanup after the row is gone does not undo or fail the delete`() {
        user("owner", Role.ADMIN)
        val caller = user("caller", Role.ADMIN)
        val plain = user("plain", Role.USER)
        cleanupFails = true

        assertThat(error { service.delete(actor(caller), plain) }).isNull()

        assertThat(auth.users.map { it.id }).doesNotContain(plain).contains(caller)
    }

    // --- ADR 0049 section 1.3: deleting your own account is the same delete without the "not yourself" rule ---

    @Test
    fun `a person deletes their own account with the same guards and the same cleanup as an admin's delete`() {
        val owner = user("owner", Role.ADMIN)
        val plain = user("plain", Role.USER)
        val second = user("second", Role.ADMIN)
        auth.createSession(plain, "token-of-plain", ClientType.WEB, null, now, now.plusSeconds(3600))

        assertThat(service.ownDeletion(actor(owner))).isEqualTo(OwnDeletion.OWNER)
        assertThat(service.ownDeletion(actor(plain))).isEqualTo(OwnDeletion.ALLOWED)
        assertThat(service.ownDeletion(actor(second))).describedAs("another enabled admin exists").isEqualTo(OwnDeletion.ALLOWED)

        service.deleteOwn(actor(plain))

        assertThat(auth.users.map { it.id }).containsExactly(owner, second)
        assertThat(auth.sessions).describedAs("the sessions go with the row").isEmpty()
        assertThat(removedKeys).describedAs("the key directory and the sync state go").containsExactly(plain)
        assertThat(leftAtCleanup).describedAs("row or sessions still there when the key was removed").isEmpty()
    }

    @Test
    fun `the owner and the last enabled admin cannot delete themselves, and nothing is removed`() {
        val owner = user("owner", Role.ADMIN)
        val last = user("last", Role.ADMIN)
        auth.disable("owner", now)

        assertThat(error { service.deleteOwn(actor(owner)) }).isEqualTo("OWNER_PROTECTED")
        assertThat(error { service.deleteOwn(actor(last)) }).isEqualTo("LAST_ADMIN")
        assertThat(service.ownDeletion(actor(owner))).isEqualTo(OwnDeletion.OWNER)
        assertThat(service.ownDeletion(actor(last))).isEqualTo(OwnDeletion.LAST_ADMIN)
        assertThat(auth.users.map { it.id }).containsExactly(owner, last)
        assertThat(removedKeys).isEmpty()
    }

    @Test
    fun `deleting an account that is already gone is UNAUTHENTICATED, and a failing key cleanup does not undo the delete`() {
        user("owner", Role.ADMIN)
        val plain = user("plain", Role.USER)
        assertThat(error { service.deleteOwn(CurrentUser(99, "ghost", Role.USER)) }).isEqualTo("UNAUTHENTICATED")
        assertThat(error { service.ownDeletion(CurrentUser(99, "ghost", Role.USER)) }).isEqualTo("UNAUTHENTICATED")
        cleanupFails = true
        assertThat(error { service.deleteOwn(actor(plain)) }).isNull()
        assertThat(auth.users.map { it.id }).doesNotContain(plain)
    }

    @Test
    fun `the owner may be enabled again by another admin, but never disabled`() {
        val owner = user("owner", Role.ADMIN)
        val caller = user("caller", Role.ADMIN)
        assertThat(error { service.setDisabled(actor(caller), owner, disabled = true) }).isEqualTo("OWNER_PROTECTED")
        auth.disable("owner", now)
        assertThat(error { service.setDisabled(actor(caller), owner, disabled = false) }).isNull()
        assertThat(auth.users.first { it.id == owner }.disabledAt).isNull()
    }

    @Test
    fun `hasGarminKey asks for the owner's key source only for the owner`() {
        val owner = user("owner", Role.ADMIN)
        user("plain", Role.USER)
        assertThat(service.list().associate { it.id to it.hasGarminKey }).isEqualTo(mapOf(owner to true, owner + 1 to false))
    }
}

/** [UserAdminRepository] over the users of an [InMemoryAuthRepository], so both ports see one state. */
class FakeUserAdminRepository(private val auth: InMemoryAuthRepository) : UserAdminRepository {
    val createdAt: Instant = Instant.parse("2026-11-01T00:00:00Z")
    val lastSync = mutableMapOf<Long, Instant>()

    private fun managed(user: UserRecord) =
        ManagedUser(user.id, user.username, user.role, createdAt, user.disabledAt, user.id in auth.mustChangePassword)

    override fun listUsers() = auth.users.sortedBy { it.id }.map(::managed)
    override fun findUser(id: Long) = auth.users.firstOrNull { it.id == id }?.let(::managed)
    override fun usernameExists(username: String) = auth.users.any { it.username == username }

    override fun createUser(username: String, passwordHash: String, role: Role, at: Instant): Long =
        auth.createUser(username, passwordHash, role, at).also { auth.mustChangePassword += it }

    override fun disable(id: Long, at: Instant) {
        auth.users.replaceAll { if (it.id == id && it.disabledAt == null) it.copy(disabledAt = at) else it }
        auth.deleteSessionsOfUser(id)
    }

    override fun enable(id: Long) {
        auth.users.replaceAll { if (it.id == id) it.copy(disabledAt = null) else it }
    }

    override fun resetPassword(id: Long, passwordHash: String) {
        auth.users.replaceAll { if (it.id == id) it.copy(passwordHash = passwordHash) else it }
        auth.mustChangePassword += id
        auth.deleteSessionsOfUser(id)
    }

    override fun deleteUser(id: Long) {
        auth.users.removeIf { it.id == id }
        auth.deleteSessionsOfUser(id)
    }

    override fun countEnabledAdminsExcept(exceptId: Long) =
        auth.users.count { it.role == Role.ADMIN && it.disabledAt == null && it.id != exceptId }.toLong()

    override fun lastSuccessfulSyncAt(userId: Long): Instant? = lastSync[userId]
}
