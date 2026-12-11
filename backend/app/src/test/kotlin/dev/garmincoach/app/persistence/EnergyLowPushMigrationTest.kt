package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

/**
 * V52 (ADR 0034 sections 7 and 9) from a V51 database: the ledger's type check (unnamed in V36, so found by its definition in the migration)
 * accepts `ENERGY_LOW` and nothing else new, the rows that exist stay, and `notification_settings.type_energy_low` is a nullable switch (null =
 * the default). Runs as the database owner.
 */
class EnergyLowPushMigrationTest {

    private fun ledgerRow(jdbc: JdbcTemplate, userId: Long, type: String, subject: String) = jdbc.update(
        "INSERT INTO notification_sent (user_id, type, subject, sent_at, local_date) VALUES (?, ?, ?, now(), current_date)", userId, type, subject,
    )

    @Test
    fun `V52 accepts ENERGY_LOW in the ledger, keeps the rows and the other types, refuses an unknown type, and adds a nullable switch`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("51").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val user = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('person', 'h', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        ledgerRow(jdbc, user, "WORKOUT", "42")
        jdbc.update("INSERT INTO notification_settings (user_id, updated_at) VALUES (?, now())", user)
        assertThatThrownBy { ledgerRow(jdbc, user, "ENERGY_LOW", "low:2026-12-07") }
            .describedAs("before V52 the ledger does not know T6").isInstanceOf(DataIntegrityViolationException::class.java)

        Flyway.configure().dataSource(dataSource).load().migrate()

        ledgerRow(jdbc, user, "ENERGY_LOW", "low:2026-12-07")
        assertThat(jdbc.queryForList("SELECT type || ':' || subject FROM notification_sent ORDER BY 1", String::class.java))
            .containsExactly("ENERGY_LOW:low:2026-12-07", "WORKOUT:42")
        for (type in listOf("GARMIN", "BODY_CHECK", "WEIGH_IN", "WEEK")) ledgerRow(jdbc, user, type, "s-$type")
        assertThatThrownBy { ledgerRow(jdbc, user, "ENERGY_HIGH", "x") }.isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { ledgerRow(jdbc, user, "ENERGY_LOW", "") }.describedAs("the subject check stays").isInstanceOf(DataIntegrityViolationException::class.java)

        val typeChecks = jdbc.queryForList(
            "SELECT conname FROM pg_constraint WHERE conrelid = 'notification_sent'::regclass AND contype = 'c' AND pg_get_constraintdef(oid) LIKE '%WEEK%'",
            String::class.java,
        )
        assertThat(typeChecks).describedAs("exactly one type check, now with a name").containsExactly("notification_sent_type_check")
        assertThat(jdbc.queryForObject("SELECT type_energy_low FROM notification_settings WHERE user_id = ?", Boolean::class.java, user))
            .describedAs("an existing row keeps the default (null = on)").isNull()
        jdbc.update("UPDATE notification_settings SET type_energy_low = false WHERE user_id = ?", user)
        assertThat(jdbc.queryForObject("SELECT type_energy_low FROM notification_settings WHERE user_id = ?", Boolean::class.java, user)).isFalse()
    }
}
