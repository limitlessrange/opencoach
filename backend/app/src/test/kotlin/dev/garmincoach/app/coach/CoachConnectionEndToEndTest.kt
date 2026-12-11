package dev.garmincoach.app.coach

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.absent
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.integrations.IntegrationsTestClock
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.CLOSED_LOOPBACK_URL
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders

private const val KEY = "MODEL-KEY-SECRET-3b9d51"
private const val KEY_2 = "MODEL-KEY-SECOND-77aa02"

private val modelServer: WireMockServer by lazy { loopbackWireMock() }

/** Another host (another port): where a hijacked PUT would like the stored key to go. */
private val otherServer: WireMockServer by lazy { loopbackWireMock() }

/**
 * ADR 0021 R15.3, R16.1, R16.3: `GET/PUT/DELETE /api/coach/connection` end to end. The user's own key is validated with
 * `GET {baseUrl}models`, stored sealed, never returned, never logged; `null` keeps it; every status code of the contract;
 * and once linked the chat and the coach status use that connection (and only that one).
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.integrations.fetch-timeout=1s",
        "logging.level.dev.garmincoach=DEBUG",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class CoachConnectionEndToEndTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    private val bodies = mutableListOf<String>()

    @BeforeEach
    fun reset() {
        modelServer.resetAll()
        otherServer.resetAll()
        bodies.clear()
        listOf("coach_message", "coach_proposal", "planned_workout", "week_plan", "coach_profile", "coach_connection", "integration_secret").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response.also { bodies += it.contentAsString }
    }

    private val base get() = "${modelServer.loopbackUrl}/v1/"

    private fun stubModels(status: Int = 200) {
        modelServer.stubFor(get(urlPathEqualTo("/v1/models")).willReturn(aResponse().withStatus(status).withBody("""{"data":[{"id":"m"}]}""")))
    }

    private fun put(
        key: String? = KEY, url: String = base, model: String? = "gemini-test", name: String? = "Google Gemini", structured: Boolean = true, provider: String = "openai-compatible",
        fallback: String? = null,
    ) = call(
        "PUT", "/api/coach/connection",
        """{"provider":"$provider","baseUrl":${str(url)},"model":${str(model)},"providerName":${str(name)},"apiKey":${str(key)},"structuredOutput":$structured,"fallbackModel":${str(fallback)}}""",
    )

    private val enableCoach = """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}"""

    private fun chatStub(model: String, response: com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder) {
        modelServer.stubFor(
            post(urlPathEqualTo("/v1/chat/completions"))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath("$.model", equalTo(model))).willReturn(response),
        )
    }

    private fun chatCalls(model: String) = modelServer.findAll(
        postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath("$.model", equalTo(model))),
    ).size

    private fun str(s: String?) = if (s == null) "null" else "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun code(r: MockHttpServletResponse): String = JsonPath.read(r.contentAsString, "$.code")

    private fun count(table: String, where: String = "true") = postgres.owner.queryForObject("SELECT count(*) FROM $table WHERE $where", Int::class.java) ?: 0

    // ------------------------------------------------------------------------------------------------ reading

    @Test
    fun `unlinked, the connection is provider none with structuredOutput false and nothing else`() {
        val json = JsonPath.parse(call("GET", "/api/coach/connection").contentAsString)

        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("provider", "baseUrl", "model", "fallbackModel", "providerName", "apiKeySet", "structuredOutput", "managedBy", "lastCheck")
        assertThat(json.read<String>("$.provider")).isEqualTo("none")
        assertThat(json.read<Boolean>("$.apiKeySet")).isFalse()
        assertThat(json.read<Boolean>("$.structuredOutput")).isFalse()
        assertThat(json.read<Any?>("$.baseUrl")).isNull()
        assertThat(json.read<Any?>("$.model")).isNull()
        assertThat(json.read<Any?>("$.providerName")).isNull()
        assertThat(json.read<Any?>("$.managedBy")).isNull()
        assertThat(json.read<Any?>("$.lastCheck")).isNull()
    }

    // ------------------------------------------------------------------------------------------------ linking

    @Test
    fun `a good PUT checks the models with the Bearer key, stores the key sealed, and answers without it`(output: CapturedOutput) {
        stubModels()

        val r = put()

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        modelServer.verify(getRequestedFor(urlPathEqualTo("/v1/models")).withHeader("Authorization", equalTo("Bearer $KEY")))
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("provider", "baseUrl", "model", "fallbackModel", "providerName", "apiKeySet", "structuredOutput", "managedBy", "lastCheck")
        assertThat(json.read<String>("$.provider")).isEqualTo("openai-compatible")
        assertThat(json.read<String>("$.baseUrl")).isEqualTo(base)
        assertThat(json.read<String>("$.model")).isEqualTo("gemini-test")
        assertThat(json.read<String>("$.providerName")).isEqualTo("Google Gemini")
        assertThat(json.read<Boolean>("$.apiKeySet")).isTrue()
        assertThat(json.read<Boolean>("$.structuredOutput")).isTrue()
        assertThat(json.read<String>("$.managedBy")).isEqualTo("UI")
        assertThat(json.read<Boolean>("$.lastCheck.ok")).isTrue()
        assertThat(json.read<String>("$.lastCheck.at")).isEqualTo("2026-11-29T10:00:00Z")
        assertThat(json.read<Any?>("$.lastCheck.errorCode")).isNull()

        // The key is in integration_secret as ciphertext only, bound to the connection; nothing else holds it.
        assertThat(count("integration_secret", "kind = 'COACH_KEY'")).isEqualTo(1)
        assertThat(count("coach_connection", "api_key_ref IS NOT NULL")).isEqualTo(1)
        val stored = postgres.owner.queryForObject("SELECT row_to_json(c)::text FROM coach_connection c", String::class.java).orEmpty() +
            postgres.owner.queryForObject("SELECT row_to_json(s)::text FROM integration_secret s", String::class.java).orEmpty()
        assertThat(stored).doesNotContain(KEY)
        assertThat(postgres.owner.queryForObject("SELECT position(convert_to(?, 'UTF8') IN ciphertext) FROM integration_secret", Int::class.java, KEY)).describedAs("the key is not in the ciphertext").isZero()
        assertThat(postgres.owner.queryForObject("SELECT octet_length(ciphertext) FROM integration_secret", Int::class.java)).isGreaterThan(KEY.length) // the GCM tag is appended
        assertThat(call("GET", "/api/coach/connection").contentAsString).isEqualTo(r.contentAsString)
        assertThat(bodies.joinToString()).doesNotContain(KEY)
        assertThat(output.all).doesNotContain(KEY)
    }

    @Test
    fun `an apiKey of null keeps the stored key and checks with it, a new key replaces it and the old one is deleted`() {
        stubModels()
        put(key = KEY)

        val kept = put(key = null, model = "other-model")
        assertThat(kept.status).isEqualTo(200)
        assertThat(JsonPath.read<String>(kept.contentAsString, "$.model")).isEqualTo("other-model")
        assertThat(JsonPath.read<Boolean>(kept.contentAsString, "$.apiKeySet")).isTrue()
        modelServer.verify(2, getRequestedFor(urlPathEqualTo("/v1/models")).withHeader("Authorization", equalTo("Bearer $KEY")))
        assertThat(count("integration_secret", "kind = 'COACH_KEY'")).isEqualTo(1)

        modelServer.resetRequests()
        assertThat(put(key = KEY_2).status).isEqualTo(200)
        modelServer.verify(1, getRequestedFor(urlPathEqualTo("/v1/models")).withHeader("Authorization", equalTo("Bearer $KEY_2")))
        assertThat(count("integration_secret", "kind = 'COACH_KEY'")).isEqualTo(1)
        assertThat(count("coach_connection")).isEqualTo(1)
    }

    @Test
    fun `a server that needs no key (a local one) is linked without one and the check sends no Authorization`() {
        stubModels()

        val r = put(key = null, name = null)

        assertThat(r.status).isEqualTo(200)
        modelServer.verify(getRequestedFor(urlPathEqualTo("/v1/models")).withHeader("Authorization", absent()))
        assertThat(JsonPath.read<Boolean>(r.contentAsString, "$.apiKeySet")).isFalse()
        assertThat(JsonPath.read<Any?>(r.contentAsString, "$.providerName")).isNull()
        assertThat(count("integration_secret")).isZero()
    }

    @Test
    fun `structuredOutput false is stored and read back`() {
        stubModels()
        put(structured = false)
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/coach/connection").contentAsString, "$.structuredOutput")).isFalse()
    }

    // ------------------------------------------------------------------------------------------------ the codes

    @Test
    fun `an address that is not an http(s) URL, has credentials, or is link-local is 400 INVALID_URL and nothing is sent`() {
        for (bad in listOf("ftp://example.invalid/v1/", "not a url", "http://user:pw@127.0.0.1:1/v1/", "http://169.254.169.254/v1/", "https://127.0.0.1/v1/?key=x", "", "javascript:alert(1)")) {
            val r = put(url = bad)
            assertThat(r.status).describedAs(bad).isEqualTo(400)
            assertThat(code(r)).describedAs(bad).isEqualTo("INVALID_URL")
            assertThat(r.contentAsString).doesNotContain(bad.takeIf { it.isNotEmpty() } ?: "\u0000").doesNotContain(KEY)
        }
        assertThat(modelServer.allServeEvents).isEmpty()
        assertThat(count("coach_connection")).isZero()
    }

    @Test
    fun `a missing model, an unknown provider and a key with a line break are 400 INVALID_FORMAT`() {
        stubModels()
        assertThat(put(model = null).also { assertThat(code(it)).isEqualTo("INVALID_FORMAT") }.status).isEqualTo(400)
        assertThat(put(model = "  ").status).isEqualTo(400)
        assertThat(put(provider = "gemini-native").also { assertThat(code(it)).isEqualTo("INVALID_FORMAT") }.status).isEqualTo(400)
        assertThat(put(provider = "fake").status).describedAs("fake is the owner's environment only").isEqualTo(400)
        val r = put(key = "line\nbreak")
        assertThat(r.status).isEqualTo(400)
        assertThat(r.contentAsString).doesNotContain("line")
        assertThat(count("coach_connection")).isZero()
    }

    @Test
    fun `a key the model rejects (401, 403) is 422 COACH_KEY_REJECTED and stores nothing`() {
        for (status in listOf(401, 403)) {
            stubModels(status)
            val r = put()
            assertThat(r.status).describedAs("HTTP $status").isEqualTo(422)
            assertThat(code(r)).isEqualTo("COACH_KEY_REJECTED")
            assertThat(r.contentAsString).doesNotContain(KEY)
        }
        assertThat(count("coach_connection")).isZero()
        assertThat(count("integration_secret")).isZero()
    }

    @Test
    fun `a model that cannot be reached (5xx, 404, nothing listening) is 502 COACH_UNREACHABLE and stores nothing`() {
        for (status in listOf(500, 503, 404)) {
            stubModels(status)
            val r = put()
            assertThat(r.status).describedAs("HTTP $status").isEqualTo(502)
            assertThat(code(r)).isEqualTo("COACH_UNREACHABLE")
        }
        val closed = put(url = "$CLOSED_LOOPBACK_URL/v1/")
        assertThat(closed.status).isEqualTo(502)
        assertThat(code(closed)).isEqualTo("COACH_UNREACHABLE")
        assertThat(count("coach_connection")).isZero()
    }

    @Test
    fun `a failed replace leaves the working connection and its key as they were`() {
        stubModels()
        put(key = KEY)
        stubModels(401)

        assertThat(put(key = KEY_2, model = "changed").status).isEqualTo(422)

        val json = JsonPath.parse(call("GET", "/api/coach/connection").contentAsString)
        assertThat(json.read<String>("$.model")).isEqualTo("gemini-test")
        assertThat(count("integration_secret", "kind = 'COACH_KEY'")).isEqualTo(1)
    }

    // ------------------------------------------------------------------------------------------------ unlinking

    @Test
    fun `provider none unlinks the model and its key, DELETE does the same and is 204 when nothing is linked`() {
        stubModels()
        put()
        val none = call("PUT", "/api/coach/connection", """{"provider":"none","baseUrl":null,"model":null,"providerName":null,"apiKey":null,"structuredOutput":false}""")
        assertThat(none.status).isEqualTo(200)
        assertThat(JsonPath.read<String>(none.contentAsString, "$.provider")).isEqualTo("none")
        assertThat(JsonPath.read<Boolean>(none.contentAsString, "$.structuredOutput")).isFalse()
        assertThat(count("coach_connection")).isZero()
        assertThat(count("integration_secret")).isZero()

        put()
        assertThat(call("DELETE", "/api/coach/connection").status).isEqualTo(204)
        assertThat(count("coach_connection")).isZero()
        assertThat(count("integration_secret")).isZero()
        assertThat(call("DELETE", "/api/coach/connection").status).isEqualTo(204)
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/connection").contentAsString, "$.provider")).isEqualTo("none")
    }

    // ------------------------------------------------------------------------------------------------ use

    @Test
    fun `once linked the status, the draft and the chat use that user's connection, and unlinking ends it`() {
        stubModels()
        modelServer.stubFor(
            post(urlPathEqualTo("/v1/chat/completions")).willReturn(
                aResponse().withBody("""{"choices":[{"message":{"role":"assistant","content":"Hallo, ik ben je coach."},"finish_reason":"stop"}]}"""),
            ),
        )
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/integrations").contentAsString, "$.coach.available")).isFalse()
        assertThat(JsonPath.read<String>(call("GET", "/api/integrations").contentAsString, "$.coach.provider")).isEqualTo("none")
        put()
        call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )

        val status = JsonPath.parse(call("GET", "/api/integrations").contentAsString)
        assertThat(status.read<String>("$.coach.provider")).isEqualTo("openai-compatible")
        assertThat(status.read<String>("$.coach.providerName")).isEqualTo("Google Gemini")
        assertThat(status.read<Boolean>("$.coach.available")).isTrue()
        assertThat(status.read<Boolean>("$.coach.enabled")).isTrue()
        val week = JsonPath.parse(call("GET", "/api/week").contentAsString)
        assertThat(week.read<Boolean>("$.coach.available")).isTrue()
        assertThat(week.read<String>("$.coach.providerName")).isEqualTo("Google Gemini")

        val chat = call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""")
        assertThat(chat.status).describedAs(chat.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(chat.contentAsString, "$.reply.text")).isEqualTo("Hallo, ik ben je coach.")
        modelServer.verify(
            postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withHeader("Authorization", equalTo("Bearer $KEY"))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath("$.model", equalTo("gemini-test"))),
        )

        assertThat(call("DELETE", "/api/coach/connection").status).isEqualTo(204)
        val after = call("POST", "/api/coach/messages", """{"text":"Nog een vraag"}""")
        assertThat(after.status).isEqualTo(503)
        assertThat(code(after)).isEqualTo("COACH_UNAVAILABLE")
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/integrations").contentAsString, "$.coach.available")).isFalse()
    }

    @Test
    fun `a model that rejects the key during a chat turn ends as 502 COACH_FAILED without echoing its body or the key`(output: CapturedOutput) {
        stubModels()
        put()
        call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        modelServer.stubFor(post(urlPathEqualTo("/v1/chat/completions")).willReturn(aResponse().withStatus(401).withBody("""{"error":"bad key $KEY, you asked: Hoi coach"}""")))

        val r = call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""")

        assertThat(r.status).isEqualTo(502)
        assertThat(code(r)).isEqualTo("COACH_FAILED")
        assertThat(r.contentAsString).doesNotContain(KEY).doesNotContain("bad key")
        assertThat(output.all).doesNotContain(KEY).doesNotContain("bad key")
        assertThat(count("coach_message")).isZero()
    }

    // ------------------------------------------------------------------------------------------------ R39: the backup model

    @Test
    fun `a backup model is stored trimmed and read back, null or blank or equal to the model is none`() {
        stubModels()

        val set = put(fallback = "  gemini-backup  ")
        assertThat(set.status).describedAs(set.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(set.contentAsString, "$.fallbackModel")).isEqualTo("gemini-backup")
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/connection").contentAsString, "$.fallbackModel")).isEqualTo("gemini-backup")
        assertThat(postgres.owner.queryForObject("SELECT fallback_model FROM coach_connection", String::class.java)).isEqualTo("gemini-backup")

        for (none in listOf(null, "", "   ", "gemini-test", " gemini-test ")) {
            put(fallback = "gemini-backup")
            val r = put(fallback = none)
            assertThat(r.status).describedAs("fallback=$none").isEqualTo(200)
            assertThat(JsonPath.read<Any?>(r.contentAsString, "$.fallbackModel")).describedAs("fallback=$none").isNull()
            assertThat(postgres.owner.queryForObject("SELECT fallback_model FROM coach_connection", String::class.java)).isNull()
        }
        // The PUT validates only the main model: one `GET models` per PUT (11 PUTs), never one more for the backup.
        modelServer.verify(11, getRequestedFor(urlPathEqualTo("/v1/models")))
    }

    @Test
    fun `a PUT without the fallbackModel field keeps the stored backup, an explicit null clears it`() {
        stubModels()
        put(fallback = "gemini-backup")

        // An older client (the app before R39) sends the connection without the field: the backup set elsewhere stays.
        val older = call(
            "PUT", "/api/coach/connection",
            """{"provider":"openai-compatible","baseUrl":${str(base)},"model":"gemini-test","providerName":"Google Gemini","apiKey":null,"structuredOutput":true}""",
        )
        assertThat(older.status).describedAs(older.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(older.contentAsString, "$.fallbackModel")).isEqualTo("gemini-backup")
        assertThat(postgres.owner.queryForObject("SELECT fallback_model FROM coach_connection", String::class.java)).isEqualTo("gemini-backup")

        val cleared = put(key = null, fallback = null)
        assertThat(cleared.status).isEqualTo(200)
        assertThat(postgres.owner.queryForObject("SELECT fallback_model FROM coach_connection", String::class.java)).isNull()
    }

    @Test
    fun `a backup model with a line break or over 200 characters is 400 INVALID_FORMAT and stores nothing`() {
        stubModels()

        for (bad in listOf("a\nb", "x".repeat(201))) {
            val r = put(fallback = bad)
            assertThat(r.status).isEqualTo(400)
            assertThat(code(r)).isEqualTo("INVALID_FORMAT")
        }
        assertThat(count("coach_connection")).isZero()
    }

    @Test
    fun `when the main model answers 503 the backup model answers the chat turn`() {
        stubModels()
        put(fallback = "gemini-backup")
        call("PUT", "/api/coach/profile", enableCoach)
        chatStub("gemini-test", aResponse().withStatus(503))
        chatStub("gemini-backup", aResponse().withBody("""{"choices":[{"message":{"role":"assistant","content":"Van de reserve."},"finish_reason":"stop"}]}"""))

        val r = call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(r.contentAsString, "$.reply.text")).isEqualTo("Van de reserve.")
        assertThat(chatCalls("gemini-test")).isEqualTo(1)
        assertThat(chatCalls("gemini-backup")).isEqualTo(1)
        modelServer.verify(postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withHeader("Authorization", equalTo("Bearer $KEY")))
    }

    @Test
    fun `a rejected key on the main model does not try the backup model`() {
        stubModels()
        put(fallback = "gemini-backup")
        call("PUT", "/api/coach/profile", enableCoach)
        chatStub("gemini-test", aResponse().withStatus(401))
        chatStub("gemini-backup", aResponse().withBody("""{"choices":[{"message":{"role":"assistant","content":"x"},"finish_reason":"stop"}]}"""))

        val r = call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""")

        assertThat(r.status).isEqualTo(502)
        assertThat(code(r)).isEqualTo("COACH_FAILED")
        assertThat(chatCalls("gemini-backup")).isZero()
    }

    @Test
    fun `chat is 503 MODEL_BUSY when the model and its backup both answer 503, and stores nothing`() {
        stubModels()
        put(fallback = "gemini-backup")
        call("PUT", "/api/coach/profile", enableCoach)
        chatStub("gemini-test", aResponse().withStatus(503))
        chatStub("gemini-backup", aResponse().withStatus(503))

        val r = call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""")

        assertThat(r.status).isEqualTo(503)
        assertThat(code(r)).isEqualTo("MODEL_BUSY")
        assertThat(count("coach_message")).isZero()
    }

    @Test
    fun `chat without a backup model retries a 503 once and then is 503 MODEL_BUSY`() {
        stubModels()
        put()
        call("PUT", "/api/coach/profile", enableCoach)
        chatStub("gemini-test", aResponse().withStatus(503))

        val r = call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""")

        assertThat(r.status).isEqualTo(503)
        assertThat(code(r)).isEqualTo("MODEL_BUSY")
        assertThat(chatCalls("gemini-test")).isEqualTo(2)
    }

    @Test
    fun `open is 503 MODEL_BUSY when the model and its backup are busy`() {
        stubModels()
        put(fallback = "gemini-backup")
        call("PUT", "/api/coach/profile", enableCoach.replace("\"intakeDone\":true", "\"intakeDone\":false"))
        chatStub("gemini-test", aResponse().withStatus(503))
        chatStub("gemini-backup", aResponse().withStatus(429))

        val r = call("POST", "/api/coach/messages/open", """{"language":"nl"}""")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(503)
        assertThat(code(r)).isEqualTo("MODEL_BUSY")
        assertThat(count("coach_message")).isZero()
    }

    @Test
    fun `a food estimate is 503 MODEL_BUSY when the model and its backup are busy`() {
        stubModels()
        put(fallback = "gemini-backup")
        call("PUT", "/api/coach/profile", enableCoach)
        chatStub("gemini-test", aResponse().withStatus(503))
        chatStub("gemini-backup", aResponse().withStatus(503))

        val r = call("POST", "/api/food/estimate", """{"text":"twee boterhammen met kaas","language":"nl"}""")

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(503)
        assertThat(code(r)).isEqualTo("MODEL_BUSY")
    }

    // ------------------------------------------------------------------------------------------------ the key (R29.3)

    @Test
    fun `apiKey null keeps the key only for the same server, a changed host or port needs the key again and the new host gets no request`(output: CapturedOutput) {
        stubModels()
        put(key = KEY)
        otherServer.stubFor(get(urlPathEqualTo("/v1/models")).willReturn(aResponse().withBody("""{"data":[]}""")))

        val moved = put(key = null, url = "${otherServer.loopbackUrl}/v1/")

        assertThat(moved.status).isEqualTo(400)
        assertThat(code(moved)).isEqualTo("INVALID_FORMAT")
        assertThat(otherServer.allServeEvents).describedAs("nothing is sent to the new host, with or without the key").isEmpty()
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/connection").contentAsString, "$.baseUrl")).isEqualTo(base)
        // The same host with another path keeps working, and with the key typed again the new host is checked with that key only.
        assertThat(put(key = null, url = "${modelServer.loopbackUrl}/v1/").status).isEqualTo(200)
        assertThat(put(key = KEY_2, url = "${otherServer.loopbackUrl}/v1/").status).isEqualTo(200)
        otherServer.verify(1, getRequestedFor(urlPathEqualTo("/v1/models")).withHeader("Authorization", equalTo("Bearer $KEY_2")))
        assertThat(bodies.joinToString()).doesNotContain(KEY).doesNotContain(KEY_2)
        assertThat(output.all).doesNotContain(KEY).doesNotContain(KEY_2)
    }

    @Test
    fun `a key outside visible ASCII, such as a zero-width space, is 400 INVALID_FORMAT, never reaches the HTTP client, and leaves no trace`(output: CapturedOutput) {
        stubModels()
        val sneaky = "SNEAKY-KEY-\u200B-9d41"

        for (key in listOf(sneaky, "key with space", "k\u00e9y", "k\u007fy")) {
            val r = put(key = key)
            assertThat(r.status).describedAs(key).isEqualTo(400)
            assertThat(code(r)).isEqualTo("INVALID_FORMAT")
            assertThat(r.contentAsString).doesNotContain("SNEAKY").doesNotContain(key)
        }
        assertThat(modelServer.allServeEvents).isEmpty()
        assertThat(count("coach_connection")).isZero()
        assertThat(count("integration_secret")).isZero()
        assertThat(output.all).doesNotContain("SNEAKY-KEY")
    }

    @Test
    fun `a stored key that no longer opens is not kept, apiKey null is 400 and a new key replaces the dead one`() {
        stubModels()
        postgres.owner.update(
            "INSERT INTO integration_secret (user_id, kind, ref, ciphertext, nonce, created_at) SELECT id, 'COACH_KEY', 'dead', ?, ?, now() FROM app_user ORDER BY id LIMIT 1",
            "garbage".toByteArray(), ByteArray(12),
        )
        postgres.owner.update(
            "INSERT INTO coach_connection (user_id, provider, base_url, model, api_key_ref, updated_at) SELECT id, 'openai-compatible', ?, 'm', 'dead', now() FROM app_user ORDER BY id LIMIT 1", base,
        )
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/integrations").contentAsString, "$.coach.available")).isFalse()

        val kept = put(key = null)
        assertThat(kept.status).isEqualTo(400)
        assertThat(code(kept)).isEqualTo("INVALID_FORMAT")
        assertThat(modelServer.allServeEvents).isEmpty()

        assertThat(put(key = KEY).status).isEqualTo(200)
        assertThat(count("integration_secret", "ref = 'dead'")).isZero()
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/integrations").contentAsString, "$.coach.available")).isTrue()
    }

    // ------------------------------------------------------------------------------------------------ the model list (R34)

    private fun models(key: String? = KEY, url: String = base, provider: String = "openai-compatible") =
        call("POST", "/api/coach/connection/models", """{"provider":"$provider","baseUrl":${str(url)},"apiKey":${str(key)}}""")

    private fun stubList(body: String, status: Int = 200) {
        modelServer.stubFor(get(urlPathEqualTo("/v1/models")).willReturn(aResponse().withStatus(status).withBody(body)))
    }

    private fun listed(r: MockHttpServletResponse): List<String> = JsonPath.read(r.contentAsString, "$.models")

    @Test
    fun `the model list is the sorted, de-duplicated chat ids without models prefix, embeddings and the like, and stores nothing`(output: CapturedOutput) {
        stubList(
            """{"data":[{"id":"models/gemini-2.5-flash"},{"id":"gemini-2.5-flash"},{"id":"models/gemini-2.5-pro"},{"id":"models/text-embedding-004"},
            {"id":"models/embedding-001"},{"id":"models/imagen-4.0"},{"id":"models/veo-3"},{"id":"models/gemini-2.5-flash-preview-tts"},{"id":"models/aqa"},
            {"id":"models/gemini-2.0-flash"},{"object":"model"},{"id":7}]}""",
        )

        val r = models()

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        assertThat(JsonPath.parse(r.contentAsString).read<Map<String, Any?>>("$")).containsOnlyKeys("models")
        assertThat(listed(r)).containsExactly("gemini-2.0-flash", "gemini-2.5-flash", "gemini-2.5-pro")
        modelServer.verify(1, getRequestedFor(urlPathEqualTo("/v1/models")).withHeader("Authorization", equalTo("Bearer $KEY")))
        assertThat(count("coach_connection")).isZero()
        assertThat(count("integration_secret")).isZero()
        assertThat(r.contentAsString).doesNotContain(KEY)
        assertThat(output.all).doesNotContain(KEY)
    }

    @Test
    fun `the model list is cut at 200`() {
        stubList("""{"data":[${(0 until 250).joinToString(",") { """{"id":"m-%03d"}""".format(it) }}]}""")

        val ids = listed(models())

        assertThat(ids).hasSize(200)
        assertThat(ids.first()).isEqualTo("m-000")
        assertThat(ids.last()).isEqualTo("m-199")
    }

    @Test
    fun `a listed id is accepted by PUT as the stored model`() {
        stubList("""{"data":[{"id":"models/gemini-2.5-flash"}]}""")
        val id = listed(models()).single()

        val r = put(model = id)

        assertThat(r.status).isEqualTo(200)
        assertThat(JsonPath.read<String>(r.contentAsString, "$.model")).isEqualTo("gemini-2.5-flash")
    }

    @Test
    fun `listing with apiKey null uses the stored key for the same server only and sends nothing elsewhere`(output: CapturedOutput) {
        stubModels()
        put(key = KEY)
        modelServer.resetRequests()
        otherServer.stubFor(get(urlPathEqualTo("/v1/models")).willReturn(aResponse().withBody("""{"data":[{"id":"x"}]}""")))

        assertThat(models(key = null).status).isEqualTo(200)
        modelServer.verify(1, getRequestedFor(urlPathEqualTo("/v1/models")).withHeader("Authorization", equalTo("Bearer $KEY")))

        val moved = models(key = null, url = "${otherServer.loopbackUrl}/v1/")
        assertThat(moved.status).isEqualTo(400)
        assertThat(code(moved)).isEqualTo("INVALID_FORMAT")
        assertThat(otherServer.allServeEvents).isEmpty()

        assertThat(models(key = KEY_2, url = "${otherServer.loopbackUrl}/v1/").status).isEqualTo(200)
        otherServer.verify(1, getRequestedFor(urlPathEqualTo("/v1/models")).withHeader("Authorization", equalTo("Bearer $KEY_2")))
        assertThat(count("integration_secret")).isEqualTo(1)
        assertThat(bodies.joinToString()).doesNotContain(KEY).doesNotContain(KEY_2)
        assertThat(output.all).doesNotContain(KEY).doesNotContain(KEY_2)
    }

    @Test
    fun `listing without any key sends no Authorization`() {
        stubModels()

        assertThat(models(key = null).status).isEqualTo(200)

        modelServer.verify(getRequestedFor(urlPathEqualTo("/v1/models")).withHeader("Authorization", absent()))
    }

    @Test
    fun `listing with a stored key that no longer opens is 400 INVALID_FORMAT and sends nothing`() {
        stubModels()
        postgres.owner.update(
            "INSERT INTO integration_secret (user_id, kind, ref, ciphertext, nonce, created_at) SELECT id, 'COACH_KEY', 'dead', ?, ?, now() FROM app_user ORDER BY id LIMIT 1",
            "garbage".toByteArray(), ByteArray(12),
        )
        postgres.owner.update(
            "INSERT INTO coach_connection (user_id, provider, base_url, model, api_key_ref, updated_at) SELECT id, 'openai-compatible', ?, 'm', 'dead', now() FROM app_user ORDER BY id LIMIT 1", base,
        )

        val r = models(key = null)

        assertThat(r.status).isEqualTo(400)
        assertThat(code(r)).isEqualTo("INVALID_FORMAT")
        assertThat(modelServer.allServeEvents).isEmpty()
    }

    @Test
    fun `listing maps 401 and 403 to COACH_KEY_REJECTED`(output: CapturedOutput) {
        for (status in listOf(401, 403)) {
            stubList("""{"error":"PROVIDER-BODY-SECRET"}""", status)
            val r = models()
            assertThat(r.status).describedAs("HTTP $status").isEqualTo(422)
            assertThat(code(r)).isEqualTo("COACH_KEY_REJECTED")
            assertThat(r.contentAsString).doesNotContain(KEY).doesNotContain("PROVIDER-BODY-SECRET")
        }
        assertThat(output.all).doesNotContain(KEY).doesNotContain("PROVIDER-BODY-SECRET")
    }

    @Test
    fun `listing maps 5xx, a timeout, nothing listening and malformed answers to COACH_UNREACHABLE`(output: CapturedOutput) {
        val cases = mapOf("500" to 500, "503" to 503, "404" to 404)
        for ((name, status) in cases) {
            stubList("""{"error":"PROVIDER-BODY-SECRET"}""", status)
            val r = models()
            assertThat(r.status).describedAs(name).isEqualTo(502)
            assertThat(code(r)).isEqualTo("COACH_UNREACHABLE")
            assertThat(r.contentAsString).doesNotContain("PROVIDER-BODY-SECRET")
        }
        for (malformed in listOf("not json", """{"data":"nope"}""", """{"other":[]}""", "[]", "")) {
            stubList(malformed)
            val r = models()
            assertThat(r.status).describedAs("body: $malformed").isEqualTo(502)
            assertThat(code(r)).isEqualTo("COACH_UNREACHABLE")
        }
        modelServer.stubFor(get(urlPathEqualTo("/v1/models")).willReturn(aResponse().withBody("""{"data":[]}""").withFixedDelay(4000)))
        assertThat(code(models())).describedAs("timeout").isEqualTo("COACH_UNREACHABLE")
        assertThat(code(models(url = "$CLOSED_LOOPBACK_URL/v1/"))).isEqualTo("COACH_UNREACHABLE")
        assertThat(output.all).doesNotContain("PROVIDER-BODY-SECRET").doesNotContain(KEY)
    }

    @Test
    fun `listing checks provider and address first, 400 before anything is sent`() {
        stubModels()

        for (provider in listOf("none", "gemini", "")) {
            val r = models(provider = provider)
            assertThat(r.status).describedAs(provider).isEqualTo(400)
            assertThat(code(r)).isEqualTo("INVALID_FORMAT")
        }
        val badUrl = models(url = "ftp://x/")
        assertThat(badUrl.status).isEqualTo(400)
        assertThat(code(badUrl)).isEqualTo("INVALID_URL")
        val badKey = models(key = "key with space")
        assertThat(badKey.status).isEqualTo(400)
        assertThat(code(badKey)).isEqualTo("INVALID_FORMAT")
        assertThat(modelServer.allServeEvents).isEmpty()
    }
}
