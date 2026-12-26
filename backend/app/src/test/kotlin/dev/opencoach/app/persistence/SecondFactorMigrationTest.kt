package dev.opencoach.app.persistence

import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

/**
 * V63 `second_factor` and `recovery_code` (ADR 0049 section 3.1) on a V62 database that has people and sessions: nobody gets a row (no second step
 * for anyone), the checks hold, a recovery code is once per person, and both tables go with the person (ON DELETE CASCADE).
 */
class SecondFactorMigrationTest {

    private fun user(jdbc: JdbcTemplate, name: String): Long = checkNotNull(
        jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id", Long::class.java, name),
    )

    private val hash = "a".repeat(64)

    @Test
    fun `V63 on a filled V62 adds both tables without a row and leaves people and sessions as they were`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("62").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val id = user(jdbc, "before")
        jdbc.update(
            "INSERT INTO auth_session (user_id, token_sha256, client, created_at, last_used_at, expires_at) VALUES (?, repeat('b', 64), 'WEB', now(), now(), now() + interval '1 day')", id,
        )

        Flyway.configure().dataSource(dataSource).load().migrate()

        assertThat(jdbc.queryForObject("SELECT count(*) FROM second_factor", Long::class.java)).isZero()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recovery_code", Long::class.java)).isZero()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_session WHERE user_id = ?", Long::class.java, id)).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE id = ?", Long::class.java, id)).isEqualTo(1)
    }

    @Test
    fun `the checks, one row per person and a recovery code once per person, no row-level security, and the cascade`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val anna = user(jdbc, "anna")
        val bert = user(jdbc, "bert")
        fun factor(id: Long, nonceBytes: Int = 12) = jdbc.update(
            "INSERT INTO second_factor (user_id, secret_nonce, secret_ciphertext, created_at) VALUES (?, decode(repeat('00', ?), 'hex'), decode('0102', 'hex'), now())", id, nonceBytes,
        )

        assertThatThrownBy { factor(anna, nonceBytes = 11) }.describedAs("the nonce is twelve bytes").isInstanceOf(DataIntegrityViolationException::class.java)
        factor(anna)
        factor(bert)
        assertThatThrownBy { factor(anna) }.describedAs("one row per person").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThat(jdbc.queryForMap("SELECT confirmed_at, last_used_step FROM second_factor WHERE user_id = ?", anna).values).containsOnlyNulls()

        jdbc.update("INSERT INTO recovery_code (user_id, code_sha256) VALUES (?, ?)", anna, hash)
        jdbc.update("INSERT INTO recovery_code (user_id, code_sha256) VALUES (?, ?)", bert, hash)
        assertThatThrownBy { jdbc.update("INSERT INTO recovery_code (user_id, code_sha256) VALUES (?, ?)", anna, hash) }
            .describedAs("the same code twice for one person").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { jdbc.update("INSERT INTO recovery_code (user_id, code_sha256) VALUES (?, ?)", anna, "NOT-HEX") }
            .describedAs("only a sha-256 in hex").isInstanceOf(DataIntegrityViolationException::class.java)

        val rls = jdbc.queryForList("SELECT relname FROM pg_class WHERE relname IN ('second_factor', 'recovery_code') AND relrowsecurity", String::class.java)
        assertThat(rls).describedAs("login tables like auth_session: no row-level security").isEmpty()

        jdbc.update("DELETE FROM app_user WHERE id = ?", anna)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM second_factor WHERE user_id = ?", Long::class.java, anna)).isZero()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recovery_code WHERE user_id = ?", Long::class.java, anna)).isZero()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM second_factor WHERE user_id = ?", Long::class.java, bert)).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recovery_code WHERE user_id = ?", Long::class.java, bert)).isEqualTo(1)
    }
}
