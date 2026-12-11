package dev.garmincoach.app.persistence

import dev.garmincoach.app.auth.ClientType
import dev.garmincoach.app.auth.Role
import dev.garmincoach.app.support.PostgresTestContainer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

/** V12 (ADR 0018): the schema constraints and the repository against real Postgres. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, JdbcAuthRepository::class)
// No wrapping transaction: a failed constraint aborts a Postgres transaction, and each case must run on its own.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class JdbcAuthRepositoryTest {
    @Autowired lateinit var repo: JdbcAuthRepository
    @Autowired lateinit var jdbc: JdbcTemplate

    private val now = Instant.parse("2026-03-15T10:00:00Z")
    private val hash = "a".repeat(64)

    @AfterEach
    fun clean() {
        jdbc.update("DELETE FROM app_user")
    }

    private fun user(name: String = "alex") = repo.createUser(name, "\$2a\$12\$hash", Role.ADMIN, now)

    @Test
    fun `a user round-trips and usernames are unique`() {
        val id = user()
        val found = repo.findUser("alex")!!
        assertThat(found.id).isEqualTo(id)
        assertThat(found.role).isEqualTo(Role.ADMIN)
        assertThat(found.disabledAt).isNull()
        assertThat(repo.countUsers()).isEqualTo(1)
        assertThatThrownBy { user() }.isInstanceOf(DataIntegrityViolationException::class.java)
    }

    @Test
    fun `the schema refuses uppercase or malformed usernames and unknown roles`() {
        assertThatThrownBy { repo.createUser("Alex", "h", Role.ADMIN, now) }.isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { repo.createUser("ab", "h", Role.ADMIN, now) }.isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { jdbc.update("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('boss', 'h', 'ROOT', now())") }
            .isInstanceOf(DataIntegrityViolationException::class.java)
    }

    @Test
    fun `a session joins its user and token hashes are unique`() {
        val id = user()
        repo.createSession(id, hash, ClientType.APP, "iPhone", now, now.plusSeconds(60))
        val s = repo.findSession(hash)!!
        assertThat(s.user.username).isEqualTo("alex")
        assertThat(s.client).isEqualTo(ClientType.APP)
        assertThat(s.expiresAt).isEqualTo(now.plusSeconds(60))
        assertThat(repo.findSession("b".repeat(64))).isNull()
        assertThatThrownBy { repo.createSession(id, hash, ClientType.WEB, null, now, now) }.isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { repo.createSession(id, "not-a-hash", ClientType.WEB, null, now, now) }.isInstanceOf(DataIntegrityViolationException::class.java)
    }

    @Test
    fun `deleting a user cascades to the sessions`() {
        val id = user()
        repo.createSession(id, hash, ClientType.WEB, null, now, now.plusSeconds(60))
        jdbc.update("DELETE FROM app_user")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_session", Long::class.java)).isZero()
    }

    @Test
    fun `changing the password keeps only the named session, a reset ends all and re-enables`() {
        val id = user()
        repo.createSession(id, hash, ClientType.WEB, null, now, now.plusSeconds(60))
        repo.createSession(id, "b".repeat(64), ClientType.WEB, null, now, now.plusSeconds(60))
        val keep = repo.findSession(hash)!!.id
        repo.changePassword(id, "new-hash", keep)
        assertThat(repo.findSession(hash)).isNotNull()
        assertThat(repo.findSession("b".repeat(64))).isNull()
        assertThat(repo.findUser("alex")!!.passwordHash).isEqualTo("new-hash")

        jdbc.update("UPDATE app_user SET disabled_at = now()")
        repo.resetUser(id, "reset-hash")
        assertThat(repo.findSession(hash)).isNull()
        assertThat(repo.findUser("alex")!!.disabledAt).isNull()
        assertThat(repo.findUser("alex")!!.passwordHash).isEqualTo("reset-hash")
    }

    @Test
    fun `the session carries must_change_password, which the bootstrap user lacks and a password change or reset clears`() {
        val id = user()
        repo.createSession(id, hash, ClientType.WEB, null, now, now.plusSeconds(60))
        assertThat(repo.findSession(hash)!!.mustChangePassword).describedAs("bootstrap").isFalse()

        jdbc.update("UPDATE app_user SET must_change_password = true WHERE id = ?", id)
        assertThat(repo.findSession(hash)!!.mustChangePassword).isTrue()
        repo.changePassword(id, "new-hash", repo.findSession(hash)!!.id)
        assertThat(repo.findSession(hash)!!.mustChangePassword).describedAs("after a change").isFalse()

        jdbc.update("UPDATE app_user SET must_change_password = true WHERE id = ?", id)
        repo.resetUser(id, "reset-hash")
        assertThat(jdbc.queryForObject("SELECT must_change_password FROM app_user WHERE id = ?", Boolean::class.java, id))
            .describedAs("after the startup reset").isFalse()
    }

    @Test
    fun `touching a session and deleting expired ones`() {
        val id = user()
        repo.createSession(id, hash, ClientType.WEB, null, now, now.plusSeconds(60))
        repo.createSession(id, "b".repeat(64), ClientType.WEB, null, now, now.plusSeconds(10))
        repo.touchSession(repo.findSession(hash)!!.id, now.plusSeconds(5), now.plusSeconds(500))
        assertThat(repo.findSession(hash)!!.lastUsedAt).isEqualTo(now.plusSeconds(5))
        repo.deleteExpiredSessions(now.plusSeconds(20))
        assertThat(repo.findSession("b".repeat(64))).isNull()
        assertThat(repo.findSession(hash)).isNotNull()
        repo.deleteSession(hash)
        assertThat(repo.findSession(hash)).isNull()
    }

    @Test
    fun `the owner is the lowest id, the placeholder only goes into an empty table, and only a placeholder can be claimed`() {
        assertThat(repo.findOwner()).isNull()
        repo.createPlaceholderOwnerIfEmpty(now)
        repo.createPlaceholderOwnerIfEmpty(now)
        val placeholder = checkNotNull(repo.findOwner())
        assertThat(placeholder.username).isEqualTo("owner")
        assertThat(placeholder.role).isEqualTo(Role.ADMIN)
        assertThat(placeholder.isPlaceholder).isTrue()

        val later = user("later")
        assertThat(repo.countUsers()).isEqualTo(2)
        assertThat(repo.findOwner()?.id).isEqualTo(placeholder.id)
        repo.createPlaceholderOwnerIfEmpty(now)
        assertThat(repo.countUsers()).isEqualTo(2)

        repo.claimPlaceholder(later, "nope", "\$2a\$12\$other")
        assertThat(repo.findUser("later")?.passwordHash).isEqualTo("\$2a\$12\$hash")

        jdbc.update("UPDATE app_user SET must_change_password = true, disabled_at = now() WHERE id = ?", placeholder.id)
        repo.claimPlaceholder(placeholder.id, "alex", "\$2a\$12\$claimed")
        val claimed = checkNotNull(repo.findUser("alex"))
        assertThat(claimed.id).isEqualTo(placeholder.id)
        assertThat(claimed.isPlaceholder).isFalse()
        assertThat(claimed.passwordHash).isEqualTo("\$2a\$12\$claimed")
        assertThat(claimed.disabledAt).isNull()
        assertThat(jdbc.queryForObject("SELECT must_change_password FROM app_user WHERE id = ?", Boolean::class.java, claimed.id)).isFalse()
        assertThat(repo.findUser("owner")).isNull()
    }
}
