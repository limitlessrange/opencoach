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
 * V66 (ADR 0050 P5) from a V65 database: a device from before stays and works (session_id null), a device can only point at the
 * SAME person's session (composite foreign key), the session's end deletes the device and nothing else, and the migration only adds.
 * Runs as the database owner.
 */
class PushDeviceSessionMigrationTest {

    private fun user(jdbc: JdbcTemplate, name: String): Long = checkNotNull(
        jdbc.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id", Long::class.java, name,
        ),
    )

    private fun session(jdbc: JdbcTemplate, user: Long, token: String): Long = checkNotNull(
        jdbc.queryForObject(
            "INSERT INTO auth_session (user_id, token_sha256, client, created_at, last_used_at, expires_at) " +
                "VALUES (?, ?, 'APP', now(), now(), now() + interval '1 day') RETURNING id",
            Long::class.java, user, token.repeat(64),
        ),
    )

    private fun device(jdbc: JdbcTemplate, user: Long, endpoint: String, session: Long?) = jdbc.update(
        "INSERT INTO push_subscription (user_id, endpoint, p256dh, auth, label, created_at, session_id) VALUES (?, ?, 'k', 's', 'phone', now(), ?)",
        user, endpoint, session,
    )

    @Test
    fun `V66 keeps a device from before with no session, refuses another person's session, and deletes the device with its session`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("65").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val anna = user(jdbc, "anna")
        val bert = user(jdbc, "bert")
        jdbc.update(
            "INSERT INTO push_subscription (user_id, endpoint, p256dh, auth, label, created_at) VALUES (?, 'https://push.example/before', 'k', 's', 'Mac', now())",
            anna,
        )

        Flyway.configure().dataSource(dataSource).load().migrate()

        assertThat(jdbc.queryForList("SELECT endpoint || ':' || coalesce(session_id::text, 'none') FROM push_subscription", String::class.java))
            .describedAs("the row from before V66 has no session and stays").containsExactly("https://push.example/before:none")
        jdbc.update("UPDATE push_subscription SET label = 'Mac 2', enabled = false WHERE user_id = ?", anna)
        jdbc.update("DELETE FROM auth_session")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_subscription", Long::class.java)).describedAs("no session to end: it stays").isEqualTo(1)

        val annaPhone = session(jdbc, anna, "a")
        val bertPhone = session(jdbc, bert, "b")
        assertThatThrownBy { device(jdbc, anna, "https://relay.example/v1/push/x", bertPhone) }
            .describedAs("a device cannot point at another person's session").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { device(jdbc, anna, "https://relay.example/v1/push/x", 999_999) }
            .describedAs("nor at a session that does not exist").isInstanceOf(DataIntegrityViolationException::class.java)
        device(jdbc, anna, "https://relay.example/v1/push/anna", annaPhone)
        device(jdbc, bert, "https://relay.example/v1/push/bert", bertPhone)

        jdbc.update("DELETE FROM auth_session WHERE id = ?", annaPhone)
        assertThat(jdbc.queryForList("SELECT endpoint FROM push_subscription ORDER BY endpoint", String::class.java))
            .describedAs("the end of a session deletes its device only: not the browser's, not the other person's")
            .containsExactly("https://push.example/before", "https://relay.example/v1/push/bert")

        jdbc.update("DELETE FROM app_user WHERE id = ?", bert)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_subscription", Long::class.java)).isEqualTo(1)

        val indexes = jdbc.queryForList("SELECT indexdef FROM pg_indexes WHERE tablename = 'push_subscription' AND indexname = 'push_subscription_session_idx'", String::class.java)
        assertThat(indexes).singleElement().asString().contains("(user_id, session_id)")
        assertThat(jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'auth_session_user_id_id_key'", String::class.java))
            .isEqualTo("UNIQUE (user_id, id)")
    }
}
