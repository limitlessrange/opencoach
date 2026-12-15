package dev.garmincoach.app.demo

import dev.garmincoach.app.GarminCoachApplication
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension

private const val DEMO_PASSWORD = "a long public password"

/** ADR 0044 section 5.1: the real application with `garmincoach.demo.enabled` (D2 guard, D5a wipe), against real Postgres. */
@ExtendWith(OutputCaptureExtension::class)
class DemoStartupTest {

    private fun start(
        db: TestDatabase = TestPostgres.newDatabase(),
        demo: Any = true,
        auth: Boolean = true,
        password: String? = DEMO_PASSWORD,
        provider: String = "fake",
        baseUrl: String = "http://127.0.0.1:9",
        extra: Array<String> = emptyArray(),
    ) = SpringApplicationBuilder(GarminCoachApplication::class.java)
        .web(WebApplicationType.NONE)
        .run(
            "--spring.datasource.url=${db.url}",
            "--spring.datasource.username=${db.user}",
            "--spring.datasource.password=${db.secret}",
            "--garmincoach.demo.enabled=$demo",
            "--garmincoach.auth.enabled=$auth",
            "--garmincoach.auth.username=demo",
            *(if (password == null) emptyArray() else arrayOf("--garmincoach.auth.password=$password")),
            "--garmincoach.coach.provider=$provider",
            "--garmincoach.sync.enabled=false",
            "--garmincoach.sync.run-on-startup=false",
            "--garmincoach.scheduling.enabled=false",
            "--garmincoach.garmin.base-url=$baseUrl",
            *extra.map { "--$it" }.toTypedArray(),
        )

    @Test
    fun `demo mode without authentication fails start with its fixed message`() {
        assertThatThrownBy { start(auth = false) }.hasStackTraceContaining("Demo mode needs OPENCOACH_AUTH_ENABLED=true")
    }

    @Test
    fun `demo mode without a valid bootstrap password fails start without echoing the password`(output: CapturedOutput) {
        assertThatThrownBy { start(password = "short-LEAK") }.hasStackTraceContaining("Demo mode needs a valid OPENCOACH_AUTH_USERNAME")
        assertThatThrownBy { start(password = null) }.hasStackTraceContaining("Demo mode needs a valid OPENCOACH_AUTH_USERNAME")
        assertThat(output.all).doesNotContain("short-LEAK")
    }

    @Test
    fun `demo mode with a model other than the fake fails start`() {
        assertThatThrownBy { start(provider = "none") }.hasStackTraceContaining("Demo mode needs OPENCOACH_COACH_PROVIDER=fake")
    }

    @Test
    fun `demo mode with a GitHub feedback token fails start without echoing it`(output: CapturedOutput) {
        assertThatThrownBy { start(extra = arrayOf("garmincoach.feedback.github-token=ghp-LEAK")) }
            .hasStackTraceContaining("Demo mode needs OPENCOACH_FEEDBACK_GITHUB_TOKEN to be unset")
        assertThat(output.all).doesNotContain("ghp-LEAK")
    }

    @Test
    fun `demo mode pointed at Garmin fails start, and nothing was wiped`() {
        val db = TestPostgres.newDatabase()
        start(db = db, demo = false).use { }
        val before = db.owner.queryForObject("SELECT count(*) FROM app_user", Long::class.java)
        assertThatThrownBy { start(db = db, baseUrl = "https://personal.connectapi.garmin.com") }
            .hasStackTraceContaining("Demo mode needs OPENCOACH_GARMIN_BASEURL to point at the stub")
        assertThat(db.owner.queryForObject("SELECT count(*) FROM app_user", Long::class.java)).isEqualTo(before).isEqualTo(1L)
    }

    @Test
    fun `a valid demo configuration starts, warns once about the wipe and never logs the password`(output: CapturedOutput) {
        start().use { }
        assertThat(output.all.split("Demo mode: the database was wiped and is built again (ADR 0044 §5.1)").size - 1).isEqualTo(1)
        assertThat(output.all).doesNotContain(DEMO_PASSWORD)
    }

    @Test
    fun `D15 with the flag spelled 1 the guard still refuses a bad configuration and nothing is wiped`() {
        val db = TestPostgres.newDatabase()
        start(db = db, demo = false).use { }
        assertThatThrownBy { start(db = db, demo = 1, provider = "none") }.hasStackTraceContaining("Demo mode needs OPENCOACH_COACH_PROVIDER=fake")
        assertThat(db.owner.queryForObject("SELECT count(*) FROM app_user", Long::class.java)).isEqualTo(1L)
    }

    @Test
    fun `D15 with the flag spelled 1 a second start wipes`() {
        val db = TestPostgres.newDatabase()
        start(db = db, demo = 1).use { }
        db.owner.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at) VALUES (?, '2026-11-16', '{}', now())", db.ownerId())

        start(db = db, demo = 1).use { }

        assertThat(db.owner.queryForObject("SELECT count(*) FROM daily_summary", Long::class.java)).isZero()
    }

    @Test
    fun `a second demo start wipes what the first one wrote, creates the demo user again and keeps the Flyway history complete`() {
        val db = TestPostgres.newDatabase()
        start(db = db).use { }
        val demoId = db.ownerId()
        db.owner.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at) VALUES (?, '2026-11-16', '{}', now())", demoId)
        val migrations = db.owner.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success", Long::class.java)

        start(db = db).use { }

        assertThat(db.owner.queryForObject("SELECT count(*) FROM daily_summary", Long::class.java)).isZero()
        assertThat(db.owner.queryForList("SELECT username FROM app_user", String::class.java)).containsExactly("demo")
        assertThat(db.owner.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success", Long::class.java)).isEqualTo(migrations)
        assertThat(db.owner.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE NOT success", Long::class.java)).isZero()
        assertThat(migrations).isGreaterThan(40)
    }

    @Test
    fun `without demo mode a second start keeps what the first one wrote`() {
        val db = TestPostgres.newDatabase()
        start(db = db, demo = false).use { }
        db.owner.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at) VALUES (?, '2026-11-16', '{}', now())", db.ownerId())

        start(db = db, demo = false).use { }

        assertThat(db.owner.queryForObject("SELECT count(*) FROM daily_summary", Long::class.java)).isEqualTo(1L)
    }
}
