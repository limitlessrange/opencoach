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
 * V40 (ADR 0022 F27.1) on a real Postgres, from a V39 database that already holds cached products: the alcohol of Open Food Facts
 * (`alcohol_100g`, in % vol) becomes grams per 100 only for a JSON number above 0 and up to 100; everything else stays null.
 */
class AlcoholMigrationTest {

    private fun migratedTo39(): Pair<DriverManagerDataSource, JdbcTemplate> {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("39").load().migrate()
        return dataSource to JdbcTemplate(dataSource)
    }

    private fun product(jdbc: JdbcTemplate, code: String, nutriments: String) = jdbc.update(
        "INSERT INTO food_product (code, name, unit, fetched_at, raw) VALUES (?, 'P', 'ml', now(), CAST(? AS jsonb))",
        code, """{"code":"$code","nutriments":$nutriments}""",
    )

    private fun alcohol(jdbc: JdbcTemplate, code: String): Double? =
        jdbc.queryForObject("SELECT alcohol_per_100::float8 FROM food_product WHERE code = ?", Double::class.javaObjectType, code)

    @Test
    fun `a cached alcohol number in percent by volume is converted to grams per 100, a string stays null`() {
        val (dataSource, jdbc) = migratedTo39()
        product(jdbc, "100001", """{"alcohol_100g":5.0}""")
        product(jdbc, "100002", """{"alcohol_100g":"5.0"}""")
        product(jdbc, "100003", """{"alcohol_100g":0}""")
        product(jdbc, "100004", """{"alcohol_100g":120}""")
        product(jdbc, "100005", """{"alcohol_100g":100}""")
        product(jdbc, "100006", """{"energy-kcal_100g":43}""")
        product(jdbc, "100007", """{"alcohol_100g":40}""")
        jdbc.update("INSERT INTO food_product (code, name, unit, fetched_at, raw) VALUES ('100008', 'P', 'g', now(), CAST('{\"code\":\"100008\"}' AS jsonb))")
        product(jdbc, "100009", """{"alcohol_100g":null}""")

        Flyway.configure().dataSource(dataSource).load().migrate()

        assertThat(alcohol(jdbc, "100001")).isEqualTo(3.9) // 5 % vol x 0.789 = 3.945
        assertThat(alcohol(jdbc, "100002")).describedAs("a string").isNull()
        assertThat(alcohol(jdbc, "100003")).describedAs("zero").isNull()
        assertThat(alcohol(jdbc, "100004")).describedAs("above 100").isNull()
        assertThat(alcohol(jdbc, "100005")).isEqualTo(78.9)
        assertThat(alcohol(jdbc, "100006")).describedAs("no alcohol key").isNull()
        assertThat(alcohol(jdbc, "100007")).isEqualTo(31.6)
        assertThat(alcohol(jdbc, "100008")).describedAs("no nutriments at all").isNull()
        assertThat(alcohol(jdbc, "100009")).describedAs("a JSON null").isNull()
    }

    @Test
    fun `an entry may have no alcohol or any amount of it, never a negative one`() {
        val (dataSource, jdbc) = migratedTo39()
        Flyway.configure().dataSource(dataSource).load().migrate()
        val user = checkNotNull(
            jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('alc', 'h', 'USER', now()) RETURNING id", Long::class.java),
        )
        fun insert(alcohol: String) = jdbc.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, alcohol_g, created_at, updated_at) " +
                "VALUES (?, '2026-12-01', 'DINNER', 'QUICK', 'Pils', 1, 'serving', 215, $alcohol, now(), now())",
            user,
        )

        assertThat(insert("NULL")).isEqualTo(1)
        assertThat(insert("0")).isEqualTo(1)
        assertThat(insert("19.7")).isEqualTo(1)
        assertThatThrownBy { insert("-0.1") }.isInstanceOf(DataIntegrityViolationException::class.java)
    }
}
