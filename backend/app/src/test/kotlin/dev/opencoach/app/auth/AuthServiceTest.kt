package dev.opencoach.app.auth

import dev.opencoach.app.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** Sliding expiry, the hourly `last_used_at` write, revocation and password change, driven by a movable Clock. */
class AuthServiceTest {
    private val t0 = Instant.parse("2026-03-15T10:00:00Z")
    private val clock = MutableClock(t0)
    private val repo = InMemoryAuthRepository()
    private val service = AuthService(repo, clock, LoginThrottle(), cost = 4)
    private val password = "correct horse battery"

    init {
        repo.createUser("alex", service.hash(password), Role.ADMIN, t0)
    }

    private fun login(client: ClientType = ClientType.WEB) = service.login("Alex ", password, client, null, "1.1.1.1").token

    @Test
    fun `only the SHA-256 of the token is stored, never the token`() {
        val token = login()
        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+")
        assertThat(repo.sessions.single().token).isEqualTo(SessionTokens.sha256Hex(token)).isNotEqualTo(token)
    }

    @Test
    fun `web sessions last 30 days and app sessions 180 days`() {
        login(ClientType.WEB)
        login(ClientType.APP)
        assertThat(repo.sessions.map { Duration.between(t0, it.expiresAt).toDays() }).containsExactly(30L, 180L)
    }

    @Test
    fun `a session is valid until its expiry and refused after it, by the injected clock`() {
        val token = login()
        clock.now = t0.plus(Duration.ofDays(30)).minusSeconds(1)
        assertThat(service.authenticate(token)).isNotNull()

        val unused = service.login("alex", password, ClientType.WEB, null, "1.1.1.1").token
        clock.now = clock.now.plus(Duration.ofDays(30)).plusSeconds(1)
        assertThat(service.authenticate(unused)).isNull()
    }

    @Test
    fun `use slides the expiry and writes last_used_at at most once an hour`() {
        val token = login()
        clock.now = t0.plusSeconds(59 * 60)
        assertThat(service.authenticate(token)!!.refreshed).isFalse()
        assertThat(repo.touches).isZero()

        clock.now = t0.plusSeconds(60 * 60)
        assertThat(service.authenticate(token)!!.refreshed).isTrue()
        assertThat(repo.touches).isEqualTo(1)
        assertThat(repo.sessions.single().expiresAt).isEqualTo(clock.now.plus(Duration.ofDays(30)))
        assertThat(repo.sessions.single().lastUsedAt).isEqualTo(clock.now)

        clock.now = clock.now.plusSeconds(30 * 60)
        service.authenticate(token)
        assertThat(repo.touches).isEqualTo(1)
    }

    @Test
    fun `a disabled user's session stops working at once`() {
        val token = login()
        repo.disable("alex", t0)
        assertThat(service.authenticate(token)).isNull()
    }

    @Test
    fun `an unknown, empty or oversized token is refused`() {
        assertThat(service.authenticate("nope")).isNull()
        assertThat(service.authenticate("")).isNull()
        assertThat(service.authenticate("a".repeat(500))).isNull()
    }

    @Test
    fun `changing the password ends the other sessions and keeps the current one`() {
        val current = login()
        val other = login(ClientType.APP)
        val session = service.authenticate(current)!!
        service.changePassword(session.user, session, password, "another long password")
        assertThat(service.authenticate(current)).isNotNull()
        assertThat(service.authenticate(other)).isNull()
        assertThatThrownBy { service.login("alex", password, ClientType.WEB, null, "1.1.1.1") }
            .isInstanceOf(AuthException::class.java).hasFieldOrPropertyWithValue("code", "INVALID_CREDENTIALS")
        service.login("alex", "another long password", ClientType.WEB, null, "1.1.1.1")
    }

    @Test
    fun `a wrong current password or a short new password changes nothing`() {
        val session = service.authenticate(login())!!
        assertThatThrownBy { service.changePassword(session.user, session, "wrong wrong wrong", "another long password") }
            .hasFieldOrPropertyWithValue("code", "INVALID_CREDENTIALS")
        assertThatThrownBy { service.changePassword(session.user, session, password, "short") }
            .hasFieldOrPropertyWithValue("code", "PASSWORD_TOO_SHORT")
        service.login("alex", password, ClientType.WEB, null, "1.1.1.1")
    }

    @Test
    fun `a new password equal to the current one is 400 PASSWORD_UNCHANGED and changes nothing`() {
        val current = login()
        val other = login(ClientType.APP)
        val session = service.authenticate(current)!!
        assertThatThrownBy { service.changePassword(session.user, session, password, password) }
            .hasFieldOrPropertyWithValue("code", "PASSWORD_UNCHANGED")
        assertThat(service.authenticate(other)).describedAs("other sessions stay").isNotNull()
        service.login("alex", password, ClientType.WEB, null, "1.1.1.1")
    }

    // --- confirmPassword (ADR 0049 rule 2): the one function that asks for the password again ---

    @Test
    fun `confirmPassword accepts the right password and a wrong one is 401 INVALID_CREDENTIALS`() {
        val user = service.authenticate(login())!!.user
        service.confirmPassword(user, password)
        assertThatThrownBy { service.confirmPassword(user, "wrong wrong wrong") }
            .isInstanceOf(AuthException::class.java).hasFieldOrPropertyWithValue("code", "INVALID_CREDENTIALS")
            .hasFieldOrPropertyWithValue("status", org.springframework.http.HttpStatus.UNAUTHORIZED)
    }

    @Test
    fun `a wrong password in confirmPassword counts in the username limit shared with login, and ten wrong ones lock the eleventh`() {
        val user = service.authenticate(login())!!.user
        repeat(9) { assertThatThrownBy { service.confirmPassword(user, "wrong wrong wrong") }.hasFieldOrPropertyWithValue("code", "INVALID_CREDENTIALS") }
        // The tenth wrong one is a wrong login attempt as well: nine in confirmPassword plus one at the door make ten.
        assertThatThrownBy { service.login("alex", "wrong wrong wrong", ClientType.WEB, null, "9.9.9.9") }
            .hasFieldOrPropertyWithValue("code", "INVALID_CREDENTIALS")
        assertThatThrownBy { service.confirmPassword(user, password) }
            .hasFieldOrPropertyWithValue("code", "TOO_MANY_ATTEMPTS")
            .hasFieldOrPropertyWithValue("status", org.springframework.http.HttpStatus.TOO_MANY_REQUESTS)
        assertThat((runCatching { service.confirmPassword(user, password) }.exceptionOrNull() as AuthException).retryAfterSeconds).isEqualTo(3600L)
        clock.now = t0.plus(Duration.ofHours(1)).plusSeconds(1)
        service.confirmPassword(user, password)
    }

    @Test
    fun `a right password in confirmPassword gives its attempt back`() {
        val user = service.authenticate(login())!!.user
        repeat(30) { service.confirmPassword(user, password) }
        repeat(9) { assertThatThrownBy { service.confirmPassword(user, "wrong wrong wrong") }.hasFieldOrPropertyWithValue("code", "INVALID_CREDENTIALS") }
        service.confirmPassword(user, password)
    }

    @Test
    fun `confirmPassword of a user who is gone or whose id is another one is 401 UNAUTHENTICATED`() {
        val user = service.authenticate(login())!!.user
        assertThatThrownBy { service.confirmPassword(user.copy(id = user.id + 99), password) }.hasFieldOrPropertyWithValue("code", "UNAUTHENTICATED")
    }

    @Test
    fun `the session carries the user's must-change flag, and a successful change clears it`() {
        repo.mustChangePassword += repo.users.single().id
        val token = login()
        val session = service.authenticate(token)!!
        assertThat(session.mustChangePassword).isTrue()
        service.changePassword(session.user, session, password, "another long password")
        assertThat(service.authenticate(token)!!.mustChangePassword).isFalse()
    }

    @Test
    fun `unknown and disabled users get the same failure as a wrong password`() {
        repo.createUser("mallory", service.hash(password), Role.USER, t0)
        repo.disable("mallory", t0)
        val codes = listOf("nobody" to password, "alex" to "wrong wrong wrong", "mallory" to password, "x" to "y").map { (u, p) ->
            val e = runCatching { service.login(u, p, ClientType.WEB, null, "2.2.2.${u.length}") }.exceptionOrNull() as AuthException
            e.status to e.code
        }
        assertThat(codes.toSet()).containsExactly(org.springframework.http.HttpStatus.UNAUTHORIZED to "INVALID_CREDENTIALS")
    }

    @Test
    fun `a password longer than bcrypt can use is refused, not truncated`() {
        assertThatThrownBy { service.validateNewPassword("x".repeat(73)) }.hasFieldOrPropertyWithValue("code", "PASSWORD_TOO_LONG")
        assertThatThrownBy { service.login("alex", password + "x".repeat(60), ClientType.WEB, null, "1.1.1.1") }
            .hasFieldOrPropertyWithValue("code", "INVALID_CREDENTIALS")
    }
}
