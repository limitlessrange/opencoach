package dev.garmincoach.app.auth

import dev.garmincoach.app.support.PostgresTestContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get

/**
 * `GARMINCOACH_AUTH_ENABLED=1` (or yes/on) binds to true. Auth must not fail open because some other parsing of the
 * property only accepts the literal `true`: enforcement, bootstrap and /session all follow [AuthProperties.enabled].
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=1",
        "garmincoach.auth.username=alex",
        "garmincoach.auth.password=correct horse battery",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class)
class AuthEnabledValueTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var jdbc: JdbcTemplate

    @Test
    fun `enabled=1 enforces login on the api and creates the admin`() {
        assertThat(mvc.get("/api/home").andReturn().response.status).isEqualTo(401)
        assertThat(mvc.get("/api/auth/session").andReturn().response.contentAsString).contains(""""authEnabled":true""")
        // Only the admin rows: this context (and its database) is shared with every test class of the same properties,
        // e.g. UserScopeFilterEnabledValueTest, which adds a USER. The bootstrap admin is the owner and the only admin.
        assertThat(jdbc.queryForList("SELECT username, role FROM app_user WHERE role = 'ADMIN'"))
            .containsExactly(mapOf("username" to "alex", "role" to "ADMIN"))
        assertThat(jdbc.queryForObject("SELECT username FROM app_user ORDER BY id LIMIT 1", String::class.java)).isEqualTo("alex")
    }
}
