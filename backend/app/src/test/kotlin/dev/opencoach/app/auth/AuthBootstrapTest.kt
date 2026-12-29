package dev.opencoach.app.auth

import dev.opencoach.app.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.time.Instant

@ExtendWith(OutputCaptureExtension::class)
class AuthBootstrapTest {
    private val now = Instant.parse("2026-03-15T10:00:00Z")
    private val clock = MutableClock(now)
    private val repo = InMemoryAuthRepository()
    private val service = AuthService(repo, clock, LoginThrottle(), cost = 4)
    private val secret = "super secret bootstrap pw"

    private fun bootstrap(username: String? = "Alex", password: String? = secret, reset: Boolean = false) =
        AuthBootstrap(repo, AuthProperties(enabled = true, username = username, password = password, reset = reset), service, clock)
            .afterSingletonsInstantiated()

    @Test
    fun `an empty table gets an ADMIN with a hashed password, once`() {
        bootstrap()
        val user = repo.users.single()
        assertThat(user.username).isEqualTo("alex")
        assertThat(user.role).isEqualTo(Role.ADMIN)
        assertThat(user.passwordHash).isNotEqualTo(secret).startsWith("\$2")
        service.login("alex", secret, ClientType.WEB, null, "1.1.1.1")
    }

    @Test
    fun `the environment values are ignored once a user exists`() {
        bootstrap()
        bootstrap(username = "someone", password = "a completely different pw")
        assertThat(repo.users.map { it.username }).containsExactly("alex")
        service.login("alex", secret, ClientType.WEB, null, "1.1.1.1")
    }

    @Test
    fun `an empty table without usable values fails startup with a message that holds no secret`() {
        for ((u, p) in listOf(null to secret, "alex" to null, "alex" to "short", "ab" to secret, "alex" to "x".repeat(80))) {
            assertThatThrownBy { bootstrap(u, p) }
                .isInstanceOf(IllegalStateException::class.java)
                .hasMessageContaining("OPENCOACH_AUTH_")
                .hasMessageNotContaining(secret).hasMessageNotContaining("short")
        }
        assertThat(repo.users).isEmpty()
    }

    @Test
    fun `reset sets the password, re-enables the user, ends their sessions and logs reset without the value`(output: CapturedOutput) {
        bootstrap()
        val token = service.login("alex", secret, ClientType.APP, null, "1.1.1.1").token
        repo.disable("alex", now)
        val newPassword = "brand new reset password"

        bootstrap(password = newPassword, reset = true)

        assertThat(service.authenticate(token)).isNull()
        service.login("alex", newPassword, ClientType.WEB, null, "1.1.1.1")
        assertThatThrownBy { service.login("alex", secret, ClientType.WEB, null, "1.1.1.1") }.isInstanceOf(AuthException::class.java)
        assertThat(output.all).containsIgnoringCase("reset").doesNotContain(newPassword).doesNotContain(secret)
        assertThat(output.all).contains("OPENCOACH_AUTH_RESET is set: remove it")
        // The owner must read in both lines that the second step goes too (a flag left in place turns it off on every start).
        assertThat(output.all).contains("takes the second step off on every start").contains("their second step and recovery codes were removed")
    }

    @Test
    fun `reset for a user that does not exist fails startup`() {
        bootstrap()
        assertThatThrownBy { bootstrap(username = "ghost", reset = true) }.isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `with auth disabled the reset flag is ignored and a warning says so`(output: CapturedOutput) {
        AuthBootstrap(repo, AuthProperties(enabled = false, username = "alex", password = secret, reset = true), service, clock)
            .afterSingletonsInstantiated()
        // Only the placeholder owner (ADR 0019 U1), never a user from the environment values.
        assertThat(repo.users.map { it.username }).containsExactly(PLACEHOLDER_USERNAME)
        assertThat(output.all).contains("authentication is not enabled: the flag is ignored").doesNotContain(secret)
    }

    private fun bootstrapAuthOff() =
        AuthBootstrap(repo, AuthProperties(enabled = false), service, clock).afterSingletonsInstantiated()

    @Test
    fun `with auth disabled an empty table gets the placeholder owner, once, and an existing user is left alone`() {
        bootstrapAuthOff()
        bootstrapAuthOff()

        val owner = repo.users.single()
        assertThat(owner.username).isEqualTo("owner")
        assertThat(owner.role).isEqualTo(Role.ADMIN)
        assertThat(owner.isPlaceholder).isTrue()
        assertThat(repo.findOwner()).isEqualTo(owner)

        val other = InMemoryAuthRepository().apply { createUser("alex", service.hash(secret), Role.ADMIN, now) }
        AuthBootstrap(other, AuthProperties(enabled = false), service, clock).afterSingletonsInstantiated()
        assertThat(other.users.map { it.username }).containsExactly("alex")
    }

    @Test
    fun `with auth enabled the bootstrap claims a placeholder that is the only user, which keeps its id`() {
        bootstrapAuthOff()
        val placeholderId = repo.users.single().id

        bootstrap()

        val owner = repo.users.single()
        assertThat(owner.id).isEqualTo(placeholderId)
        assertThat(owner.username).isEqualTo("alex")
        assertThat(owner.isPlaceholder).isFalse()
        assertThat(owner.passwordHash).startsWith("\$2")
        service.login("alex", secret, ClientType.WEB, null, "1.1.1.1")
    }

    // ADR 0033 section 2.1: the users the bootstrap creates or claims never see the flow (onUserReady gets their id).

    private val ready = mutableListOf<Long>()

    private fun bootstrapReady(enabled: Boolean) =
        AuthBootstrap(repo, AuthProperties(enabled = enabled, username = "Alex", password = secret), service, clock) { ready += it }
            .afterSingletonsInstantiated()

    @Test
    fun `the environment admin created on an empty table is reported ready, and again on every later start`() {
        bootstrapReady(enabled = true)
        assertThat(ready).containsExactly(repo.users.single().id)

        // Issue 279: the server may have stopped before the first report wrote its rows.
        bootstrapReady(enabled = true)
        assertThat(ready).containsExactly(repo.users.single().id, repo.users.single().id)
    }

    @Test
    fun `the placeholder owner of auth off is reported ready on every start, also when it already existed`() {
        bootstrapReady(enabled = false)
        bootstrapReady(enabled = false)

        assertThat(ready).containsExactly(repo.users.single().id, repo.users.single().id)
    }

    @Test
    fun `a claimed placeholder keeps its id and is reported ready`() {
        bootstrapReady(enabled = false)
        ready.clear()

        bootstrapReady(enabled = true)

        assertThat(ready).containsExactly(repo.users.single().id)
    }

    @Test
    fun `a user the admin created and any other existing user is never reported ready`() {
        repo.createUser("someone", service.hash("another long password"), Role.USER, now)
        repo.createUser("alex", service.hash(secret), Role.ADMIN, now)

        bootstrapReady(enabled = true)
        bootstrapReady(enabled = false)

        assertThat(ready).isEmpty()
    }

    @Test
    fun `with auth enabled a placeholder owner next to other users is not claimed`() {
        bootstrapAuthOff()
        repo.createUser("someone", service.hash("another long password"), Role.USER, now)

        bootstrap()

        assertThat(repo.users.map { it.username }).containsExactly("owner", "someone")
        assertThat(repo.findOwner()?.isPlaceholder).isTrue()
    }

    @Test
    fun `claiming the placeholder without usable values fails startup like an empty table`() {
        bootstrapAuthOff()

        assertThatThrownBy { bootstrap(username = null) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("OPENCOACH_AUTH_USERNAME")
        assertThat(repo.users.single().isPlaceholder).isTrue()
    }

    @Test
    fun `a user record never prints its password hash`() {
        val user = UserRecord(1, "alex", "\$2a\$12\$secrethash", Role.ADMIN, null)
        assertThat(user.toString()).doesNotContain("secrethash").doesNotContain("alex")
    }
}
