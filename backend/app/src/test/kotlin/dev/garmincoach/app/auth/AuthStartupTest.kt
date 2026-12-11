package dev.garmincoach.app.auth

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

/** ADR 0018 section 1: the real application refuses to start with auth on and no usable bootstrap values. */
@ExtendWith(OutputCaptureExtension::class)
class AuthStartupTest {

    /** Every start gets its own empty database in the shared test container, so the user table starts empty. */
    private fun start(vararg extra: String, db: TestDatabase = TestPostgres.newDatabase(), auth: Boolean = true) = SpringApplicationBuilder(GarminCoachApplication::class.java)
        .web(WebApplicationType.NONE)
        // Command-line arguments, not .properties(): those are lowest priority and application.yml would override them.
        .run(
            "--spring.datasource.url=${db.url}",
            "--spring.datasource.username=${db.user}",
            "--spring.datasource.password=${db.secret}",
            "--garmincoach.auth.enabled=$auth",
            "--garmincoach.sync.enabled=false",
            "--garmincoach.sync.run-on-startup=false",
            "--garmincoach.scheduling.enabled=false",
            // Nothing may reach the real Garmin API: a dead loopback port as base URL.
            "--garmincoach.garmin.base-url=http://127.0.0.1:9",
            *extra.map { "--$it" }.toTypedArray(),
        )

    @Test
    fun `auth enabled with an empty user table and a too short password fails startup without echoing the password`(output: CapturedOutput) {
        val shortPassword = "short-LEAK"
        assertThatThrownBy {
            start("garmincoach.auth.username=alex", "garmincoach.auth.password=$shortPassword")
        }.hasStackTraceContaining("OPENCOACH_AUTH_PASSWORD must be at least 12 characters")
        assertThat(output.all).doesNotContain(shortPassword)
    }

    @Test
    fun `auth enabled with an empty user table and no values fails startup with a clear message`(output: CapturedOutput) {
        assertThatThrownBy { start() }.hasStackTraceContaining("OPENCOACH_AUTH_USERNAME")
        assertThat(output.all).contains("OPENCOACH_AUTH_USERNAME")
    }

    @Test
    fun `a valid bootstrap starts, creates the admin once and never logs the password`(output: CapturedOutput) {
        val password = "long enough LEAK password"
        val db = TestPostgres.newDatabase()
        start("garmincoach.auth.username=Boot-Admin", "garmincoach.auth.password=$password", db = db).use { }
        assertThat(output.all).doesNotContain(password)
        // A second start with other values and a populated table ignores them and still starts.
        start("garmincoach.auth.username=someone-else", "garmincoach.auth.password=another long password", db = db).use { }
        assertThat(output.all).doesNotContain("another long password")
    }

    @Test
    fun `an auth-off start creates the placeholder owner, and a later auth-on start claims it with its data`(output: CapturedOutput) {
        val db = TestPostgres.newDatabase()
        start(db = db, auth = false).use { }
        val owner = db.ownerId()
        assertThat(db.owner.queryForList("SELECT username || ':' || password_hash FROM app_user", String::class.java)).containsExactly("owner:!")
        db.owner.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at) VALUES (?, '2026-11-16', '{}', now())", owner)
        val password = "long enough CLAIM password"

        start("garmincoach.auth.username=Boot-Admin", "garmincoach.auth.password=$password", db = db).use { context ->
            context.getBean(AuthService::class.java).login("boot-admin", password, ClientType.APP, null, "10.0.0.1")
        }

        assertThat(db.owner.queryForList("SELECT id || ':' || username || ':' || must_change_password FROM app_user", String::class.java))
            .containsExactly("$owner:boot-admin:false")
        assertThat(db.owner.queryForObject("SELECT user_id FROM daily_summary", Long::class.java)).isEqualTo(owner)
        assertThat(output.all).doesNotContain(password)
    }
}
