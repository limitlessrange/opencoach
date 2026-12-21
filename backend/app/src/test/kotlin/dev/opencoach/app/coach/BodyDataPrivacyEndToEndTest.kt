package dev.opencoach.app.coach

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.testUser
import dev.opencoach.core.coach.port.ModelPurpose
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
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
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/** Saturday 2026-12-05 09:00 UTC. */
private val BODY_NOW: Instant = Instant.parse("2026-12-05T09:00:00Z")

/**
 * ADR 0033 sections 6 (I4) and 7: body data (height, birth year, sex, activity) never leaves the server. The owner has no Garmin key (mode
 * PENDING), a weigh-in of today and body data with values no other number of the scenario has; the target is the BODY one. A recording
 * [dev.opencoach.core.coach.port.LanguageModels] captures every model request of a chat turn (with its tool results), the daily note and a week draft,
 * and the test output is captured: the coach sees the target and `"source":"BODY"`, and no body value and no body field name appears in a
 * request or in a log line, with DEBUG logging on.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.coach.provider=none",
        // As the auth and key tests: nothing may leak even at DEBUG (Spring MVC then logs every request body it read).
        "logging.level.dev.opencoach=DEBUG",
        "logging.level.org.springframework.web=DEBUG",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@Import(PostgresTestContainer::class, BodyDataPrivacyEndToEndTest.TestConfig::class)
class BodyDataPrivacyEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        /** No key: an empty temp directory, so the real key file is never read. */
        @Bean
        @Primary
        fun noKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), Files.createTempDirectory("garmincoach-body-privacy").resolve("no-key"))

        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(BODY_NOW, ZoneOffset.UTC)

        @Bean
        @Primary
        fun recordingModels(mapper: JsonMapper) = RecordingModels(mapper)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: RecordingModels
    @Autowired @Qualifier("coachExecutor") lateinit var coach: ExecutorService

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    @Test
    fun `no body value or body field reaches a model request or a log line, the coach sees only the target and source BODY`(output: CapturedOutput) {
        val owner = testUser()
        val start = output.length
        postgres.owner.update(
            "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, '2026-12-05T07:00:00Z'::timestamptz, '2026-12-05', 80.0, '{}'::jsonb, now())",
            owner.value,
        )
        // The refusals first: their problems and the DEBUG lines of their exceptions carry no value either.
        assertThat(call("PUT", "/api/food/body", """{"heightCm":187,"birthYear":1953,"sex":"FEMALE","activity":"LYING"}""").status).isEqualTo(400)
        assertThat(call("PUT", "/api/food/body", """{"heightCm":187,"birthYear":2015,"sex":"FEMALE","activity":"HEAVY"}""").status).isEqualTo(400)
        val saved =call("PUT", "/api/food/body", """{"heightCm":187,"birthYear":1953,"sex":"FEMALE","activity":"HEAVY"}""")
        assertThat(saved.status).describedAs(saved.contentAsString).isEqualTo(200)
        // W 80, A 73: RMR = 800 + 1168.75 - 365 - 161 = 1442.75; E_b = 1.7 * RMR = 2452.675 -> 2450 (HOLD).
        val food = JsonPath.parse(call("GET", "/api/food").contentAsString)
        assertThat(food.read<Int>("$.target.kcal")).isEqualTo(2450)
        assertThat(food.read<String>("$.target.source")).isEqualTo("BODY")

        val optIn = call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"Fit blijven","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":3,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(optIn.status).describedAs(optIn.contentAsString).isEqualTo(200)
        val chat = call("POST", "/api/coach/messages", """{"text":"Hoeveel mag ik vandaag eten?"}""")
        assertThat(chat.status).describedAs(chat.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/note").contentAsString, "$.status")).isEqualTo("WRITING")
        coach.submit {}.get(60, TimeUnit.SECONDS)
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/note").contentAsString, "$.status")).isEqualTo("READY")
        // I4 names the planner request too: a week draft of next week.
        val draft = call("POST", "/api/week/draft", """{"week":"2026-W50"}""")
        assertThat(draft.status).describedAs(draft.contentAsString).isEqualTo(202)
        coach.submit {}.get(60, TimeUnit.SECONDS)
        assertThat(JsonPath.read<String>(call("GET", "/api/week?week=2026-W50").contentAsString, "$.draft.source")).isEqualTo("MODEL")

        assertThat(models.requests.map { it.first }.toSet()).contains(ModelPurpose.CHAT, ModelPurpose.DAILY_NOTE, ModelPurpose.DRAFT_WEEK)
        // Not vacuous: the context of the chat, the note and the draft carries the BODY target.
        for (purpose in listOf(ModelPurpose.CHAT, ModelPurpose.DAILY_NOTE, ModelPurpose.DRAFT_WEEK)) {
            val request = models.plain[models.requests.indexOfFirst { it.first == purpose }]
            assertThat(request).describedAs("$purpose carries the target and its source").contains("\"targetKcal\":2450", "\"source\":\"BODY\"")
        }
        val numbers = listOf(Regex("\\b187\\b"), Regex("\\b1953\\b"))
        val values = listOf("FEMALE", "HEAVY", "LYING")
        // The model gets no body field at all; a log line may name a refused field (BODY_INVALID's `field`), never a value.
        val fields = listOf("heightCm", "birthYear", "height_cm", "birth_year", "body_profile", "\"sex\"", "\"activity\"")
        val requests = models.requests.withIndex().flatMap { (i, r) -> listOf("request #$i (${r.first}) as JSON" to r.second, "request #$i (${r.first}) as text" to models.plain[i]) }
        // The time and process id that start a log line are no data: a line written at 20:40:03.187 once failed this test (2026-12-15).
        val prefix = Regex("""(?m)^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}\S*\s+[A-Z]+ \d+ ---""")
        val log = output.substring(start)
        assertThat(prefix.containsMatchIn(log)).describedAs("the log lines start as expected").isTrue()
        for ((what, text) in requests + listOf("the log" to prefix.replace(log, ""))) {
            val words = if (what == "the log") values else values + fields
            for (word in words) assertThat(text).describedAs("$what must not contain '$word'").doesNotContain(word)
            for (number in numbers) assertThat(number.find(text)?.value).describedAs("$what must not contain ${number.pattern}").isNull()
        }
    }
}
