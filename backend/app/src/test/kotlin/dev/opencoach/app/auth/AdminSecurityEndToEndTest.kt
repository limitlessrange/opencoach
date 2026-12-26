package dev.opencoach.app.auth

import dev.opencoach.app.food.AppVersion
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse battery"

/**
 * `GET /api/admin/security` (ADR 0046 sections 1.5 and 5) end to end with auth on, against real Postgres: the checks in
 * the order of the admin endpoints, the exact keys, the backup states around the 48 hour line with a fixed clock, and
 * that no secret or role name is in the body. The login role's states are in `LoginRoleCheckTest`; auth off is in
 * [AdminAuthDisabledTest], the demo in `DemoEndToEndTest`.
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=alex",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class, AdminSecurityEndToEndTest.TestBeans::class)
class AdminSecurityEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun movableClock() = clock
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var service: AuthService

    private val jdbc: JdbcTemplate get() = postgres.owner
    private val json = JsonMapper.builder().build()
    private val passwordHash: String by lazy { service.hash(PASSWORD) }

    @BeforeEach
    fun reset() {
        clock.now = NOW
        jdbc.update("DELETE FROM app_user WHERE username <> 'alex'")
        jdbc.update("DELETE FROM auth_session")
        jdbc.update("DELETE FROM recovery_code")
        jdbc.update("DELETE FROM second_factor")
        jdbc.update("UPDATE app_user SET password_hash = ?, disabled_at = NULL, must_change_password = false WHERE username = 'alex'", passwordHash)
        jdbc.update("DELETE FROM server_setting WHERE key = 'backup.lastEncryptedAt'")
    }

    private fun token(username: String = "alex"): String {
        val result = mvc.post("/api/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            content = """{"username":"$username","password":"$PASSWORD","client":"APP"}"""
            with { it.also { r -> r.remoteAddr = "10.3.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}" } }
        }.andReturn()
        assertThat(result.response.status).describedAs("login $username").isEqualTo(200)
        return json.readTree(result.response.contentAsString).get("token").asString()
    }

    private fun insertUser(username: String, role: Role, disabled: Boolean = false) {
        jdbc.update(
            "INSERT INTO app_user (username, password_hash, role, created_at, disabled_at) VALUES (?, ?, ?, ?, ?)",
            username, passwordHash, role.name, java.sql.Timestamp.from(NOW), if (disabled) java.sql.Timestamp.from(NOW) else null,
        )
    }

    private fun getSecurity(bearer: String?): MvcResult = mvc.get("/api/admin/security") {
        if (bearer != null) header("Authorization", "Bearer $bearer")
    }.andReturn()

    private fun securityJson(bearer: String = token()): JsonNode {
        val result = getSecurity(bearer)
        assertThat(result.response.status).describedAs(result.response.contentAsString).isEqualTo(200)
        return json.readTree(result.response.contentAsString)
    }

    private fun reportBackup(value: String) {
        jdbc.update(
            "INSERT INTO server_setting (key, value, secret, updated_at) VALUES ('backup.lastEncryptedAt', ?, false, now())",
            value,
        )
    }

    private fun MvcResult.expectProblem(status: Int, code: String) {
        assertThat(response.status).describedAs(response.contentAsString).isEqualTo(status)
        assertThat(Regex(""""code":"([A-Z_]+)"""").find(response.contentAsString)?.groupValues?.get(1)).isEqualTo(code)
    }

    @Test
    fun `no session is 401 and a USER is 403 ADMIN_REQUIRED`() {
        insertUser("anna", Role.USER)
        getSecurity(null).expectProblem(401, "UNAUTHENTICATED")
        getSecurity(token("anna")).expectProblem(403, "ADMIN_REQUIRED")
    }

    @Test
    fun `an admin gets exactly the contract's keys, the server's version and the active admins`() {
        insertUser("carl", Role.ADMIN)
        insertUser("bert", Role.ADMIN, disabled = true)
        insertUser("anna", Role.USER)

        val body = securityJson()

        assertThat(body.propertyNames().toList()).containsExactlyInAnyOrder("loginRole", "backup", "secondFactor", "version")
        assertThat(body.get("loginRole").propertyNames().toList()).containsExactly("state")
        assertThat(body.get("backup").propertyNames().toList()).containsExactlyInAnyOrder("state", "lastAt")
        assertThat(body.get("secondFactor").propertyNames().toList()).containsExactlyInAnyOrder("state", "admins", "adminsWithout")
        assertThat(body.get("secondFactor").get("state").asString()).isEqualTo("ACT")
        assertThat(body.get("secondFactor").get("adminsWithout").asInt()).describedAs("alex and carl have none").isEqualTo(2)
        assertThat(body.get("secondFactor").get("admins").asInt()).describedAs("alex and carl; bert is disabled, anna a USER").isEqualTo(2)
        assertThat(body.get("version").asString()).isEqualTo(AppVersion.serverVersion())
        // The tests connect as the database owner, which is exactly what the page warns about.
        assertThat(body.get("loginRole").get("state").asString()).isEqualTo("ACT")
    }

    private fun turnSecondFactorOn(username: String) {
        jdbc.update(
            "INSERT INTO second_factor (user_id, secret_nonce, secret_ciphertext, created_at, confirmed_at) " +
                "SELECT id, decode('000000000000000000000000', 'hex'), decode('00', 'hex'), now(), now() FROM app_user WHERE username = ?",
            username,
        )
    }

    @Test
    fun `the second step is OK when every active admin has it, and ACT with the count of those without as soon as one has not`() {
        insertUser("carl", Role.ADMIN)
        insertUser("bert", Role.ADMIN, disabled = true)
        insertUser("anna", Role.USER)
        val admin = token() // before alex has a second step: the login would ask for the code
        turnSecondFactorOn("alex")
        // carl has none: ACT. bert is disabled and anna is no admin: neither counts.
        val act = securityJson(admin).get("secondFactor")
        assertThat(act.get("state").asString()).isEqualTo("ACT")
        assertThat(act.get("admins").asInt()).isEqualTo(2)
        assertThat(act.get("adminsWithout").asInt()).isEqualTo(1)

        turnSecondFactorOn("carl")
        val ok = securityJson(admin).get("secondFactor")
        assertThat(ok.get("state").asString()).isEqualTo("OK")
        assertThat(ok.get("admins").asInt()).isEqualTo(2)
        assertThat(ok.get("adminsWithout").asInt()).isZero()
    }

    @Test
    fun `a second step that was only started and not confirmed does not count`() {
        val admin = token()
        jdbc.update(
            "INSERT INTO second_factor (user_id, secret_nonce, secret_ciphertext, created_at) " +
                "SELECT id, decode('000000000000000000000000', 'hex'), decode('00', 'hex'), now() FROM app_user WHERE username = 'alex'",
        )
        assertThat(securityJson(admin).get("secondFactor").get("state").asString()).isEqualTo("ACT")
    }

    @Test
    fun `the body holds neither the database password nor the login role's name`() {
        val text = getSecurity(token()).response.contentAsString
        assertThat(text).doesNotContain(postgres.secret).doesNotContain(postgres.user).doesNotContain(passwordHash)
    }

    @Test
    fun `without a reported backup the state is UNKNOWN and lastAt null`() {
        val backup = securityJson().get("backup")
        assertThat(backup.get("state").asString()).isEqualTo("UNKNOWN")
        assertThat(backup.get("lastAt").isNull).isTrue()
    }

    @Test
    fun `a backup exactly 48 hours old is OK and one second older needs action`() {
        reportBackup("2026-03-13T10:00:00Z")
        securityJson().get("backup").let {
            assertThat(it.get("state").asString()).isEqualTo("OK")
            assertThat(it.get("lastAt").asString()).isEqualTo("2026-03-13T10:00:00Z")
        }

        clock.now = NOW.plusSeconds(1)
        securityJson().get("backup").let {
            assertThat(it.get("state").asString()).isEqualTo("ACT")
            assertThat(it.get("lastAt").asString()).isEqualTo("2026-03-13T10:00:00Z")
        }
    }

    @Test
    fun `a backup time exactly 5 minutes ahead is OK and one second more is UNKNOWN with lastAt null`() {
        reportBackup("2026-03-15T10:05:00Z")
        securityJson().get("backup").let {
            assertThat(it.get("state").asString()).isEqualTo("OK")
            assertThat(it.get("lastAt").asString()).isEqualTo("2026-03-15T10:05:00Z")
        }

        jdbc.update("UPDATE server_setting SET value = '2026-03-15T10:05:01Z' WHERE key = 'backup.lastEncryptedAt'")
        securityJson().get("backup").let {
            assertThat(it.get("state").asString()).isEqualTo("UNKNOWN")
            assertThat(it.get("lastAt").isNull).isTrue()
        }
    }

    @Test
    fun `a backup time that cannot be read is UNKNOWN, the page still answers 200 and the loginRole is there`() {
        val bearer = token()
        jdbc.execute("ALTER TABLE server_setting RENAME TO server_setting_away")
        try {
            val result = getSecurity(bearer)
            assertThat(result.response.status).describedAs(result.response.contentAsString).isEqualTo(200)
            val body = json.readTree(result.response.contentAsString)
            assertThat(body.get("backup").get("state").asString()).isEqualTo("UNKNOWN")
            assertThat(body.get("backup").get("lastAt").isNull).isTrue()
            assertThat(body.get("loginRole").get("state").asString()).isEqualTo("ACT")
        } finally {
            jdbc.execute("ALTER TABLE server_setting_away RENAME TO server_setting")
        }
    }

    @Test
    fun `a value that is not an instant is UNKNOWN with lastAt null`() {
        reportBackup("yesterday evening")
        securityJson().get("backup").let {
            assertThat(it.get("state").asString()).isEqualTo("UNKNOWN")
            assertThat(it.get("lastAt").isNull).isTrue()
        }
    }

    companion object {
        private val NOW: Instant = Instant.parse("2026-03-15T10:00:00Z")
        private val ips = AtomicInteger()
        private val clock = MutableClock(NOW)
    }
}
