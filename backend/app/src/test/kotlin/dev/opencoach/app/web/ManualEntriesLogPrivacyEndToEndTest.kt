package dev.opencoach.app.web

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.LogMessages
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.truncateData
import dev.opencoach.core.coach.ModelRequestForbidden
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Saturday 2026-12-05 09:00 UTC. */
private val LOG_NOW: Instant = Instant.parse("2026-12-05T09:00:00Z")

/**
 * ADR 0033 ruling E28 and section 7: a manual weigh-in's kg and a manual workout's title never reach a log line, an exception message or a problem's
 * `detail`, with DEBUG logging on (Spring MVC then logs every request body it read and every response object it writes). The owner has no key
 * (mode PENDING), so every write is allowed; the refusals are logged too. The body data endpoint has the same test in BodyDataPrivacyEndToEndTest.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.coach.provider=none",
        "logging.level.dev.opencoach=DEBUG",
        "logging.level.org.springframework.web=DEBUG",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@Import(PostgresTestContainer::class, ManualEntriesLogPrivacyEndToEndTest.TestConfig::class)
class ManualEntriesLogPrivacyEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        /** No key: an empty temp directory, so the real key file is never read and the mode is PENDING. */
        @Bean
        @Primary
        fun noKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), Files.createTempDirectory("garmincoach-manual-logs").resolve("no-key"))

        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(LOG_NOW, ZoneOffset.UTC)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    @BeforeEach
    fun empty() {
        postgres.owner.truncateData(listOf("manual_weigh_in", "manual_workout", "weight_entry"), options = "CASCADE")
    }

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun assertAbsent(text: String, what: String, words: List<String>) {
        for (word in words) assertThat(text).describedAs("$what must not contain '$word'").doesNotContain(word)
    }

    @Test
    fun `no kg of a manual weigh-in reaches a log line or a problem, on a save, a refusal, a read and a delete`(output: CapturedOutput) {
        val start = output.length
        val saved = call("PUT", "/api/weight/manual/2026-12-05", """{"kg":87.3}""")
        assertThat(saved.status).describedAs(saved.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<Double>(saved.contentAsString, "$.latestKg")).describedAs("not vacuous: the value was stored and answered").isEqualTo(87.3)
        val refused = listOf(
            call("PUT", "/api/weight/manual/2026-12-05", """{"kg":286.45}"""),
            call("PUT", "/api/weight/manual/2026-10-01", """{"kg":86.9}"""),
            call("PUT", "/api/weight/manual/2026-12-05", """{"kg":"85.7"}"""),
            call("PUT", "/api/weight/manual/2026-12-05", """[84.6]"""),
        )
        assertThat(refused.map { it.status }).containsOnly(400)
        call("GET", "/api/weight")
        assertThat(call("DELETE", "/api/weight/manual/2026-12-05").status).isEqualTo(204)

        val values = ModelRequestForbidden.MANUAL_WEIGHTS // ADR 0048 R4: the words of the shared list
        val log = LogMessages.messages(output.substring(start)) // ADR 0048 R4: the message of each line, not the timestamp
        assertAbsent(log, "the log", values)
        assertThat(log).describedAs("not vacuous: Spring logged the bodies it read and wrote at DEBUG")
            .contains("ManualWeightRequest(***)").contains("WeightResponse(redacted)")
        for (problem in refused) assertAbsent(problem.contentAsString, "a problem", values)
    }

    @Test
    fun `no title of a manual workout reaches a log line or a problem, on a create, an edit, a refusal, the list and a delete`(output: CapturedOutput) {
        val start = output.length
        val created = call("POST", "/api/workouts/manual", """{"date":"2026-12-05","kind":"RUN","title":"Geheime-Duinloop-Q7","minutes":35,"intensity":"NORMAL","distanceKm":5.2}""")
        assertThat(created.status).describedAs(created.contentAsString).isEqualTo(201)
        val id = JsonPath.read<Number>(created.contentAsString, "$.id").toLong()
        assertThat(JsonPath.read<String>(created.contentAsString, "$.title")).describedAs("not vacuous: the title was stored and answered").isEqualTo("Geheime-Duinloop-Q7")
        val edited = call("PUT", "/api/workouts/manual/$id", """{"date":"2026-12-04","kind":"WALK","title":"Verborgen-Bospad-K3","minutes":50,"intensity":"EASY"}""")
        assertThat(edited.status).describedAs(edited.contentAsString).isEqualTo(200)
        val refused = listOf(
            call("POST", "/api/workouts/manual", """{"date":"2026-12-05","kind":"RUN","title":"Te-Lange-Titel-Z9-${"x".repeat(60)}","minutes":35,"intensity":"NORMAL"}"""),
            call("POST", "/api/workouts/manual", """{"date":"2026-12-05","kind":"REST","title":"Rustdag-Titel-M4","minutes":35,"intensity":"NORMAL"}"""),
            call("PUT", "/api/workouts/manual/$id", """{"date":"2026-12-05","kind":"RUN","title":"Nul-Minuten-W2","minutes":0,"intensity":"NORMAL"}"""),
            call("PUT", "/api/workouts/manual/9999", """{"date":"2026-12-05","kind":"RUN","title":"Onbekend-Id-P8","minutes":30,"intensity":"NORMAL"}"""),
            call("POST", "/api/workouts/manual", """["Lijst-Titel-J5"]"""),
        )
        assertThat(refused.map { it.status }).containsExactly(400, 400, 400, 404, 400)
        call("GET", "/api/workouts/manual")
        assertThat(call("DELETE", "/api/workouts/manual/$id").status).isEqualTo(204)

        val titles = ModelRequestForbidden.MANUAL_TITLES
        val log = LogMessages.messages(output.substring(start)) // ADR 0048 R4: the message of each line, not the timestamp
        assertAbsent(log, "the log", titles)
        assertThat(log).describedAs("not vacuous: Spring logged the bodies it read and wrote at DEBUG")
            .contains("ManualWorkoutRequest(***)").contains("ManualWorkoutResponse(redacted)").contains("ManualWorkoutListResponse(redacted)")
        for (problem in refused) assertAbsent(problem.contentAsString, "a problem", titles)
    }
}
