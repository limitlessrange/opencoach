package dev.opencoach.app.persistence

import dev.opencoach.app.auth.AuthBootstrap
import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.auth.AuthRepository
import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.auth.LoginThrottle
import dev.opencoach.app.auth.Role
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.PostgresTestContainer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * ADR 0048 R14 on a real Postgres: two servers start on the same empty `app_user` table at the same moment. Both read "no user yet"
 * (a barrier holds each one there until the other has read too), then both go on to create the admin on two real connections.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, JdbcAuthRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED) // two threads, two connections: each statement commits on its own
@ExtendWith(OutputCaptureExtension::class)
class AuthBootstrapRaceTest {
    @Autowired lateinit var repo: JdbcAuthRepository
    @Autowired lateinit var jdbc: JdbcTemplate

    private val secretOne = "first server bootstrap password"
    private val secretTwo = "second server bootstrap password"

    @AfterEach
    fun clean() {
        jdbc.update("DELETE FROM app_user")
    }

    private fun race(nameOne: String, nameTwo: String): Int {
        val bothHaveRead = CyclicBarrier(2)
        val seeingEmptyTable = object : AuthRepository by repo {
            override fun countUsers(): Long = repo.countUsers().also { bothHaveRead.await(20, TimeUnit.SECONDS) }
        }
        val clock = MutableClock(Instant.parse("2026-03-15T10:00:00Z"))
        val service = AuthService(repo, clock, LoginThrottle(), cost = 4)
        val ready = AtomicInteger()
        fun server(name: String, password: String) = AuthBootstrap(
            seeingEmptyTable, AuthProperties(enabled = true, username = name, password = password, reset = false), service, clock,
            onUserReady = { ready.incrementAndGet() },
        )
        val pool = Executors.newFixedThreadPool(2)
        try {
            val one = pool.submit { server(nameOne, secretOne).afterSingletonsInstantiated() }
            val two = pool.submit { server(nameTwo, secretTwo).afterSingletonsInstantiated() }
            one.get(60, TimeUnit.SECONDS) // both starts succeed: no exception from either
            two.get(60, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
        return ready.get()
    }

    @Test
    fun `two starts with the same name on an empty table both succeed, one user, the loser logs one INFO without the password`(output: CapturedOutput) {
        val ready = race("alex", "alex")

        assertThat(repo.countUsers()).isEqualTo(1)
        assertThat(repo.findUser("alex")?.role).isEqualTo(Role.ADMIN)
        assertThat(ready).describedAs("only the winner readies the user").isEqualTo(1)
        assertThat(Regex("Another start created the first user").findAll(output.all).count()).isEqualTo(1)
        assertThat(Regex("Created the admin user from the environment").findAll(output.all).count()).isEqualTo(1)
        assertThat(output.all).doesNotContain(secretOne).doesNotContain(secretTwo)
    }

    @Test
    fun `a placeholder owner of a server without logins waits for a first user that is being created and then adds nothing`() {
        val firstUserLock = AdvisoryLock.FIRST_USER.base
        checkNotNull(jdbc.dataSource).connection.use { other ->
            other.autoCommit = false
            other.createStatement().use { it.execute("SELECT pg_advisory_xact_lock($firstUserLock)") }
            other.createStatement().use { it.executeUpdate("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('alex', 'x', 'ADMIN', now())") }
            val pool = Executors.newSingleThreadExecutor()
            try {
                val placeholder = pool.submit { repo.createPlaceholderOwnerIfEmpty(Instant.parse("2026-03-15T10:00:00Z")) }
                assertThatThrownBy { placeholder.get(700, TimeUnit.MILLISECONDS) }
                    .describedAs("the placeholder waits for the lock of the first user").isInstanceOf(TimeoutException::class.java)
                other.commit()
                placeholder.get(20, TimeUnit.SECONDS)
            } finally {
                pool.shutdownNow()
            }
        }

        assertThat(repo.countUsers()).describedAs("the first user, and no placeholder next to it").isEqualTo(1)
        assertThat(repo.findUser("alex")).isNotNull()
    }

    @Test
    fun `a server with logins that loses to a placeholder owner claims it in the same start (ADR 0048 R14)`() {
        val clock = MutableClock(Instant.parse("2026-03-15T10:00:00Z"))
        // The server reads "no user yet", then a server without logins makes the placeholder owner before this one creates its admin.
        val losing = object : AuthRepository by repo {
            override fun countUsers(): Long = repo.countUsers().also { repo.createPlaceholderOwnerIfEmpty(clock.instant()) }
        }
        val ready = mutableListOf<Long>()

        AuthBootstrap(
            losing, AuthProperties(enabled = true, username = "alex", password = secretOne, reset = false),
            AuthService(repo, clock, LoginThrottle(), cost = 4), clock, onUserReady = { ready += it },
        ).afterSingletonsInstantiated()

        assertThat(repo.countUsers()).isEqualTo(1)
        val owner = checkNotNull(repo.findUser("alex")) { "the placeholder was not claimed in the same start" }
        assertThat(owner.role).isEqualTo(Role.ADMIN)
        assertThat(repo.findOwner()?.isPlaceholder).isFalse()
        assertThat(ready).containsExactly(owner.id)
    }

    @Test
    fun `two starts with different names leave exactly one admin and the loser goes on without a second one`() {
        race("alex", "blake")

        assertThat(repo.countUsers()).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE role = 'ADMIN'", Long::class.java)).isEqualTo(1)
    }
}
