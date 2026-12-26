package dev.opencoach.app.persistence

import dev.opencoach.app.auth.Role
import dev.opencoach.app.auth.SealedValue
import dev.opencoach.app.support.PostgresTestContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant

/**
 * V63 (ADR 0049 section 3.1): each "used once" rule is one conditional UPDATE, so the answer of the repository (one row changed or not) is what decides
 * between two requests, whatever order they come in. These cases put the second request after the first, which is the same statement.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, JdbcAuthRepository::class, JdbcSecondFactorRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class JdbcSecondFactorRepositoryTest {
    @Autowired lateinit var repo: JdbcSecondFactorRepository
    @Autowired lateinit var auth: JdbcAuthRepository
    @Autowired lateinit var jdbc: JdbcTemplate

    private val now = Instant.parse("2026-03-15T10:00:00Z")
    private val sealed = SealedValue(ByteArray(12) { 1 }, byteArrayOf(1, 2, 3))
    private val hashes = List(3) { "%064x".format(it + 1) }

    @AfterEach
    fun clean() {
        jdbc.update("DELETE FROM app_user")
    }

    private fun user(name: String) = auth.createUser(name, "\$2a\$12\$hash", Role.USER, now)

    private fun on(id: Long, step: Long = 10, codes: List<String> = hashes) {
        assertThat(repo.start(id, sealed, now)).isTrue()
        assertThat(repo.confirm(id, step, now, now.minus(Duration.ofMinutes(30)), sealed.nonce, codes)).isTrue()
    }

    @Test
    fun `a started second step is not on, and starting again replaces the secret and the time`() {
        val id = user("anna")
        assertThat(repo.start(id, sealed, now)).isTrue()
        assertThat(repo.find(id)!!.confirmedAt).isNull()
        assertThat(repo.start(id, SealedValue(ByteArray(12) { 2 }, byteArrayOf(9)), now.plusSeconds(60))).isTrue()
        val row = repo.find(id)!!
        assertThat(row.secret.ciphertext).containsExactly(9)
        assertThat(row.createdAt).isEqualTo(now.plusSeconds(60))
        assertThat(repo.usersWithSecondFactor(listOf(id))).isEmpty()
    }

    @Test
    fun `confirm turns nothing on when a setup replaced the secret after the code was checked, and the proof of the current secret still works`() {
        val id = user("anna")
        val secretB = SealedValue(ByteArray(12) { 2 }, byteArrayOf(9))
        repo.start(id, sealed, now)
        repo.start(id, secretB, now) // a second tab: B replaces A, the code was proved against A
        assertThat(repo.confirm(id, 5, now, now.minus(Duration.ofMinutes(30)), sealed.nonce, hashes)).isFalse()
        assertThat(repo.find(id)!!.confirmedAt).isNull()
        assertThat(repo.recoveryCodesLeft(id)).describedAs("no recovery codes stored").isZero()
        assertThat(repo.confirm(id, 5, now, now.minus(Duration.ofMinutes(30)), secretB.nonce, hashes)).isTrue()
        assertThat(repo.recoveryCodesLeft(id)).isEqualTo(3)
    }

    @Test
    fun `replacing the recovery codes twice at the same moment leaves one set, never both`() {
        val id = user("anna")
        on(id)
        val other = List(3) { "%064x".format(it + 100) }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            repeat(15) {
                pool.invokeAll(listOf(java.util.concurrent.Callable { repo.replaceRecoveryCodes(id, hashes) }, java.util.concurrent.Callable { repo.replaceRecoveryCodes(id, other) })).forEach { it.get() }
                assertThat(repo.recoveryCodesLeft(id)).describedAs("round $it").isEqualTo(3)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `replacing the recovery codes and an admin's reset at the same moment never throw and always end empty`() {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            repeat(30) { round ->
                val id = user("anna$round")
                on(id)
                val results = pool.invokeAll(
                    listOf(
                        java.util.concurrent.Callable { repo.replaceRecoveryCodes(id, hashes) },
                        java.util.concurrent.Callable { auth.endSecondFactorAndSessions(id) },
                    ),
                )
                // A replace that comes after the reset finds no row to lock and stores its codes for nobody's step: only a failure is wrong here.
                results.forEach { it.get() }
                auth.endSecondFactorAndSessions(id)
                assertThat(repo.find(id)).describedAs("round $round").isNull()
                assertThat(jdbc.queryForObject("SELECT count(*) FROM recovery_code WHERE user_id = ?", Int::class.java, id)).describedAs("round $round").isZero()
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `confirm turns it on once, a second confirm with a later step changes nothing, and starting again does not touch a second step that is on`() {
        val id = user("anna")
        on(id)
        assertThat(repo.confirm(id, 11, now, now.minus(Duration.ofMinutes(30)), sealed.nonce, hashes.take(1))).describedAs("already on").isFalse()
        assertThat(repo.recoveryCodesLeft(id)).describedAs("the codes of the first confirm stay").isEqualTo(3)
        assertThat(repo.find(id)!!.lastUsedStep).isEqualTo(10)
        assertThat(repo.start(id, SealedValue(ByteArray(12), byteArrayOf(7)), now)).isFalse()
        assertThat(repo.find(id)!!.secret.ciphertext).containsExactly(1, 2, 3)
        assertThat(repo.usersWithSecondFactor(listOf(id))).containsExactly(id)
    }

    @Test
    fun `confirm refuses a start older than the cut off, and one on the cut off is good`() {
        val id = user("anna")
        repo.start(id, sealed, now)
        assertThat(repo.confirm(id, 5, now, now.plusSeconds(1), sealed.nonce, hashes)).isFalse()
        assertThat(repo.find(id)!!.confirmedAt).isNull()
        assertThat(repo.recoveryCodesLeft(id)).isZero()
        assertThat(repo.confirm(id, 5, now, now, sealed.nonce, hashes)).isTrue()
    }

    @Test
    fun `a step is used once and only a later one after it, and an unconfirmed row has none to use`() {
        val id = user("anna")
        repo.start(id, sealed, now)
        assertThat(repo.useStep(id, 1)).describedAs("not on yet").isFalse()
        repo.confirm(id, 10, now, now, sealed.nonce, hashes)
        assertThat(repo.useStep(id, 10)).describedAs("the step of the confirm").isFalse()
        assertThat(repo.useStep(id, 9)).describedAs("older").isFalse()
        assertThat(repo.useStep(id, 11)).isTrue()
        assertThat(repo.useStep(id, 11)).describedAs("the same step twice").isFalse()
        assertThat(repo.find(id)!!.lastUsedStep).isEqualTo(11)
    }

    @Test
    fun `a recovery code is used once, only by its own person, and new codes replace all of them`() {
        val anna = user("anna")
        val bert = user("bert")
        on(anna)
        on(bert)
        assertThat(repo.useRecoveryCode(bert, hashes[0], now)).isTrue()
        assertThat(repo.useRecoveryCode(bert, hashes[0], now)).describedAs("the same code twice").isFalse()
        assertThat(repo.useRecoveryCode(anna, "f".repeat(64), now)).describedAs("unknown").isFalse()
        assertThat(repo.recoveryCodesLeft(bert)).isEqualTo(2)
        assertThat(repo.recoveryCodesLeft(anna)).describedAs("the same hash of another person is another row").isEqualTo(3)

        repo.replaceRecoveryCodes(anna, listOf("e".repeat(64)))
        assertThat(repo.recoveryCodesLeft(anna)).isEqualTo(1)
        assertThat(repo.useRecoveryCode(anna, hashes[1], now)).describedAs("an old code of the replaced set").isFalse()
        assertThat(repo.useRecoveryCode(anna, "e".repeat(64), now)).isTrue()
    }

    @Test
    fun `clear empties both tables for one person and nobody else`() {
        val anna = user("anna")
        val bert = user("bert")
        on(anna)
        on(bert)
        repo.clear(anna)
        assertThat(repo.find(anna)).isNull()
        assertThat(repo.recoveryCodesLeft(anna)).isZero()
        assertThat(repo.find(bert)).isNotNull()
        assertThat(repo.recoveryCodesLeft(bert)).isEqualTo(3)
        assertThat(repo.usersWithSecondFactor(listOf(anna, bert))).containsExactly(bert)
        assertThat(repo.usersWithSecondFactor(emptyList())).isEmpty()
    }
}
