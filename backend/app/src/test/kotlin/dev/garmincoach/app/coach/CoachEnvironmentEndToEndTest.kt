package dev.garmincoach.app.coach

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.auth.AuthService
import dev.garmincoach.app.integrations.IntegrationsTestClock
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.ALL_DATA_TABLES
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.allFunctionsOn
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.truncateData
import dev.garmincoach.app.support.loopbackWireMock
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.net.URI
import java.time.Instant
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private val mealie: WireMockServer by lazy { loopbackWireMock() }

private const val PROFILE =
    """{"enabled":true,"intakeDone":%s,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}"""

/**
 * ADR 0021 R16.2 and the stub stack: the OWNER's model comes from the environment (`garmincoach.coach.provider=fake`),
 * read-only in the UI (`managedBy: ENV`, 409 ENV_MANAGED), and so does the server's Mealie address
 * (`GARMINCOACH_MEALIE_URL`). The fake model plans a valid week from the context (MODEL, no repair needed, with meals when
 * Mealie is linked) and runs the intake chat with `update_profile`.
 */
@SpringBootTest(
    properties = [
        "garmincoach.coach.provider=fake",
        "garmincoach.coach.provider-name=Demo Coach",
        "garmincoach.coach.fallback-model=demo-backup",
        "garmincoach.coach.input-usd-per-million=0.30",
        "garmincoach.coach.output-usd-per-million=2.50",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class CoachEnvironmentEndToEndTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired @Qualifier("coachExecutor") lateinit var coach: ExecutorService
    @Autowired @Qualifier("integrationsExecutor") lateinit var integrations: ExecutorService

    @BeforeEach
    fun clean() {
        mealie.resetAll()
        listOf(
            "coach_message", "coach_proposal", "planned_meal", "planned_workout", "week_plan", "coach_profile", "mealie_recipe", "mealie_connection", "integration_secret",
            "coach_model_usage",
        ).forEach { postgres.owner.update("DELETE FROM $it") }
        postgres.owner.update("DELETE FROM server_setting")
    }

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun settle() {
        coach.submit {}.get(30, TimeUnit.SECONDS)
    }

    private fun code(r: MockHttpServletResponse): String = JsonPath.read(r.contentAsString, "$.code")

    private fun linkMealie() {
        mealie.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withBody("{}")))
        mealie.stubFor(
            get(urlPathEqualTo("/api/recipes")).willReturn(
                aResponse().withBody("""{"total_pages":1,"items":[{"id":"r1","slug":"soup","name":"Linzensoep"},{"id":"r2","slug":"curry","name":"Curry"}]}"""),
            ),
        )
        assertThat(call("PUT", "/api/integrations/mealie", """{"baseUrl":null,"token":"mealie-token"}""").status).isEqualTo(200)
        integrations.submit {}.get(30, TimeUnit.SECONDS)
    }

    @Test
    fun `the owner's connection is the environment's, read-only, and every change is 409 ENV_MANAGED`() {
        val json = JsonPath.parse(call("GET", "/api/coach/connection").contentAsString)
        assertThat(json.read<String>("$.provider")).isEqualTo("fake")
        assertThat(json.read<String>("$.managedBy")).isEqualTo("ENV")
        assertThat(json.read<String>("$.providerName")).isEqualTo("Demo Coach")
        assertThat(json.read<String>("$.fallbackModel")).isEqualTo("demo-backup") // garmincoach.coach.fallback-model (R39.1)
        assertThat(json.read<Boolean>("$.apiKeySet")).isFalse()

        val body = """{"provider":"openai-compatible","baseUrl":"http://127.0.0.1:1/v1/","model":"m","providerName":null,"apiKey":null,"structuredOutput":true}"""
        for (r in listOf(call("PUT", "/api/coach/connection", body), call("PUT", "/api/coach/connection", """{"provider":"none"}"""), call("DELETE", "/api/coach/connection"))) {
            assertThat(r.status).isEqualTo(409)
            assertThat(code(r)).isEqualTo("ENV_MANAGED")
        }
        val listing = call("POST", "/api/coach/connection/models", """{"provider":"openai-compatible","baseUrl":"http://127.0.0.1:1/v1/","apiKey":null}""")
        assertThat(listing.status).isEqualTo(409)
        assertThat(code(listing)).isEqualTo("ENV_MANAGED")
        val status = JsonPath.parse(call("GET", "/api/integrations").contentAsString)
        assertThat(status.read<String>("$.coach.provider")).isEqualTo("fake")
        assertThat(status.read<String>("$.coach.providerName")).isEqualTo("Demo Coach")
        assertThat(status.read<Boolean>("$.coach.available")).isTrue()
    }

    @Test
    fun `the ENV price is the connection's price with source ENV, an estimate before any call and measured from the owner's own rows after one`() {
        val before = JsonPath.parse(call("GET", "/api/coach/connection").contentAsString)
        assertThat(before.read<Double>("$.price.inputUsdPerMillion")).isEqualTo(0.3)
        assertThat(before.read<Double>("$.price.outputUsdPerMillion")).isEqualTo(2.5)
        assertThat(before.read<String>("$.cost.basis")).isEqualTo("ESTIMATE")
        assertThat(before.read<String>("$.cost.state")).isEqualTo("PRICED")
        assertThat(before.read<String>("$.cost.priceSource")).isEqualTo("ENV")
        assertThat(before.read<Double>("$.cost.eurPerMonth")).isEqualTo(1.28)

        assertThat(call("PUT", "/api/coach/profile", PROFILE.format(true)).status).isEqualTo(200)
        assertThat(call("POST", "/api/coach/messages", """{"text":"Hoe ziet mijn week eruit?"}""").status).isEqualTo(200)

        val rows = postgres.owner.queryForList("SELECT user_id, purpose, model, input_tokens FROM coach_model_usage")
        assertThat(rows).isNotEmpty().allSatisfy { assertThat(it["user_id"]).isEqualTo(postgres.ownerId()) }
        assertThat(rows.map { it["model"] }).containsOnly("fake")
        assertThat(rows.map { it["purpose"] }).contains("CHAT")
        val after = JsonPath.parse(call("GET", "/api/coach/connection").contentAsString)
        assertThat(after.read<String>("$.cost.basis")).isEqualTo("MEASURED")
        assertThat(after.read<String>("$.cost.priceSource")).describedAs("the fake model's rows take the ENV price of the main model").isEqualTo("ENV")
        assertThat(after.read<Int>("$.cost.days")).isEqualTo(1)
        assertThat(after.read<Int>("$.cost.calls")).isEqualTo(rows.size)
    }

    @Test
    fun `a bad price on the owner's PUT is 400 INVALID_FORMAT before the 409, and the estimate is allowed for the ENV owner`() {
        val link = """{"provider":"openai-compatible","baseUrl":"http://127.0.0.1:1/v1/","model":"m","providerName":null,"apiKey":null,"structuredOutput":true"""

        val bad = call("PUT", "/api/coach/connection", """$link,"inputUsdPerMillion":-1,"outputUsdPerMillion":1}""")
        assertThat(bad.status).isEqualTo(400)
        assertThat(code(bad)).isEqualTo("INVALID_FORMAT")
        val good = call("PUT", "/api/coach/connection", """$link,"inputUsdPerMillion":1,"outputUsdPerMillion":1}""")
        assertThat(good.status).isEqualTo(409)
        assertThat(code(good)).isEqualTo("ENV_MANAGED")

        val estimate = call("POST", "/api/coach/connection/estimate", """{"baseUrl":"https://generativelanguage.googleapis.com/v1beta/openai/","model":"gemini-3.1-flash-lite"}""")
        assertThat(estimate.status).isEqualTo(200)
        assertThat(JsonPath.read<Double>(estimate.contentAsString, "$.cost.eurPerMonth")).isEqualTo(0.94)
    }

    @Test
    fun `the server's Mealie address from the environment is read-only for the admin too`() {
        val json = JsonPath.parse(call("GET", "/api/admin/setup").contentAsString)
        assertThat(json.read<String>("$.mealie.defaultUrl")).isEqualTo(mealie.loopbackUrl)
        assertThat(json.read<String>("$.mealie.managedBy")).isEqualTo("ENV")

        val r = call("PUT", "/api/admin/mealie", """{"defaultUrl":"http://other.example:9000"}""")
        assertThat(r.status).isEqualTo(409)
        assertThat(code(r)).isEqualTo("ENV_MANAGED")
        val invalid = call("PUT", "/api/admin/mealie", """{"defaultUrl":"ftp://x"}""")
        assertThat(invalid.status).describedAs("an invalid address is judged before the environment (400, then 409)").isEqualTo(400)
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM server_setting", Int::class.java)).isZero()
    }

    @Test
    fun `the fake model drafts a valid week from the context, as MODEL, with meals when Mealie is linked`() {
        linkMealie()
        assertThat(call("PUT", "/api/coach/profile", PROFILE.format(true)).status).isEqualTo(200)

        assertThat(call("POST", "/api/week/draft", """{"week":"2026-W49"}""").status).isEqualTo(202)
        settle()

        val week = JsonPath.parse(call("GET", "/api/week?week=2026-W49").contentAsString)
        assertThat(week.read<String>("$.draft.status")).isEqualTo("DRAFT")
        assertThat(week.read<String>("$.draft.source")).isEqualTo("MODEL")
        assertThat(week.read<Any?>("$.draft.fallbackReason")).isNull()
        assertThat(week.read<List<String>>("$.days[*].workouts[*].kind")).containsExactly("STRENGTH", "RUN", "WALK")
        assertThat(week.read<List<List<String>>>("$.days[*].workouts[*].adjustedBy").flatten()).describedAs("the plan needed no fix").isEmpty()
        val meals = week.read<List<String>>("$.days[*].meals[*].recipeName")
        assertThat(meals).hasSize(4).containsOnly("Linzensoep", "Curry")
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile").contentAsString, "$.language")).isEqualTo("nl")
    }

    @Test
    fun `the fake model plans inside the profile's allowed hours`() {
        assertThat(call("PUT", "/api/coach/profile", PROFILE.format(true).replace("\"earliest\":\"06:30\"", "\"earliest\":\"07:00\"")).status).isEqualTo(200)
        call("POST", "/api/week/draft", """{"week":"2026-W49"}""")
        settle()

        val starts = JsonPath.read<List<String>>(call("GET", "/api/week?week=2026-W49").contentAsString, "$.days[*].workouts[*].start")
        assertThat(starts).isNotEmpty().allSatisfy { assertThat(it).isGreaterThanOrEqualTo("07:00").isLessThanOrEqualTo("20:45") }
    }

    @Test
    fun `the fake model runs the intake as a profile card the person taps and answers a week question from get_week`() {
        assertThat(call("PUT", "/api/coach/profile", PROFILE.format(false)).status).isEqualTo(200)

        val intake = call("POST", "/api/coach/messages", """{"text":"Ik wil sterker worden"}""")
        assertThat(intake.status).describedAs(intake.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(intake.contentAsString, "$.reply.text")).contains("klaargezet")
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile").contentAsString, "$.goalText")).describedAs("not saved before the tap").isEmpty()
        assertThat(JsonPath.read<List<String>>(intake.contentAsString, "$.reply.actions[*].kind")).containsExactly("PROFILE")
        val id = JsonPath.read<Int>(intake.contentAsString, "$.reply.actions[0].id")
        assertThat(call("POST", "/api/coach/actions/$id/accept").status).isEqualTo(200)
        val profile = JsonPath.parse(call("GET", "/api/coach/profile").contentAsString)
        assertThat(profile.read<String>("$.goalText")).isEqualTo("Ik wil sterker worden")
        assertThat(profile.read<Boolean>("$.intakeDone")).isTrue()

        val next = call("POST", "/api/coach/messages", """{"text":"Hoe ziet mijn week eruit?"}""")
        assertThat(JsonPath.read<String>(next.contentAsString, "$.reply.text")).contains("trainingen gepland")
        val other = call("POST", "/api/coach/messages", """{"text":"Wat een dag"}""")
        assertThat(JsonPath.read<String>(other.contentAsString, "$.reply.text")).contains("democoach")
    }

    @Test
    fun `the fake model answers a food estimate in both languages with two items and one dropped`() {
        assertThat(call("PUT", "/api/coach/profile", PROFILE.format(true)).status).isEqualTo(200)

        val nl = call("POST", "/api/food/estimate", """{"text":"twee boterhammen met kaas","language":"nl"}""")
        assertThat(nl.status).describedAs(nl.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<List<String>>(nl.contentAsString, "$.items[*].name")).containsExactly("Volkorenbrood", "Kaas")
        assertThat(JsonPath.read<Int>(nl.contentAsString, "$.dropped")).isEqualTo(1)

        val en = call("POST", "/api/food/estimate", """{"text":"two cheese sandwiches","language":"en"}""")
        assertThat(en.status).describedAs(en.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<List<String>>(en.contentAsString, "$.items[*].name")).containsExactly("Wholemeal bread", "Cheese")
        assertThat(JsonPath.read<Int>(en.contentAsString, "$.dropped")).isEqualTo(1)
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun mealieUrl(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.mealie.url") { mealie.loopbackUrl }
        }
    }
}

/** ADR 0043 C17: an environment price that is not a valid pair is no price, with one WARN at start that never carries the values. */
abstract class CoachEnvironmentBadPriceBase {
    @Autowired lateinit var mvc: MockMvc

    @Test
    fun `an invalid environment price is no price, the cost has none of it, and the start logged one WARN without the values`(output: CapturedOutput) {
        val view = JsonPath.parse(mvc.perform(MockMvcRequestBuilders.get("/api/coach/connection")).andReturn().response.contentAsString)

        assertThat(view.read<Any?>("$.price")).isNull()
        assertThat(view.read<Any?>("$.cost.priceSource")).describedAs("not the ENV price").isNull()
        assertThat(view.read<String>("$.cost.state")).isEqualTo("UNKNOWN_PRICE")
        val warnings = output.all.lines().filter { "coach price in the environment is ignored" in it }
        assertThat(warnings).hasSize(1)
        assertThat(warnings.single()).contains("WARN").contains(" : ")
        // Only the message: the timestamp and PID in the prefix can hold "7.5" or "2000" by chance (16:41:37.503).
        assertThat(warnings.single().substringAfter(" : ")).doesNotContain("2000").doesNotContain("7.5")
    }
}

@SpringBootTest(
    properties = [
        "garmincoach.coach.provider=fake", "garmincoach.coach.input-usd-per-million=7.5",
        "garmincoach.sync.zone=UTC", "garmincoach.sync.run-on-startup=false", "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class CoachEnvironmentHalfPriceTest : CoachEnvironmentBadPriceBase()

@SpringBootTest(
    properties = [
        "garmincoach.coach.provider=fake", "garmincoach.coach.input-usd-per-million=2000", "garmincoach.coach.output-usd-per-million=1",
        "garmincoach.sync.zone=UTC", "garmincoach.sync.run-on-startup=false", "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class CoachEnvironmentOutOfRangePriceTest : CoachEnvironmentBadPriceBase()

/**
 * R16.2: the environment applies to the OWNER only. With auth on, the owner has the fake model (managedBy ENV) and a USER
 * has none: they link their own, so their chat is COACH_UNAVAILABLE.
 */
@SpringBootTest(
    properties = [
        "garmincoach.coach.provider=fake",
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=env-owner",
        "garmincoach.auth.password=correct horse battery",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class, CoachEnvironmentOwnerOnlyTest.TestBeans::class)
@NoOwnerScope
class CoachEnvironmentOwnerOnlyTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun fixedClock() = MutableClock(Instant.parse("2026-11-29T10:00:00Z"))
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var db: TestDatabase
    @Autowired lateinit var auth: AuthService

    private fun login(username: String): String {
        val ip = "10.6.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"
        val result = mvc.perform(
            MockMvcRequestBuilders.post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).header("Origin", ALLOWED_ORIGIN)
                .content("""{"username":"$username","password":"correct horse battery","client":"WEB"}""").with { it.also { r -> r.remoteAddr = ip } },
        ).andReturn()
        return checkNotNull(result.response.getHeader("Set-Cookie")).substringAfter("gc_session=").substringBefore(';')
    }

    private fun call(method: String, path: String, cookie: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), URI.create(path)).cookie(Cookie("gc_session", cookie))
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    @Test
    fun `the owner has the environment's model, a USER has none and links their own`() {
        db.owner.truncateData(ALL_DATA_TABLES)
        db.owner.update("DELETE FROM auth_session")
        db.owner.update("DELETE FROM app_user WHERE id <> ?", db.ownerId())
        val userId = checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('env-user', ?, 'USER', now()) RETURNING id", Long::class.java,
                auth.hash("correct horse battery"),
            ),
        )
        // The setup list below is the one of an existing user with everything on (ADR 0033 E17: without a row the PENDING defaults hide GOAL and Mealie).
        db.owner.allFunctionsOn(userId)
        val owner = login("env-owner")
        val user = login("env-user")

        assertThat(JsonPath.read<String>(call("GET", "/api/coach/connection", owner).contentAsString, "$.managedBy")).isEqualTo("ENV")
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/integrations", owner).contentAsString, "$.coach.available")).isTrue()
        val ofUser = JsonPath.parse(call("GET", "/api/coach/connection", user).contentAsString)
        assertThat(ofUser.read<String>("$.provider")).isEqualTo("none")
        assertThat(ofUser.read<Any?>("$.managedBy")).isNull()
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/integrations", user).contentAsString, "$.coach.available")).isFalse()

        val profile = PROFILE.format(true)
        call("PUT", "/api/coach/profile", owner, profile)
        call("PUT", "/api/coach/profile", user, profile)
        assertThat(call("POST", "/api/coach/messages", owner, """{"text":"hoi"}""").status).isEqualTo(200)
        val denied = call("POST", "/api/coach/messages", user, """{"text":"hoi"}""")
        assertThat(denied.status).isEqualTo(503)
        assertThat(JsonPath.read<String>(denied.contentAsString, "$.code")).isEqualTo("COACH_UNAVAILABLE")
        // ADR 0043: the owner's environment model recorded the owner's call; the user without a model has no row and no cost.
        assertThat(db.owner.queryForObject("SELECT count(*) FROM coach_model_usage WHERE user_id = ?", Int::class.java, db.ownerId())).isPositive()
        assertThat(db.owner.queryForObject("SELECT count(*) FROM coach_model_usage WHERE user_id = ?", Int::class.java, userId)).isZero()
        assertThat(JsonPath.read<Any?>(call("GET", "/api/coach/connection", user).contentAsString, "$.cost")).isNull()
        // The user's setup lists COACH_MODEL as not done, and no COACH_ON.
        assertThat(JsonPath.read<List<String>>(call("GET", "/api/setup", user).contentAsString, "$.steps[*].id")).containsExactly("GARMIN_KEY", "GOAL", "MEALIE_TOKEN", "CALENDAR", "COACH_MODEL")
    }

    private companion object {
        val ips = AtomicInteger()
    }
}
