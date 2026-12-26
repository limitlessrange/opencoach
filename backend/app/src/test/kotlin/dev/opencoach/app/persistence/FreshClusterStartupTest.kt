package dev.opencoach.app.persistence

import dev.opencoach.app.OpenCoachApplication
import dev.opencoach.app.scope.ScopedDataSource
import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource

/**
 * ADR 0019 U3: on a server the role `garmincoach_app` does not exist before V13, and the app must still migrate and
 * start (V13 creates the role as the owner; the pool switches to it only after Flyway). Roles are cluster-wide and the
 * test container holds many databases, so the existing role is parked under another name for this test and put back
 * afterwards; the role this start creates is dropped again.
 */
class FreshClusterStartupTest {

    private fun roleExists(jdbc: JdbcTemplate, name: String) =
        jdbc.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname = ?", Long::class.java, name) == 1L

    @Test
    fun `a database in a cluster without the app role migrates, creates the role and starts as that role`() {
        val db = TestPostgres.newDatabase()
        val admin = JdbcTemplate(DriverManagerDataSource(db.url, db.user, db.secret))
        val parked = roleExists(admin, ScopedDataSource.APP_ROLE)
        if (parked) admin.execute("ALTER ROLE ${ScopedDataSource.APP_ROLE} RENAME TO garmincoach_app_parked")
        try {
            assertThat(roleExists(admin, ScopedDataSource.APP_ROLE)).isFalse()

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
                ).use { context ->
                    val app = context.getBean(JdbcTemplate::class.java)
                    assertThat(app.queryForObject("SELECT current_user", String::class.java)).isEqualTo(ScopedDataSource.APP_ROLE)
                    // The startup ran as the owner where it had to: the placeholder owner exists (auth is off).
                    assertThat(app.queryForList("SELECT username FROM app_user", String::class.java)).containsExactly("owner")
                }

            assertThat(roleExists(admin, ScopedDataSource.APP_ROLE)).isTrue()
        } finally {
            if (roleExists(admin, ScopedDataSource.APP_ROLE)) {
                // Only this database holds privileges of the role created here.
                admin.execute("DROP OWNED BY ${ScopedDataSource.APP_ROLE}")
                admin.execute("DROP ROLE ${ScopedDataSource.APP_ROLE}")
            }
            if (parked) admin.execute("ALTER ROLE garmincoach_app_parked RENAME TO ${ScopedDataSource.APP_ROLE}")
        }
    }
}
