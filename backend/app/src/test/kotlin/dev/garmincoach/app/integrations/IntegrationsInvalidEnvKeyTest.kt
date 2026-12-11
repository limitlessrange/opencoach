package dev.garmincoach.app.integrations

import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders

/** ADR 0021 R22: a set but malformed `GARMINCOACH_SECRETS_KEY` fails closed (no fallback file, no second key). */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.secrets.key=this is not a key",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class IntegrationsInvalidEnvKeyTest {
    @Autowired lateinit var mvc: MockMvc

    @Test
    fun `the overview says INVALID_ENV_KEY and writes answer 503 SECRETS_KEY_MISSING`() {
        val overview = mvc.perform(MockMvcRequestBuilders.get("/api/integrations")).andReturn().response
        assertThat(JsonPath.read<Boolean>(overview.contentAsString, "$.secretsReady")).isFalse()
        assertThat(JsonPath.read<String>(overview.contentAsString, "$.secretsReason")).isEqualTo("INVALID_ENV_KEY")

        val feed = mvc.perform(
            MockMvcRequestBuilders.post("/api/integrations/calendar/feeds").header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("""{"label":"Werk","url":"https://calendar.example/a.ics"}"""),
        ).andReturn().response
        assertThat(feed.status).isEqualTo(503)
        assertThat(JsonPath.read<String>(feed.contentAsString, "$.code")).isEqualTo("SECRETS_KEY_MISSING")
    }
}
