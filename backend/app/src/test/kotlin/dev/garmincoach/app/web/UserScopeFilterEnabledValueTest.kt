package dev.garmincoach.app.web

import dev.garmincoach.app.auth.AuthRepository
import dev.garmincoach.app.auth.AuthService
import dev.garmincoach.app.auth.ClientType
import dev.garmincoach.app.auth.Role
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.LocalDate

private const val PASSWORD = "correct horse battery"

/**
 * ADR 0019 U2/U14: the user-scope filter is a security control. It is always registered and follows the typed
 * [dev.garmincoach.app.auth.AuthProperties.enabled], so `enabled=1` scopes every request to its session's user. A
 * filter that parsed the property itself (only the literal `true`) would scope everyone as the owner instead.
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=1",
        "garmincoach.auth.username=alex",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class)
class UserScopeFilterEnabledValueTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var service: AuthService
    @Autowired lateinit var users: AuthRepository
    @Autowired lateinit var postgres: TestDatabase

    private val day = LocalDate.parse("2026-11-16")

    private fun seed(user: Long, date: LocalDate, steps: Int) = postgres.owner.update(
        "INSERT INTO daily_summary (user_id, calendar_date, steps, raw, synced_at) VALUES (?, ?, ?, '{}', now())",
        user, date, steps,
    )

    private fun stepsSeenWith(token: String): List<Int> {
        val body = mvc.get("/api/days") { header("Authorization", "Bearer $token") }
            .andExpect { status { isOk() } }.andReturn().response.contentAsString
        return JsonMapper.builder().build().readTree(body).let { days -> (0 until days.size()).map { days.get(it).get("steps").asInt() } }.sorted()
    }

    @Test
    fun `with enabled=1 each request sees exactly its own session user's rows, never the owner's`() {
        val owner = postgres.ownerId()
        assertThat(users.findOwner()?.username).isEqualTo("alex")
        val other = users.createUser("other", service.hash(PASSWORD), Role.USER, Instant.parse("2026-11-16T08:00:00Z"))
        seed(owner, day, 1111)
        seed(other, day, 2222)
        seed(other, day.plusDays(1), 2223)

        val ownerToken = service.login("alex", PASSWORD, ClientType.APP, null, "10.0.0.1").token
        val otherToken = service.login("other", PASSWORD, ClientType.APP, null, "10.0.0.2").token

        assertThat(stepsSeenWith(otherToken)).containsExactly(2222, 2223)
        assertThat(stepsSeenWith(ownerToken)).containsExactly(1111)
        assertThat(mvc.get("/api/days").andReturn().response.status).isEqualTo(401)
    }
}
