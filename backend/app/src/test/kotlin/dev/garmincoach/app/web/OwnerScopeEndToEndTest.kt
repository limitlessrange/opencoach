package dev.garmincoach.app.web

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
import java.time.LocalDate

/**
 * ADR 0019 U1 with auth off (the default, the stub stack, local runs): the startup creates the placeholder owner, and
 * every request acts as that owner, so it sees the owner's rows and no other user's.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class)
class OwnerScopeEndToEndTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    @Test
    fun `with auth off the startup creates the placeholder owner and every request sees the owner's rows only`() {
        assertThat(postgres.owner.queryForList("SELECT username || ':' || password_hash || ':' || role FROM app_user", String::class.java))
            .containsExactly("owner:!:ADMIN")
        val owner = postgres.ownerId()
        val other = checkNotNull(
            postgres.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('other', 'h', 'USER', now()) RETURNING id",
                Long::class.java,
            ),
        )
        val day = LocalDate.parse("2026-11-16")
        for ((user, steps) in listOf(owner to 1111, other to 2222)) {
            postgres.owner.update(
                "INSERT INTO daily_summary (user_id, calendar_date, steps, raw, synced_at) VALUES (?, ?, ?, '{}', now())",
                user, day, steps,
            )
        }

        val body = mvc.get("/api/days").andExpect { status { isOk() } }.andReturn().response.contentAsString

        assertThat(JsonMapper.builder().build().readTree(body).let { days -> (0 until days.size()).map { days.get(it).get("steps").asInt() } }).containsExactly(1111)
    }
}
