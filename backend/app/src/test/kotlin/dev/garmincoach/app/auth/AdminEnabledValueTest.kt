package dev.garmincoach.app.auth

import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.get
import java.time.Instant

private const val PASSWORD = "correct horse battery"

/**
 * ADR 0019 U14: the admin check and the password-change gate are security controls. Both are always registered and
 * follow the typed [AuthProperties.enabled], so `enabled=1` (a non-canonical true) turns them on: an admin is served,
 * a USER is refused, and a user who must change the password is held. A check that parsed the property itself (only
 * the literal `true`) would answer 404 AUTH_DISABLED to the admin and let the held user through.
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=1",
        "garmincoach.auth.username=alex",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        // A marker property no code reads: it gives this class its own Spring context and so its own database (the
        // context cache keys on the properties). Without it, it would share one with AuthEnabledValueTest and
        // UserScopeFilterEnabledValueTest, which have the same settings and create or count users.
        "test.context.marker=admin-enabled-value",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class)
class AdminEnabledValueTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var service: AuthService
    @Autowired lateinit var users: AuthRepository
    @Autowired lateinit var postgres: TestDatabase

    private fun get(path: String, token: String): MvcResult = mvc.get(path) { header("Authorization", "Bearer $token") }.andReturn()

    private fun MvcResult.code(): String? = Regex(""""code":"([A-Z_]+)"""").find(response.contentAsString)?.groupValues?.get(1)

    @Test
    fun `with enabled=1 the admin check serves an admin and refuses a USER, and the gate holds a user who must change the password`() {
        val at = Instant.parse("2026-11-16T08:00:00Z")
        users.createUser("plain", service.hash(PASSWORD), Role.USER, at)
        val held = users.createUser("held", service.hash(PASSWORD), Role.ADMIN, at)
        postgres.owner.update("UPDATE app_user SET must_change_password = true WHERE id = ?", held)

        val admin = service.login("alex", PASSWORD, ClientType.APP, null, "10.0.0.1").token
        val plain = service.login("plain", PASSWORD, ClientType.APP, null, "10.0.0.2").token
        val heldToken = service.login("held", PASSWORD, ClientType.APP, null, "10.0.0.3").token

        val list = get("/api/admin/users", admin)
        assertThat(list.response.status).isEqualTo(200)
        assertThat(list.response.contentAsString).contains(""""username":"plain"""")

        val refused = get("/api/admin/users", plain)
        assertThat(refused.response.status).isEqualTo(403)
        assertThat(refused.code()).isEqualTo("ADMIN_REQUIRED")

        val gated = get("/api/home", heldToken)
        assertThat(gated.response.status).isEqualTo(403)
        assertThat(gated.code()).isEqualTo("PASSWORD_CHANGE_REQUIRED")
        assertThat(get("/api/home", plain).response.status).isEqualTo(200)
        assertThat(get("/api/auth/session", heldToken).response.contentAsString).contains(""""mustChangePassword":true""")
    }
}
