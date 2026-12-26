package dev.opencoach.app.demo

import dev.opencoach.app.OpenCoachApplication
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder

/**
 * ADR 0046 section 2.3: routes are opt in, so a person without a `route_settings` row has none. Two stacks cannot opt in and begin with routes on:
 * the demo (one shared user, the PUT is refused, the database is built again every night) and the synthetic stub stack (`bootstrap-user-on`). These
 * start the real application on an empty database WITHOUT the test extension that gives the owner a row, and read what the start made.
 */
class RoutesBootstrapStartupTest {

    private fun start(db: TestDatabase, vararg extra: String) {
        SpringApplicationBuilder(OpenCoachApplication::class.java)
            .web(WebApplicationType.NONE)
            .run(
                "--spring.datasource.url=${db.url}",
                "--spring.datasource.username=${db.user}",
                "--spring.datasource.password=${db.secret}",
                "--garmincoach.sync.enabled=false",
                "--garmincoach.sync.run-on-startup=false",
                "--garmincoach.scheduling.enabled=false",
                "--garmincoach.garmin.base-url=http://127.0.0.1:9",
                *extra,
            ).close()
    }

    private fun rows(db: TestDatabase): List<Map<String, Any?>> = db.owner.queryForList("SELECT user_id, routes FROM route_settings")

    @Test
    fun `demo mode starts its user with routes on`() {
        val db = TestPostgres.newDatabase()

        start(
            db, "--garmincoach.demo.enabled=true", "--garmincoach.auth.enabled=true", "--garmincoach.auth.username=demo",
            "--garmincoach.auth.password=a long public password", "--garmincoach.coach.provider=fake",
        )

        assertThat(rows(db).map { it["routes"] }).containsExactly(true)
        assertThat(db.owner.queryForObject("SELECT count(*) FROM app_user", Int::class.java)).isEqualTo(1)
    }

    @Test
    fun `the stub setting starts the placeholder owner with routes on`() {
        val db = TestPostgres.newDatabase()

        start(db, "--garmincoach.routes.bootstrap-user-on=true")

        assertThat(rows(db).map { it["routes"] }).containsExactly(true)
    }

    @Test
    fun `a start without either leaves the first user with no row, which is routes off, and a choice made is kept at the next start`() {
        val db = TestPostgres.newDatabase()

        start(db)

        assertThat(rows(db)).isEmpty()

        // The stub stack restarts with a person who turned routes off in between: the start does not turn them on again.
        start(db, "--garmincoach.routes.bootstrap-user-on=true")
        assertThat(rows(db).map { it["routes"] }).containsExactly(true)
        db.owner.update("UPDATE route_settings SET routes = false")
        start(db, "--garmincoach.routes.bootstrap-user-on=true")
        assertThat(rows(db).map { it["routes"] }).containsExactly(false)
    }
}
