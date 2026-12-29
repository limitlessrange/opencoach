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
 * V70 (ADR 0051 H2, section 7) from a V69 database: everybody who already has a `user_functions` row, the backfilled EXISTING ones included, starts with help
 * off and never answered, no question date, and every other column stays as it was. Runs as the database owner.
 */
class HelpWithPlanningMigrationTest {

    /** V71 (ADR 0051 step 2) from a V70 database: nobody starts paused, and the new table refuses every row the job may not write. */
    @Test
    fun `V71 pauses nobody and takes one message per person and week, a proposal with its plan and the two others without`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("70").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        fun user(name: String) = checkNotNull(
            jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id", Long::class.java, name),
        )
        val yes = user("yes")
        val other = user("other")
        jdbc.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at, planning_on, planning_chosen_at) " +
                "VALUES (?, true, true, true, 'PLAIN', now(), now(), true, now())",
            yes,
        )
        fun plan(user: Long, week: String) = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO week_plan (user_id, week_start, status, source, mealie_sync, created_at, updated_at) VALUES (?, ?::date, 'DRAFT', 'MODEL', 'NONE', now(), now()) RETURNING id",
                Long::class.java, user, week,
            ),
        )
        val plan = plan(yes, "2026-12-07")
        val otherPlan = plan(other, "2026-12-07")

        Flyway.configure().dataSource(dataSource).target("71").load().migrate()

        assertThat(jdbc.queryForMap("SELECT planning_on, planning_paused_at FROM user_functions WHERE user_id = ?", yes))
            .containsEntry("planning_on", true).containsEntry("planning_paused_at", null)
        fun insert(week: String, kind: String, planId: Long?, user: Long = yes) =
            jdbc.update("INSERT INTO week_message (user_id, week_start, kind, plan_id, made_at) VALUES (?, ?::date, ?, ?, now())", user, week, kind, planId)
        for ((why, bad) in listOf<Pair<String, () -> Int>>(
            "a Tuesday" to { insert("2026-12-08", "PROPOSAL", plan) },
            "an unknown kind" to { insert("2026-12-07", "PAUSE", null) },
            "a proposal without its plan" to { insert("2026-12-07", "PROPOSAL", null) },
            "an empty message with a plan" to { insert("2026-12-07", "EMPTY", plan) },
            "a fixed message with a plan" to { insert("2026-12-07", "FIXED", plan) },
            "another person's plan" to { insert("2026-12-07", "PROPOSAL", otherPlan) },
        )) assertThatThrownBy { bad() }.describedAs(why).isInstanceOf(DataIntegrityViolationException::class.java)

        assertThat(insert("2026-12-07", "PROPOSAL", plan)).isEqualTo(1)
        assertThat(insert("2026-12-14", "EMPTY", null)).isEqualTo(1)
        assertThat(insert("2026-12-21", "FIXED", null)).isEqualTo(1)
        assertThat(insert("2026-12-07", "PROPOSAL", otherPlan, other)).isEqualTo(1)
        assertThatThrownBy { insert("2026-12-07", "EMPTY", null) }.describedAs("one row per week").isInstanceOf(DataIntegrityViolationException::class.java)

        jdbc.update("DELETE FROM week_plan WHERE id = ?", plan)
        assertThat(jdbc.queryForList("SELECT kind FROM week_message WHERE user_id = ? ORDER BY week_start", String::class.java, yes))
            .describedAs("a deleted plan takes its message along").containsExactly("EMPTY", "FIXED")
        jdbc.update("DELETE FROM app_user WHERE id = ?", yes)
        assertThat(jdbc.queryForList("SELECT user_id FROM week_message", Long::class.java)).describedAs("a deleted account takes its messages along").containsExactly(other)
    }

    @Test
    fun `V70 gives existing rows help off, never answered and never asked, and keeps every older column`() {
        val postgres = TestPostgres.newDatabase()
        val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        Flyway.configure().dataSource(dataSource).target("45").load().migrate()
        val jdbc = JdbcTemplate(dataSource)
        val existing = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at, must_change_password) VALUES ('existing', 'h', 'USER', now(), false) RETURNING id",
                Long::class.java,
            ),
        )
        Flyway.configure().dataSource(dataSource).target("69").load().migrate() // V46 backfilled the existing user with everything on
        val chosen = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('chosen', 'h', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        jdbc.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, week_chosen, food_chosen, defaults_from, fixed_at, updated_at) " +
                "VALUES (?, true, false, true, false, true, 'PLAIN', now(), now())",
            chosen,
        )
        val before = listOf(existing, chosen).associateWith {
            jdbc.queryForMap("SELECT week_on, food_on, weight_on, energy_on, week_chosen, food_chosen, weight_chosen, energy_chosen, defaults_from FROM user_functions WHERE user_id = ?", it)
        }
        assertThat(before.getValue(existing)["defaults_from"]).isEqualTo("EXISTING")

        Flyway.configure().dataSource(dataSource).load().migrate()

        for (id in listOf(existing, chosen)) {
            val row = jdbc.queryForMap("SELECT planning_on, planning_chosen_at, planning_asked_on FROM user_functions WHERE user_id = ?", id)
            assertThat(listOf(row["planning_on"], row["planning_chosen_at"], row["planning_asked_on"])).describedAs("user $id").containsExactly(false, null, null)
            val old = jdbc.queryForMap("SELECT week_on, food_on, weight_on, energy_on, week_chosen, food_chosen, weight_chosen, energy_chosen, defaults_from FROM user_functions WHERE user_id = ?", id)
            assertThat(old).describedAs("older columns of user $id").isEqualTo(before.getValue(id))
        }
    }
}
