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
 * V74 (ADR 0035 section 11.6, issue #245) from a V73 database: the ledger's type check (named since V52) accepts `DAY_CHECK` and nothing else new,
 * every earlier type and row stays, and `notification_settings.type_day_check` is a nullable answer where NULL means not asked. Runs as the
 * database owner.
 */
class DayCheckMigrationTest {

    private fun ledgerRow(jdbc: JdbcTemplate, userId: Long, type: String, subject: String) = jdbc.update(
        "INSERT INTO notification_sent (user_id, type, subject, sent_at, local_date) VALUES (?, ?, ?, now(), current_date)", userId, type, subject,
    )

    @Test
    fun `V74 accepts DAY_CHECK in the ledger, keeps the rows and every earlier type, refuses an unknown one, and adds a switch that reads NULL on a row that exists`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("73").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val user = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('person', 'h', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        ledgerRow(jdbc, user, "ENERGY_LOW", "low:2026-12-07")
        jdbc.update("INSERT INTO notification_settings (user_id, updated_at, type_energy_low) VALUES (?, now(), false)", user)
        assertThatThrownBy { ledgerRow(jdbc, user, "DAY_CHECK", "day:2026-12-28") }
            .describedAs("before V74 the ledger does not know T7").isInstanceOf(DataIntegrityViolationException::class.java)

        Flyway.configure().dataSource(dataSource).load().migrate()

        ledgerRow(jdbc, user, "DAY_CHECK", "day:2026-12-28")
        assertThat(jdbc.queryForList("SELECT type || ':' || subject FROM notification_sent ORDER BY 1", String::class.java))
            .containsExactly("DAY_CHECK:day:2026-12-28", "ENERGY_LOW:low:2026-12-07")
        for (type in listOf("GARMIN", "WORKOUT", "BODY_CHECK", "WEIGH_IN", "WEEK")) ledgerRow(jdbc, user, type, "s-$type")
        assertThatThrownBy { ledgerRow(jdbc, user, "DAY_CHEK", "x") }.isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { ledgerRow(jdbc, user, "DAY_CHECK", "") }.describedAs("the subject check stays").isInstanceOf(DataIntegrityViolationException::class.java)

        val typeChecks = jdbc.queryForList(
            "SELECT conname FROM pg_constraint WHERE conrelid = 'notification_sent'::regclass AND contype = 'c' AND pg_get_constraintdef(oid) LIKE '%WEEK%'",
            String::class.java,
        )
        assertThat(typeChecks).describedAs("exactly one type check, with its name").containsExactly("notification_sent_type_check")

        assertThat(jdbc.queryForObject("SELECT type_day_check FROM notification_settings WHERE user_id = ?", Boolean::class.javaObjectType, user))
            .describedAs("an existing row is not asked yet").isNull()
        assertThat(jdbc.queryForObject("SELECT type_energy_low FROM notification_settings WHERE user_id = ?", Boolean::class.java, user)).describedAs("the row kept its other switch").isFalse()
        jdbc.update("UPDATE notification_settings SET type_day_check = false WHERE user_id = ?", user)
        assertThat(jdbc.queryForObject("SELECT type_day_check FROM notification_settings WHERE user_id = ?", Boolean::class.java, user)).describedAs("false is its own value").isFalse()
    }
}
