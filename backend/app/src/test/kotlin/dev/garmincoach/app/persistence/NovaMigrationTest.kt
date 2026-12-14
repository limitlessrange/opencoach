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
 * V57 (ADR 0042 section 3) on a real Postgres, from a V56 database that already holds an entry and cached products: `food_entry` gains
 * `nova_group` and `nova_source` (both NULL for an old row), the CHECKs refuse a group outside 1..4, an unknown source and a group without a
 * source (or the reverse), and ONLY a cached product without `nova_group` in its raw node is marked stale (ruling N4).
 */
class NovaMigrationTest {

    private fun migratedTo56(): Pair<DriverManagerDataSource, JdbcTemplate> {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("56").load().migrate()
        return dataSource to JdbcTemplate(dataSource)
    }

    private fun user(jdbc: JdbcTemplate): Long = checkNotNull(
        jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('nova', 'h', 'USER', now()) RETURNING id", Long::class.java),
    )

    private fun insert(jdbc: JdbcTemplate, user: Long, group: String, source: String) = jdbc.update(
        "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, nova_group, nova_source, created_at, updated_at) " +
            "VALUES (?, '2026-12-01', 'DINNER', 'ESTIMATE', 'Cola', 330, 'ml', 139, $group, $source, now(), now())",
        user,
    )

    @Test
    fun `V57 adds nullable nova_group and nova_source columns and an entry that existed before keeps NULL in both`() {
        val (dataSource, jdbc) = migratedTo56()
        val user = user(jdbc)
        jdbc.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, created_at, updated_at) " +
                "VALUES (?, '2026-12-01', 'DINNER', 'QUICK', 'Oud', 1, 'serving', 100, now(), now())",
            user,
        )

        Flyway.configure().dataSource(dataSource).load().migrate()

        val columns = jdbc.queryForList(
            "SELECT column_name, data_type, is_nullable FROM information_schema.columns WHERE table_name = 'food_entry' AND column_name IN ('nova_group', 'nova_source') ORDER BY column_name",
        )
        assertThat(columns.map { it["column_name"] to it["data_type"] }).containsExactly("nova_group" to "smallint", "nova_source" to "text")
        assertThat(columns.map { it["is_nullable"] }).containsOnly("YES")
        assertThat(jdbc.queryForObject("SELECT nova_group IS NULL AND nova_source IS NULL FROM food_entry WHERE name = 'Oud'", Boolean::class.java)).isTrue()
    }

    @Test
    fun `the CHECKs take a group 1 to 4 with a known source, or none of both, and refuse 0, 5, an unknown source and a group without a source`() {
        val (dataSource, jdbc) = migratedTo56()
        val user = user(jdbc)
        Flyway.configure().dataSource(dataSource).load().migrate()

        assertThat(insert(jdbc, user, "NULL", "NULL")).isEqualTo(1)
        for (group in 1..4) {
            for (source in listOf("OFF", "ESTIMATE", "USER")) assertThat(insert(jdbc, user, "$group", "'$source'")).describedAs("$group $source").isEqualTo(1)
        }
        for ((group, source) in listOf("0" to "'OFF'", "5" to "'OFF'", "-1" to "'USER'", "3" to "'GUESS'", "3" to "NULL", "NULL" to "'USER'", "3" to "''")) {
            assertThatThrownBy { insert(jdbc, user, group, source) }.describedAs("group $group source $source").isInstanceOf(DataIntegrityViolationException::class.java)
        }
    }

    @Test
    fun `only a cached product without nova_group in raw is marked stale, one that has the key keeps its fetched_at`() {
        val (dataSource, jdbc) = migratedTo56()
        fun product(code: String, raw: String) = jdbc.update(
            "INSERT INTO food_product (code, name, unit, kcal_per_100, fetched_at, raw) VALUES (?, 'P', 'g', 100, '2026-12-01T00:00:00Z'::timestamptz, CAST(? AS jsonb))", code, raw,
        )
        product("1000000000001", """{"code":"1000000000001"}""")
        product("1000000000002", """{"code":"1000000000002","nova_group":4}""")
        product("1000000000003", """{"code":"1000000000003","nova_group":null}""")

        Flyway.configure().dataSource(dataSource).load().migrate()

        fun fetched(code: String) = jdbc.queryForObject("SELECT fetched_at FROM food_product WHERE code = ?", java.sql.Timestamp::class.java, code)!!.toInstant()
        assertThat(fetched("1000000000001")).describedAs("no key: 31 days older").isEqualTo(java.time.Instant.parse("2026-10-31T00:00:00Z"))
        assertThat(fetched("1000000000002")).describedAs("has the key").isEqualTo(java.time.Instant.parse("2026-12-01T00:00:00Z"))
        assertThat(fetched("1000000000003")).describedAs("the key is there, OFF said null").isEqualTo(java.time.Instant.parse("2026-12-01T00:00:00Z"))
    }

    @Test
    fun `the migration changes no row level security of food_entry`() {
        val (dataSource, jdbc) = migratedTo56()
        fun policies() = jdbc.queryForList("SELECT policyname, cmd, qual FROM pg_policies WHERE tablename = 'food_entry' ORDER BY policyname")

        val before = policies()
        Flyway.configure().dataSource(dataSource).load().migrate()

        assertThat(policies()).isEqualTo(before)
        assertThat(before).isNotEmpty()
    }
}
