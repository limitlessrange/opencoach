package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

/** V55 (ADR 0034 section 17) from a V54 database: an existing `user_display` row gets SYSTEM / VOLT; the checks refuse other values. Runs as the owner. */
class DisplayColourMigrationTest {

    @Test
    fun `V55 gives an existing display row SYSTEM and VOLT and its checks refuse other values`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("54").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val id = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('display-colour', 'h', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        jdbc.update("INSERT INTO user_display (user_id, large_text, start_screen, updated_at) VALUES (?, true, 'TODAY', now())", id)

        Flyway.configure().dataSource(dataSource).load().migrate()

        val row = jdbc.queryForMap("SELECT large_text, colour_mode, accent FROM user_display WHERE user_id = ?", id)
        assertThat(row.values).describedAs("the old value stays, the new ones default").containsExactly(true, "SYSTEM", "VOLT")
        assertThatThrownBy { jdbc.update("UPDATE user_display SET colour_mode = 'BLUE' WHERE user_id = ?", id) }
            .describedAs("colour mode").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { jdbc.update("UPDATE user_display SET accent = 'RED' WHERE user_id = ?", id) }
            .describedAs("accent").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { jdbc.update("UPDATE user_display SET colour_mode = 'dark' WHERE user_id = ?", id) }
            .describedAs("case matters").isInstanceOf(DataIntegrityViolationException::class.java)
        for (mode in listOf("SYSTEM", "DARK", "LIGHT")) assertThat(jdbc.update("UPDATE user_display SET colour_mode = '$mode' WHERE user_id = ?", id)).isEqualTo(1)
        for (accent in listOf("VOLT", "FLARE", "PULSE")) assertThat(jdbc.update("UPDATE user_display SET accent = '$accent' WHERE user_id = ?", id)).isEqualTo(1)
    }
}
