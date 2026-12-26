package dev.opencoach.app.web

import dev.opencoach.app.auth.AuthBootstrap
import dev.opencoach.app.auth.Role
import dev.opencoach.app.auth.UserAdminService
import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.ONBOARDING_TABLES
import dev.opencoach.app.support.ROUTE_TABLES
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.truncateData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import

private val ROWS_SQL = "SELECT u.id, o.step, o.completed_via, (o.completed_at IS NOT NULL) AS done, f.week_on, f.food_on, f.weight_on, f.defaults_from " +
    "FROM app_user u JOIN user_onboarding o ON o.user_id = u.id JOIN user_functions f ON f.user_id = u.id"

/** ADR 0033 section 2.1 with auth off: the placeholder owner of an empty database gets a completed EXISTING row and everything on at startup. */
@SpringBootTest(properties = ["garmincoach.sync.run-on-startup=false", "garmincoach.scheduling.enabled=false"])
@NoOwnerScope
@Import(PostgresTestContainer::class)
class BootstrapOnboardingRowsAuthOffTest @Autowired constructor(private val db: TestDatabase, private val bootstrap: AuthBootstrap) {
    @Test
    fun `the placeholder owner never sees the flow and has every function on`() {
        // Other tests restore these rows through the test helper, so the rows alone prove nothing: delete them and run the startup step again.
        db.owner.execute("DELETE FROM user_onboarding")
        db.owner.execute("DELETE FROM user_functions")
        assertThat(db.owner.queryForList(ROWS_SQL)).isEmpty()

        bootstrap.afterSingletonsInstantiated()

        val rows = db.owner.queryForList(ROWS_SQL)

        assertThat(rows).hasSize(1)
        val row = rows.single()
        assertThat(row["step"]).isEqualTo("COACH")
        assertThat(row["completed_via"]).isEqualTo("EXISTING")
        assertThat(row["done"]).isEqualTo(true)
        assertThat(listOf(row["week_on"], row["food_on"], row["weight_on"], row["defaults_from"])).containsExactly(true, true, true, "EXISTING")
    }

    /**
     * Test-order independence: a class that empties every data table must not leave the next class in the same cached context with the E17 no-row
     * defaults. The plain TRUNCATE below is what the tests did before; [truncateData] puts the owner back as the bootstrap made them.
     */
    @Test
    fun `truncating every data table through the test helper leaves the owner as the bootstrap made them`() {
        val bootstrapped = db.owner.queryForList(ROWS_SQL)

        db.owner.execute("TRUNCATE ${ALL_DATA_TABLES.joinToString()} RESTART IDENTITY CASCADE")
        assertThat(db.owner.queryForList(ROWS_SQL)).describedAs("a plain TRUNCATE removes the owner's rows").isEmpty()

        db.owner.truncateData(ALL_DATA_TABLES)

        assertThat(db.owner.queryForList(ROWS_SQL)).isEqualTo(bootstrapped)
        for (table in ALL_DATA_TABLES - (ONBOARDING_TABLES + ROUTE_TABLES).toSet()) {
            assertThat(db.owner.queryForObject("SELECT count(*) FROM $table", Long::class.java)).describedAs("$table is empty").isZero()
        }
        // The helper also gives the owner the `route_settings` row V65 gave an existing person (routes on): nothing else is in that table.
        assertThat(db.owner.queryForList("SELECT routes FROM route_settings").map { it["routes"] }).containsExactly(true)
    }
}

/** ADR 0033 section 2.1 with auth on: the environment admin created on an empty table gets the same rows. */
@SpringBootTest(
    properties = [
        "garmincoach.sync.run-on-startup=false", "garmincoach.scheduling.enabled=false",
        "garmincoach.auth.enabled=true", "garmincoach.auth.username=boot-admin", "garmincoach.auth.password=correct horse battery",
    ],
)
@NoOwnerScope
@Import(PostgresTestContainer::class)
class BootstrapOnboardingRowsAuthOnTest @Autowired constructor(
    private val db: TestDatabase,
    private val admin: UserAdminService,
    private val bootstrap: AuthBootstrap,
) {
    @Test
    fun `the environment admin never sees the flow and has every function on`() {
        // Remove the admin (their rows go with them) so that the startup step creates the admin from the environment again.
        db.owner.execute("DELETE FROM app_user")
        assertThat(db.owner.queryForList(ROWS_SQL)).isEmpty()

        bootstrap.afterSingletonsInstantiated()

        val rows = db.owner.queryForList("$ROWS_SQL WHERE u.username = 'boot-admin'")

        assertThat(rows).hasSize(1)
        val row = rows.single()
        assertThat(row["completed_via"]).isEqualTo("EXISTING")
        assertThat(listOf(row["week_on"], row["food_on"], row["weight_on"], row["defaults_from"])).containsExactly(true, true, true, "EXISTING")
    }

    @Test
    fun `a user the admin creates later has no rows, so the flow shows at their first login`() {
        admin.create("invited", "another long password", Role.USER)

        assertThat(db.owner.queryForObject("SELECT count(*) FROM user_onboarding o JOIN app_user u ON u.id = o.user_id WHERE u.username = 'invited'", Int::class.java)).isZero()
    }
}
