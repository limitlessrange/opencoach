package dev.opencoach.app.coach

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
import dev.opencoach.app.integrations.IntegrationsTestClock
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.CLOSED_LOOPBACK_URL
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.core.shared.LanguageModels
import dev.opencoach.app.coach.model.NotConfiguredLanguageModel
import dev.opencoach.core.model.UserId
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
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path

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
        "logging.level.dev.opencoach=DEBUG",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class CoachConnectionEndToEndTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: LanguageModels

    private val bodies = mutableListOf<String>()

    @BeforeEach
    fun reset() {
        modelServer.resetAll()
        otherServer.resetAll()
        bodies.clear()
        listOf("coach_message", "coach_proposal", "planned_workout", "week_plan", "coach_profile", "coach_connection", "integration_secret", "coach_model_usage")
            .forEach { postgres.owner.update("DELETE FROM $it") }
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
        /** Raw JSON members appended to the body, e.g. `,"inputUsdPerMillion":0.35,"outputUsdPerMillion":2.8` (ADR 0043 C10); empty = the keys are absent. */
        price: String = "",
    ) = call(
        "PUT", "/api/coach/connection",
        """{"provider":"$provider","baseUrl":${str(url)},"model":${str(model)},"providerName":${str(name)},"apiKey":${str(key)},"structuredOutput":$structured,"fallbackModel":${str(fallback)}$price}""",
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

        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("provider", "baseUrl", "model", "fallbackModel", "providerName", "apiKeySet", "structuredOutput", "managedBy", "lastCheck", "price", "cost")
        assertThat(json.read<String>("$.provider")).isEqualTo("none")
        assertThat(json.read<Boolean>("$.apiKeySet")).isFalse()
        assertThat(json.read<Boolean>("$.structuredOutput")).isFalse()
        assertThat(json.read<Any?>("$.baseUrl")).isNull()
        assertThat(json.read<Any?>("$.model")).isNull()
        assertThat(json.read<Any?>("$.providerName")).isNull()
        assertThat(json.read<Any?>("$.managedBy")).isNull()
        assertThat(json.read<Any?>("$.lastCheck")).isNull()
        assertThat(json.read<Any?>("$.price")).isNull()
        assertThat(json.read<Any?>("$.cost")).describedAs("cost is null only when nothing is linked").isNull()
    }

    // ------------------------------------------------------------------------------------------------ linking

    @Test
    fun `a good PUT checks the models with the Bearer key, stores the key sealed, and answers without it`(output: CapturedOutput) {
        stubModels()

        val r = put()

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        modelServer.verify(getRequestedFor(urlPathEqualTo("/v1/models")).withHeader("Authorization", equalTo("Bearer $KEY")))
        val json = JsonPath.parse(r.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("provider", "baseUrl", "model", "fallbackModel", "providerName", "apiKeySet", "structuredOutput", "managedBy", "lastCheck", "price", "cost")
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
    fun `plain http to a public address, a public name or a name that does not resolve is 400 INVALID_URL on the PUT and on the model list (ADR 0048 R34)`() {
        stubModels()
        // The test JVM resolves only loopback names, so a made-up public name does not resolve; the lookup of a name that resolves publicly is in UrlPolicyTest.
        for (bad in listOf("http://api.example.com/v1", "http://8.8.8.8/v1/", "http://[2606:4700:4700::1111]/v1/", "http://100.63.255.255/v1/", "http://100.128.0.1/v1/")) {
            val saved = put(url = bad)
            assertThat(saved.status).describedAs("PUT $bad").isEqualTo(400)
            assertThat(code(saved)).describedAs("PUT $bad").isEqualTo("INVALID_URL")
            val listed = models(url = bad)
            assertThat(listed.status).describedAs("list $bad").isEqualTo(400)
            assertThat(code(listed)).describedAs("list $bad").isEqualTo("INVALID_URL")
            assertThat(saved.contentAsString + listed.contentAsString).doesNotContain(bad).doesNotContain(KEY)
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

    // ------------------------------------------------------------------------------------------------ ADR 0043: price and cost

    private val mapper = JsonMapper.builder().build()
    private val fixtures: Path = Path.of("../../docs/adr/0043-fixtures")
    private val google = "https://generativelanguage.googleapis.com/v1beta/openai/"
    private val ownerId get() = postgres.ownerId()

    /** JSON as comparable data: keys in any order, a number by its value (0.30 equals 0.3) and never equal to a string. */
    private fun canon(node: JsonNode): Any? = when {
        node.isNull -> null
        node.isObject -> node.properties().associate { (k, v) -> k to canon(v) }
        node.isArray -> node.map { canon(it) }
        node.isNumber -> "number:" + node.decimalValue().stripTrailingZeros().toPlainString()
        else -> "text:" + node.asString()
    }

    private fun fixture(name: String): Any? = canon(mapper.readTree(Files.readString(fixtures.resolve(name))))

    private fun answer(r: MockHttpServletResponse): Any? = canon(mapper.readTree(r.contentAsString))

    private fun clearConnection() =
        listOf("coach_model_usage", "coach_connection", "integration_secret").forEach { postgres.owner.update("DELETE FROM $it") }

    /** A stored connection as another time would have left it (the check of 2026-12-13 08:00 UTC); a key is a sealed placeholder, never opened. */
    private fun seedConnection(base: String, model: String, fallback: String?, name: String?, keySet: Boolean, structured: Boolean, price: Pair<String, String>? = null) {
        if (keySet) {
            postgres.owner.update(
                "INSERT INTO integration_secret (user_id, kind, ref, ciphertext, nonce, created_at) VALUES (?, 'COACH_KEY', 'seed-ref', ?, ?, now())",
                ownerId, "seed-cipher".toByteArray(), ByteArray(12),
            )
        }
        postgres.owner.update(
            """
            INSERT INTO coach_connection (user_id, provider, base_url, model, provider_name, api_key_ref, structured_output, last_check_ok, last_check_at, updated_at,
                                          fallback_model, input_usd_per_million, output_usd_per_million)
            VALUES (?, 'openai-compatible', ?, ?, ?, ?, ?, true, '2026-12-13T08:00:00Z', now(), ?, ?, ?)
            """.trimIndent(),
            ownerId, base, model, name, if (keySet) "seed-ref" else null, structured, fallback, price?.first?.let(::BigDecimal), price?.second?.let(::BigDecimal),
        )
    }

    /** [calls] rows spread over [days] days, the oldest [days] - 1 days before the test clock's day, all before the clock's now. */
    private fun seedUsage(model: String, calls: Int, days: Int, input: Long, output: Long) {
        postgres.owner.update(
            """
            INSERT INTO coach_model_usage (user_id, recorded_at, purpose, model, input_tokens, output_tokens)
            SELECT ?, timestamptz '2026-11-29 08:00:00+00' - (g % CAST(? AS int)) * interval '1 day', 'CHAT', ?, ?, ?
            FROM generate_series(0, CAST(? AS int) - 1) g
            """.trimIndent(),
            ownerId, days, model, input, output, calls,
        )
    }

    private fun usageRows(): List<Map<String, Any?>> =
        postgres.owner.queryForList("SELECT purpose, model, input_tokens, output_tokens, cached_tokens FROM coach_model_usage ORDER BY id")

    @Test
    fun `the seven connection states equal the ADR 0043 fixtures strictly`() {
        assertThat(answer(call("GET", "/api/coach/connection"))).describedAs("unlinked").isEqualTo(fixture("connection-unlinked.json"))

        // 214 calls over 18 days of the gemini-3.5-flash-lite table price: 0.87 euro a month
        seedConnection(google, "gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "Google Gemini", keySet = true, structured = true)
        seedUsage("gemini-3.5-flash-lite", calls = 214, days = 18, input = 7131, output = 200)
        assertThat(answer(call("GET", "/api/coach/connection"))).describedAs("measured").isEqualTo(fixture("connection-measured.json"))

        // linked this morning: 9 calls on the first day
        postgres.owner.update("DELETE FROM coach_model_usage")
        seedUsage("gemini-3.5-flash-lite", calls = 9, days = 1, input = 28859, output = 400)
        assertThat(answer(call("GET", "/api/coach/connection"))).describedAs("measured, first day").isEqualTo(fixture("connection-measured-first-day.json"))

        // no call yet, a price of the user's own
        postgres.owner.update("DELETE FROM coach_model_usage")
        postgres.owner.update("UPDATE coach_connection SET input_usd_per_million = 0.35, output_usd_per_million = 2.80")
        assertThat(answer(call("GET", "/api/coach/connection"))).describedAs("estimate").isEqualTo(fixture("connection-estimate.json"))

        clearConnection()
        seedConnection("https://api.perplexity.ai/", "sonar", null, "Perplexity", keySet = true, structured = false)
        assertThat(answer(call("GET", "/api/coach/connection"))).describedAs("unknown price").isEqualTo(fixture("connection-unknown-price.json"))

        clearConnection()
        seedConnection("http://localhost:11434/v1/", "llama3.1:8b", null, "Ollama", keySet = false, structured = true)
        seedUsage("llama3.1:8b", calls = 96, days = 10, input = 5000, output = 100)
        assertThat(answer(call("GET", "/api/coach/connection"))).describedAs("local").isEqualTo(fixture("connection-local.json"))

        // #225: a model whose table price doubles on 2027-01-01, no call recorded yet
        clearConnection()
        seedConnection(google, "gemini-3.8-flash", "gemini-3.5-flash-lite", "Google Gemini", keySet = true, structured = true)
        assertThat(answer(call("GET", "/api/coach/connection"))).describedAs("price rise").isEqualTo(fixture("connection-price-rise.json"))
    }

    @Test
    fun `a stored address with plain http to a public host still gives a model, R34 judges only what is given, and nothing is sent`() {
        seedConnection("http://public-model.example/v1/", "m", null, null, keySet = false, structured = true)

        assertThat(models.forUser(UserId(ownerId))).isNotSameAs(NotConfiguredLanguageModel)
        assertThat(modelServer.allServeEvents).isEmpty()
        assertThat(otherServer.allServeEvents).isEmpty()
    }

    @Test
    fun `a Perplexity connection takes photos with a Gemini model, also with a backup that cannot, and not with another model`() {
        val perplexity = "https://api.perplexity.ai/orchestrator/v1/"
        seedConnection(perplexity, "google/gemini-3.5-flash-lite", "perplexity/glm-5.3-flash", "Perplexity", keySet = false, structured = true)
        assertThat(models.forUser(UserId(ownerId)).acceptsImages).isTrue()

        clearConnection()
        seedConnection(perplexity, "perplexity/glm-5.3-flash", "google/gemini-3.5-flash-lite", "Perplexity", keySet = false, structured = true)
        assertThat(models.forUser(UserId(ownerId)).acceptsImages).isFalse()
    }

    @Test
    fun `the estimate request of the ADR answers its estimate response, with no call to any model and nothing stored`() {
        val r = call("POST", "/api/coach/connection/estimate", Files.readString(fixtures.resolve("estimate-request.json")))

        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        assertThat(answer(r)).isEqualTo(fixture("estimate-response.json"))
        assertThat(modelServer.allServeEvents).isEmpty()
        assertThat(count("coach_connection")).isZero()
        assertThat(count("coach_model_usage")).isZero()
    }

    private fun estimate(model: String?, base: String? = google, price: String = "") =
        call("POST", "/api/coach/connection/estimate", """{"baseUrl":${str(base)},"model":${str(model)}$price}""")

    @Test
    fun `the estimate is typical use only - a blank model is cost null, an unparsable address is not an error, a user price or a local server is honoured`() {
        assertThat(estimate(model = null).also { assertThat(it.status).isEqualTo(200) }.contentAsString).isEqualTo("""{"cost":null}""")
        assertThat(estimate(model = "   ").contentAsString).isEqualTo("""{"cost":null}""")
        assertThat(call("POST", "/api/coach/connection/estimate", "{}").contentAsString).describedAs("everything missing").isEqualTo("""{"cost":null}""")

        val typing = JsonPath.parse(estimate(model = "gemini-3.5-flash-lite", base = "https://generativ").also { assertThat(it.status).isEqualTo(200) }.contentAsString)
        assertThat(typing.read<String>("$.cost.state")).isEqualTo("PRICED")
        assertThat(typing.read<Double>("$.cost.eurPerMonth")).isEqualTo(1.28)
        val garbage = JsonPath.parse(estimate(model = "sonar", base = "not a url ::").also { assertThat(it.status).isEqualTo(200) }.contentAsString)
        assertThat(garbage.read<String>("$.cost.state")).describedAs("an unknown model on an address that is not local").isEqualTo("UNKNOWN_PRICE")
        assertThat(garbage.read<Any?>("$.cost.eurPerMonth")).isNull()

        val local = JsonPath.parse(estimate(model = "llama3.1:8b", base = "http://localhost:11434/v1/").contentAsString)
        assertThat(local.read<String>("$.cost.state")).isEqualTo("LOCAL")
        assertThat(local.read<Int>("$.cost.eurPerMonth")).isZero()

        val own = JsonPath.parse(estimate(model = "sonar", base = "https://api.perplexity.ai/", price = ""","inputUsdPerMillion":1,"outputUsdPerMillion":5""").contentAsString)
        assertThat(own.read<String>("$.cost.state")).isEqualTo("PRICED")
        assertThat(own.read<String>("$.cost.priceSource")).isEqualTo("USER")
        assertThat(own.read<String>("$.cost.basis")).isEqualTo("ESTIMATE")
        assertThat(own.read<Any?>("$.cost.days")).isNull()
        assertThat(own.read<Any?>("$.cost.calls")).isNull()
        assertThat(modelServer.allServeEvents).isEmpty()
    }

    @Test
    fun `the estimate takes the price fields like the PUT - one price, a negative, over 1000, more than 4 decimals or no number is 400 INVALID_FORMAT`() {
        for (price in INVALID_PRICES) {
            val r = estimate(model = "gemini-3.5-flash-lite", price = price)
            assertThat(r.status).describedAs(price).isEqualTo(400)
            assertThat(code(r)).describedAs(price).isEqualTo("INVALID_FORMAT")
        }
        for (price in listOf(""","inputUsdPerMillion":null,"outputUsdPerMillion":null""", ""","inputUsdPerMillion":0,"outputUsdPerMillion":1000""")) {
            assertThat(estimate(model = "gemini-3.5-flash-lite", price = price).status).describedAs(price).isEqualTo(200)
        }
    }

    private fun priceOf(r: MockHttpServletResponse): Pair<Double, Double>? =
        JsonPath.parse(r.contentAsString).let { j -> j.read<Any?>("$.price")?.let { j.read<Double>("$.price.inputUsdPerMillion") to j.read<Double>("$.price.outputUsdPerMillion") } }

    private fun storedPrice() = postgres.owner.queryForMap("SELECT input_usd_per_million AS i, output_usd_per_million AS o FROM coach_connection").let { it["i"] to it["o"] }

    private val withPrice = ""","inputUsdPerMillion":0.35,"outputUsdPerMillion":2.8"""

    @Test
    fun `a PUT price is stored for the model and shown, absent keeps it, both null clears it, and a changed model drops it unless one is sent`() {
        stubModels()

        val set = put(price = withPrice)
        assertThat(set.status).describedAs(set.contentAsString).isEqualTo(200)
        assertThat(priceOf(set)).isEqualTo(0.35 to 2.8)
        assertThat(JsonPath.read<String>(set.contentAsString, "$.cost.priceSource")).isEqualTo("USER")
        assertThat(JsonPath.read<String>(set.contentAsString, "$.cost.state")).isEqualTo("PRICED")
        assertThat(storedPrice()).isEqualTo(BigDecimal("0.3500") to BigDecimal("2.8000"))

        val absent = put(key = null)
        assertThat(priceOf(absent)).describedAs("absent keeps").isEqualTo(0.35 to 2.8)
        assertThat(storedPrice()).isEqualTo(BigDecimal("0.3500") to BigDecimal("2.8000"))

        val changed = put(key = null, model = "another-model")
        assertThat(priceOf(changed)).describedAs("a price belongs to one model: dropped when the model changes").isNull()
        assertThat(storedPrice()).isEqualTo(null to null)

        put(key = null, model = "another-model", price = withPrice)
        val sentWithChange = put(key = null, model = "third-model", price = withPrice)
        assertThat(priceOf(sentWithChange)).describedAs("a price sent with the new model is the new model's").isEqualTo(0.35 to 2.8)

        val cleared = put(key = null, model = "third-model", price = ""","inputUsdPerMillion":null,"outputUsdPerMillion":null""")
        assertThat(priceOf(cleared)).describedAs("both null clears").isNull()
        assertThat(storedPrice()).isEqualTo(null to null)
        assertThat(JsonPath.read<String>(cleared.contentAsString, "$.cost.state")).describedAs("loopback model without a price").isEqualTo("LOCAL")
    }

    @Test
    fun `a price with one value, below 0, above 1000, with more than 4 decimals or not a number is 400 INVALID_FORMAT, sends nothing and changes nothing`() {
        stubModels()
        put(price = withPrice)
        modelServer.resetRequests()

        for (price in INVALID_PRICES) {
            val r = put(key = null, model = "must-not-change", price = price)
            assertThat(r.status).describedAs(price).isEqualTo(400)
            assertThat(code(r)).describedAs(price).isEqualTo("INVALID_FORMAT")
        }

        assertThat(modelServer.allServeEvents).describedAs("judged before the check").isEmpty()
        assertThat(postgres.owner.queryForObject("SELECT model FROM coach_connection", String::class.java)).isEqualTo("gemini-test")
        assertThat(storedPrice()).isEqualTo(BigDecimal("0.3500") to BigDecimal("2.8000"))
    }

    @Test
    fun `the limits of a price are accepted - 0, 1000, 4 decimals and trailing zeros`() {
        stubModels()

        for ((price, expected) in listOf(
            ""","inputUsdPerMillion":0,"outputUsdPerMillion":0""" to (BigDecimal("0.0000") to BigDecimal("0.0000")),
            ""","inputUsdPerMillion":1000,"outputUsdPerMillion":1000.0""" to (BigDecimal("1000.0000") to BigDecimal("1000.0000")),
            ""","inputUsdPerMillion":0.1234,"outputUsdPerMillion":0.30000""" to (BigDecimal("0.1234") to BigDecimal("0.3000")),
        )) {
            val r = put(key = null, price = price)
            assertThat(r.status).describedAs("$price: ${r.contentAsString}").isEqualTo(200)
            assertThat(storedPrice()).describedAs(price).isEqualTo(expected)
        }
    }

    @Test
    fun `the price is judged after the other 400s and before the check - a bad price is 400 even when the check would be 422`() {
        stubModels(401)

        val r = put(price = INVALID_PRICES.first())

        assertThat(r.status).isEqualTo(400)
        assertThat(code(r)).isEqualTo("INVALID_FORMAT")
        assertThat(modelServer.allServeEvents).isEmpty()
        assertThat(code(put(url = "ftp://x/", price = INVALID_PRICES.first()))).describedAs("the address is judged first").isEqualTo("INVALID_URL")
        assertThat(code(put(price = withPrice))).describedAs("with a good price the check answers").isEqualTo("COACH_KEY_REJECTED")
    }

    private fun chatReply(content: String, usage: String? = null) =
        aResponse().withBody("""{"choices":[{"message":{"role":"assistant","content":"$content"},"finish_reason":"stop"}]${usage?.let { ""","usage":$it""" } ?: ""}}""")

    private fun linkedAndOn(fallback: String? = null) {
        stubModels()
        put(fallback = fallback)
        call("PUT", "/api/coach/profile", enableCoach)
    }

    @Test
    fun `an answered chat call is recorded with the provider's counts, and the connection is then measured from it`() {
        linkedAndOn()
        chatStub("gemini-test", chatReply("Hallo.", """{"prompt_tokens":1200,"completion_tokens":30,"total_tokens":1230,"prompt_tokens_details":{"cached_tokens":800}}"""))

        assertThat(call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""").status).isEqualTo(200)

        assertThat(usageRows().single()).containsEntry("purpose", "CHAT").containsEntry("model", "gemini-test").containsEntry("input_tokens", 1200L)
            .containsEntry("output_tokens", 30L).containsEntry("cached_tokens", 800L)
        val cost = JsonPath.parse(call("GET", "/api/coach/connection").contentAsString)
        assertThat(cost.read<String>("$.cost.basis")).isEqualTo("MEASURED")
        assertThat(cost.read<Int>("$.cost.days")).isEqualTo(1)
        assertThat(cost.read<Int>("$.cost.calls")).isEqualTo(1)
    }

    @Test
    fun `a provider reply without usage is still a call - one row with null counts, never failing the chat turn`() {
        linkedAndOn()
        chatStub("gemini-test", chatReply("Hallo."))

        assertThat(call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""").status).isEqualTo(200)

        assertThat(usageRows().single()).containsEntry("model", "gemini-test").containsEntry("input_tokens", null).containsEntry("output_tokens", null)
    }

    @Test
    fun `usage counts that are negative or text are stored as null and the call is still recorded`() {
        linkedAndOn()
        chatStub("gemini-test", chatReply("Hallo.", """{"prompt_tokens":-4,"completion_tokens":"many","total_tokens":12.5}"""))

        assertThat(call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""").status).isEqualTo(200)

        assertThat(usageRows().single()).containsEntry("input_tokens", null).containsEntry("output_tokens", null).containsEntry("cached_tokens", null)
    }

    @Test
    fun `when the backup model answers, the row is the backup's, and the failed main attempt leaves none`() {
        linkedAndOn(fallback = "gemini-backup")
        chatStub("gemini-test", aResponse().withStatus(503))
        chatStub("gemini-backup", chatReply("Van de reserve.", """{"prompt_tokens":50,"completion_tokens":7,"total_tokens":57}"""))

        assertThat(call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""").status).isEqualTo(200)

        assertThat(usageRows().single()).containsEntry("model", "gemini-backup").containsEntry("input_tokens", 50L)
    }

    @Test
    fun `a failed turn records nothing - a rejected key, a busy model and its busy backup`() {
        linkedAndOn(fallback = "gemini-backup")
        chatStub("gemini-test", aResponse().withStatus(401))
        assertThat(call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""").status).isEqualTo(502)

        modelServer.resetMappings()
        chatStub("gemini-test", aResponse().withStatus(503))
        chatStub("gemini-backup", aResponse().withStatus(503))
        assertThat(call("POST", "/api/coach/messages", """{"text":"Nog een"}""").status).isEqualTo(503)

        assertThat(usageRows()).isEmpty()
    }

    @Test
    fun `a user without a connection has no model to record - the chat is 503 COACH_UNAVAILABLE and no row exists`() {
        call("PUT", "/api/coach/profile", enableCoach)

        val r = call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""")

        assertThat(r.status).isEqualTo(503)
        assertThat(code(r)).isEqualTo("COACH_UNAVAILABLE")
        assertThat(usageRows()).isEmpty()
    }

    @Test
    fun `no prompt or reply text reaches the usage table or the log`(output: CapturedOutput) {
        linkedAndOn()
        chatStub("gemini-test", chatReply("Het antwoord over je knie.", """{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}"""))

        val turn = call("POST", "/api/coach/messages", """{"text":"Mijn geheime vraag over mijn knie"}""")

        // the turn answered and left exactly one row: otherwise the checks below would pass on an empty table
        assertThat(turn.status).describedAs(turn.contentAsString).isEqualTo(200)
        assertThat(usageRows()).hasSize(1)
        val stored = postgres.owner.queryForList("SELECT row_to_json(t)::text FROM coach_model_usage t", String::class.java).joinToString()
        assertThat(stored).doesNotContain("geheime").doesNotContain("knie").doesNotContain(KEY)
        // The app's own log lines (logger `d.o.…` = dev.opencoach). Spring's request-body DEBUG lines are not ours: a privacy
        // test earlier in the same JVM turns `org.springframework.web` to DEBUG, and that level outlives its context.
        val appLog = output.all.lines().filter { Regex("""\s(d\.o\.|dev\.opencoach\.)\S*\s+:""").containsMatchIn(it) }.joinToString("\n")
        assertThat(appLog).describedAs("the app logged the turn").contains("Language model answered")
        assertThat(appLog).doesNotContain("Mijn geheime vraag").doesNotContain("Het antwoord over je knie").doesNotContain(KEY)
        assertThat(output.all).doesNotContain(KEY)
    }

    private fun measuredBasis(): String = JsonPath.read(call("GET", "/api/coach/connection").contentAsString, "$.cost.basis")

    @Test
    fun `after a switch to another model the old model's rows are no cost of the new one, a model that becomes the backup brings them back (C15)`() {
        linkedAndOn()
        chatStub("gemini-test", chatReply("Hallo.", """{"prompt_tokens":1200,"completion_tokens":30,"total_tokens":1230}"""))
        assertThat(call("POST", "/api/coach/messages", """{"text":"Hoi coach"}""").status).isEqualTo(200)
        assertThat(measuredBasis()).isEqualTo("MEASURED")

        val switched = put(key = null, model = "claude-sonnet-5-5", price = "")
        assertThat(switched.status).describedAs(switched.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(switched.contentAsString, "$.cost.basis")).describedAs("old rows of another model").isEqualTo("ESTIMATE")
        assertThat(measuredBasis()).isEqualTo("ESTIMATE")
        assertThat(usageRows()).describedAs("the rows stay until the user unlinks").hasSize(1)

        val asBackup = put(key = null, model = "claude-sonnet-5-5", fallback = "gemini-test")
        assertThat(JsonPath.read<String>(asBackup.contentAsString, "$.cost.basis")).describedAs("the old model is now the backup: its rows count").isEqualTo("MEASURED")
        assertThat(JsonPath.read<Int>(asBackup.contentAsString, "$.cost.calls")).isEqualTo(1)
    }

    @Test
    fun `unlinking by provider none or by DELETE deletes the user's usage rows and nobody else's (C15)`() {
        val other = checkNotNull(
            postgres.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('usage-other', '!', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        try {
            fun seedOther() = postgres.owner.update(
                "INSERT INTO coach_model_usage (user_id, recorded_at, purpose, model, input_tokens, output_tokens) VALUES (?, now(), 'CHAT', 'other-model', 1, 1)", other,
            )
            fun rowsOf(user: Long) = count("coach_model_usage", "user_id = $user")
            seedOther()
            stubModels()

            put()
            seedUsage("gemini-test", calls = 3, days = 2, input = 10, output = 5)
            val none = call("PUT", "/api/coach/connection", """{"provider":"none","baseUrl":null,"model":null,"providerName":null,"apiKey":null,"structuredOutput":false}""")
            assertThat(none.status).isEqualTo(200)
            assertThat(rowsOf(ownerId)).describedAs("provider none").isZero()
            assertThat(rowsOf(other)).describedAs("the other user's rows").isEqualTo(1)

            put()
            seedUsage("gemini-test", calls = 3, days = 2, input = 10, output = 5)
            assertThat(call("DELETE", "/api/coach/connection").status).isEqualTo(204)
            assertThat(rowsOf(ownerId)).describedAs("DELETE").isZero()
            assertThat(rowsOf(other)).describedAs("the other user's rows").isEqualTo(1)
        } finally {
            postgres.owner.update("DELETE FROM app_user WHERE id = ?", other)
        }
    }

    @Test
    fun `a PUT with one price key null and the other absent clears the price like both null (C17)`() {
        stubModels()
        put(price = withPrice)
        assertThat(storedPrice()).isEqualTo(BigDecimal("0.3500") to BigDecimal("2.8000"))

        for (price in listOf(""","inputUsdPerMillion":null""", ""","outputUsdPerMillion":null""")) {
            put(key = null, price = withPrice)
            val r = put(key = null, price = price)
            assertThat(r.status).describedAs(price).isEqualTo(200)
            assertThat(priceOf(r)).describedAs(price).isNull()
            assertThat(storedPrice()).describedAs(price).isEqualTo(null to null)
        }
    }

    private companion object {
        /** ADR 0043 C10: every body that is not a valid price pair. */
        val INVALID_PRICES = listOf(
            ""","inputUsdPerMillion":1""",
            ""","outputUsdPerMillion":1""",
            ""","inputUsdPerMillion":1,"outputUsdPerMillion":null""",
            ""","inputUsdPerMillion":-0.01,"outputUsdPerMillion":1""",
            ""","inputUsdPerMillion":1,"outputUsdPerMillion":-1""",
            ""","inputUsdPerMillion":1000.0001,"outputUsdPerMillion":1""",
            ""","inputUsdPerMillion":1,"outputUsdPerMillion":1001""",
            ""","inputUsdPerMillion":0.12345,"outputUsdPerMillion":1""",
            ""","inputUsdPerMillion":"0.3","outputUsdPerMillion":1""",
            ""","inputUsdPerMillion":true,"outputUsdPerMillion":true""",
            ""","inputUsdPerMillion":{},"outputUsdPerMillion":[]""",
        )
    }
}
