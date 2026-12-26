package dev.opencoach.app.persistence

import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.ConnectionCallback
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.sql.Connection

/**
 * V62 `data_retention` (ADR 0049 section 2.3) on a V61 database that has data: nothing is backfilled (no row = keep everything), the checks keep the
 * choices to the ADR's numbers, `user_id` has no default, the user's delete cascades, and row-level security shows the app role only its own row.
 */
class RetentionMigrationTest {

    private fun user(jdbc: JdbcTemplate, name: String): Long = checkNotNull(
        jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id", Long::class.java, name),
    )

    @Test
    fun `V62 on a filled V61 adds the table without a row, so nobody has a choice and nothing would go`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("61").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val id = user(jdbc, "before")
        jdbc.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at) VALUES (?, '2015-01-01', '{}', now())", id)

        Flyway.configure().dataSource(dataSource).load().migrate()

        assertThat(jdbc.queryForObject("SELECT count(*) FROM data_retention", Long::class.java)).describedAs("no backfill").isZero()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_summary WHERE user_id = ?", Long::class.java, id)).isEqualTo(1)
    }

    @Test
    fun `the checks, the missing user_id default and the cascade`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val id = user(jdbc, "checks")
        fun refused(history: String, chats: String) = assertThatThrownBy {
            jdbc.update("INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (?, $history, $chats, now())", id)
        }.isInstanceOf(DataIntegrityViolationException::class.java)

        refused("6", "NULL")
        refused("13", "NULL")
        refused("NULL", "6")
        refused("NULL", "24")
        assertThatThrownBy { jdbc.update("INSERT INTO data_retention (history_months, updated_at) VALUES (12, now())") }
            .describedAs("no user_id default (ADR 0019 U19.2)").isInstanceOf(DataIntegrityViolationException::class.java)
        for ((history, chats) in listOf("12" to "3", "24" to "12", "60" to "NULL", "NULL" to "NULL")) {
            jdbc.update("DELETE FROM data_retention WHERE user_id = ?", id)
            jdbc.update("INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (?, $history, $chats, now())", id)
        }
        assertThatThrownBy { jdbc.update("INSERT INTO data_retention (user_id, history_months, updated_at) VALUES (?, 12, now())", id) }
            .describedAs("one row per person").isInstanceOf(DataIntegrityViolationException::class.java)

        jdbc.update("DELETE FROM app_user WHERE id = ?", id)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM data_retention", Long::class.java)).isZero()
    }

    @Test
    fun `row-level security shows the app role only the row of the user in scope and refuses a write for another user`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val a = user(jdbc, "rls-a")
        val b = user(jdbc, "rls-b")
        jdbc.update("INSERT INTO data_retention (user_id, history_months, updated_at) VALUES (?, 12, now())", b)

        fun <T> asApp(scope: Long?, block: (Connection) -> T): T = checkNotNull(
            jdbc.execute(
                ConnectionCallback<T> { c ->
                    c.createStatement().use { it.execute("SET ROLE garmincoach_app") }
                    if (scope != null) {
                        c.prepareStatement("SELECT set_config('garmincoach.user_id', ?, false)").use { st ->
                            st.setString(1, scope.toString())
                            st.execute()
                        }
                    }
                    try {
                        block(c)
                    } finally {
                        c.createStatement().use { it.execute("RESET ROLE") }
                    }
                },
            ),
        )
        fun count(c: Connection): Long = c.createStatement().use { s -> s.executeQuery("SELECT count(*) FROM data_retention").use { rs -> rs.next(); rs.getLong(1) } }

        assertThat(asApp(null) { count(it) }).describedAs("without a scope").isZero()
        assertThat(asApp(a) { count(it) }).describedAs("A's scope").isZero()
        assertThat(asApp(b) { count(it) }).describedAs("B's scope").isEqualTo(1L)
        assertThatThrownBy {
            asApp(a) { c -> c.createStatement().use { it.execute("INSERT INTO data_retention (user_id, history_months, updated_at) VALUES ($b, 12, now())") } }
        }.hasStackTraceContaining("row-level security")
        assertThat(asApp(b) { c -> c.createStatement().use { it.executeUpdate("DELETE FROM data_retention WHERE user_id = $a") } }).isZero()
    }
}
