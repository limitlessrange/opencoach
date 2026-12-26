package dev.opencoach.app.persistence

import dev.opencoach.app.OpenCoachApplication
import dev.opencoach.app.main
import dev.opencoach.app.scope.ScopedDataSource
import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.jdbc.core.JdbcTemplate

private const val LOGIN = "gc_login_setup_step"

/**
 * ADR 0046 §1.4: the two steps of the image's `start.sh` against a real database. The first has the owner's password and only
 * sets up the database; the application after it starts without that password.
 */
@ExtendWith(OutputCaptureExtension::class)
class DatabaseSetupTest {
    private val db = TestPostgres.newDatabase()

    @AfterEach
    fun dropLoginRole() {
        if (db.owner.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname = ?", Long::class.java, LOGIN) == 1L) {
            db.owner.execute("DROP OWNED BY $LOGIN")
            db.owner.execute("DROP ROLE $LOGIN")
        }
    }

    private fun login(password: String) = arrayOf("--garmincoach.db.app.username=$LOGIN", "--garmincoach.db.app.password=$password")

    /** Through `main`, as `java -jar application.jar migrate`. */
    private fun setUp(password: String, vararg extra: String) = main(
        arrayOf(
            "migrate",
            "--spring.datasource.url=${db.url}",
            "--spring.datasource.username=${db.user}",
            "--spring.datasource.password=${db.secret}",
            *login(password),
            *extra,
        ),
    )

    /** As `start.sh` starts the server: no owner, no Flyway. */
    private fun startServer(password: String) = SpringApplicationBuilder(OpenCoachApplication::class.java)
        .web(WebApplicationType.NONE)
        .run(
            "--spring.datasource.url=${db.url}",
            "--spring.datasource.password=not-the-owners",
            "--spring.flyway.enabled=false",
            *login(password),
            "--garmincoach.sync.enabled=false",
            "--garmincoach.sync.run-on-startup=false",
            "--garmincoach.scheduling.enabled=false",
            "--garmincoach.garmin.base-url=http://127.0.0.1:9",
        )

    private fun tables() = db.owner.queryForObject("SELECT count(*) FROM pg_tables WHERE schemaname = 'public'", Long::class.java)

    @Test
    fun `the step migrates and starts nothing else, and the server then runs without the owner's password`(output: CapturedOutput) {
        setUp("first-Secret")
        assertThat(tables()).isGreaterThan(10)
        assertThat(db.owner.queryForObject("SELECT count(*) FROM app_user", Long::class.java)).describedAs("the application did not start").isZero()

        startServer("first-Secret").use { context ->
            assertThat(context.getBean(JdbcTemplate::class.java).queryForMap("SELECT session_user AS login, current_user AS role"))
                .isEqualTo(mapOf("login" to LOGIN, "role" to ScopedDataSource.APP_ROLE))
            assertThat(db.owner.queryForObject("SELECT count(*) FROM app_user", Long::class.java)).isEqualTo(1)
        }

        // The next start has another password (start.sh makes a new one every time).
        setUp("second-Secret")
        startServer("second-Secret").use { context ->
            assertThat(context.getBean(JdbcTemplate::class.java).queryForObject("SELECT session_user", String::class.java)).isEqualTo(LOGIN)
        }
        assertThat(output.all).doesNotContain("first-Secret").doesNotContain("second-Secret").doesNotContain("is not set: the app connects as")
    }

    @Test
    fun `the demo server is wiped in this step, and a wrong demo configuration stops it before anything is gone`() {
        setUp("demo-Secret")
        db.owner.update("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('anna', '!', 'USER', now())")
        val demo = arrayOf(
            "--garmincoach.demo.enabled=true",
            "--garmincoach.auth.enabled=true",
            "--garmincoach.auth.username=demo",
            "--garmincoach.auth.password=a long public password",
            "--garmincoach.garmin.base-url=http://127.0.0.1:9",
        )

        assertThatThrownBy { setUp("demo-Secret", *demo) }.hasStackTraceContaining("Demo mode needs OPENCOACH_COACH_PROVIDER=fake")
        assertThat(db.owner.queryForObject("SELECT count(*) FROM app_user", Long::class.java)).isEqualTo(1)

        setUp("demo-Secret", *demo, "--garmincoach.coach.provider=fake")
        assertThat(db.owner.queryForObject("SELECT count(*) FROM app_user", Long::class.java)).isZero()
    }
}
