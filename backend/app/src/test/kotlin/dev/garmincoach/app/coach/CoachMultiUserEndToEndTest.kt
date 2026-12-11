package dev.garmincoach.app.coach

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.auth.AuthService
import dev.garmincoach.app.connection.UserKeyStore
import dev.garmincoach.app.persistence.JdbcCoachConnectionRepository
import dev.garmincoach.app.persistence.JdbcCoachMessageRepository
import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.ALL_DATA_TABLES
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.allFunctionsOn
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.restoreBootstrapState
import dev.garmincoach.app.support.truncateData
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.ChatKind
import dev.garmincoach.core.port.CoachReplyDraft
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.dao.DataAccessException
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.springframework.beans.factory.annotation.Qualifier

private const val PASSWORD = "correct horse battery"
private const val KEY_A = "MODEL-KEY-OF-A-5a1e90"
private const val KEY_B = "MODEL-KEY-OF-B-c2d7f4"

private val server: WireMockServer by lazy { loopbackWireMock() }

/**
 * ADR 0021 R16 with auth ON and two real logins: A (the admin, the owner) and B (a USER). Each user's model connection and
 * conversation are their own: B without a connection gets COACH_UNAVAILABLE while A's exists, and A's key is never sent
 * for B. Row-level security holds for `coach_connection` and `coach_message`. The admin endpoints answer a USER 403, and
 * the first-time setup lists the steps of R16.6 for each role.
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=coach-a",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.integrations.fetch-timeout=1s",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class, CoachMultiUserEndToEndTest.TestBeans::class)
@NoOwnerScope
class CoachMultiUserEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun fixedClock() = MutableClock(Instant.parse("2026-11-29T10:00:00Z"))

        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), keyFile)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var db: TestDatabase
    @Autowired lateinit var auth: AuthService
    @Autowired lateinit var keys: UserKeyStore
    @Autowired lateinit var connections: JdbcCoachConnectionRepository
    @Autowired lateinit var messages: JdbcCoachMessageRepository
    @Autowired @Qualifier("integrationsExecutor") lateinit var integrations: ExecutorService

    private var a = 0L
    private var b = 0L
    private lateinit var cookieA: String
    private lateinit var cookieB: String

    /** The context is cached: hand the owner back as the bootstrap made them to whatever class runs next in it. */
    @AfterEach
    fun restoreOwner() {
        db.owner.restoreBootstrapState()
    }

    @BeforeEach
    fun users() {
        server.resetAll()
        db.owner.truncateData(ALL_DATA_TABLES + "server_setting")
        db.owner.update("DELETE FROM auth_session")
        a = db.ownerId()
        db.owner.update("DELETE FROM app_user WHERE id <> ?", a)
        b = checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('coach-b', ?, 'USER', now()) RETURNING id", Long::class.java, auth.hash(PASSWORD),
            ),
        )
        keyDir.toFile().listFiles()?.filter { it.name != "garmin" }?.forEach { it.deleteRecursively() }
        keys.store(UserId(a)).store("GARMIN-KEY-OF-A")
        keys.keyChanged(UserId(a))
        cookieA = login("coach-a")
        cookieB = login("coach-b")
    }

    private fun login(username: String): String {
        val ip = "10.8.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"
        val result = mvc.perform(
            MockMvcRequestBuilders.post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).header("Origin", ALLOWED_ORIGIN)
                .content("""{"username":"$username","password":"$PASSWORD","client":"WEB"}""").with { it.also { r -> r.remoteAddr = ip } },
        ).andReturn()
        check(result.response.status in 200..299) { "login of $username: ${result.response.status}" }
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

    private fun code(r: MockHttpServletResponse): String = JsonPath.read(r.contentAsString, "$.code")

    private fun stubModelServer() {
        server.stubFor(get(urlPathEqualTo("/v1/models")).willReturn(aResponse().withBody("""{"data":[]}""")))
        server.stubFor(
            post(urlPathEqualTo("/v1/chat/completions")).willReturn(aResponse().withBody("""{"choices":[{"message":{"role":"assistant","content":"Antwoord van het model."},"finish_reason":"stop"}]}""")),
        )
    }

    private fun link(cookie: String, key: String) {
        val r = call(
            "PUT", "/api/coach/connection", cookie,
            """{"provider":"openai-compatible","baseUrl":"${server.loopbackUrl}/v1/","model":"m","providerName":"Test","apiKey":"$key","structuredOutput":true}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun enableCoach(cookie: String) {
        val r = call(
            "PUT", "/api/coach/profile", cookie,
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    private fun steps(cookie: String): Map<String, Boolean> {
        val r = call("GET", "/api/setup", cookie)
        assertThat(r.status).isEqualTo(200)
        val ids = JsonPath.read<List<String>>(r.contentAsString, "$.steps[*].id")
        val done = JsonPath.read<List<Boolean>>(r.contentAsString, "$.steps[*].done")
        return ids.zip(done).toMap(LinkedHashMap())
    }

    // ------------------------------------------------------------------------------------------------ own connection

    @Test
    fun `the daily note endpoint returns each user only their own note, with each user's own model available`() {
        stubModelServer()
        link(cookieA, KEY_A)
        link(cookieB, KEY_B)
        enableCoach(cookieA)
        enableCoach(cookieB)
        for ((user, text) in listOf(a to "Notitie van A.", b to "Notitie van B.")) {
            db.owner.update(
                "INSERT INTO coach_daily_note (user_id, note_date, part_of_day, status, text, written_at) VALUES (?, '2026-11-29', 'MORNING', 'READY', ?, '2026-11-29T08:00:00Z')",
                user, text,
            )
        }

        val ofA = call("GET", "/api/coach/note", cookieA)
        val ofB = call("GET", "/api/coach/note", cookieB)

        assertThat(JsonPath.read<String>(ofA.contentAsString, "$.text")).isEqualTo("Notitie van A.")
        assertThat(JsonPath.read<String>(ofB.contentAsString, "$.text")).isEqualTo("Notitie van B.")
        assertThat(ofA.contentAsString).doesNotContain("van B")
        assertThat(ofB.contentAsString).doesNotContain("van A")
        server.verify(0, postRequestedFor(urlPathEqualTo("/v1/chat/completions")))
    }

    @Test
    fun `B without a connection gets COACH_UNAVAILABLE while A's exists, and A's key is never sent for B`() {
        stubModelServer()
        link(cookieA, KEY_A)
        enableCoach(cookieA)
        enableCoach(cookieB)

        val ofA = call("POST", "/api/coach/messages", cookieA, """{"text":"vraag van A"}""")
        assertThat(ofA.status).describedAs(ofA.contentAsString).isEqualTo(200)
        server.verify(1, postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withHeader("Authorization", equalTo("Bearer $KEY_A")))

        val ofB = call("POST", "/api/coach/messages", cookieB, """{"text":"vraag van B"}""")
        assertThat(ofB.status).isEqualTo(503)
        assertThat(code(ofB)).isEqualTo("COACH_UNAVAILABLE")
        server.verify(1, postRequestedFor(urlPathEqualTo("/v1/chat/completions"))) // still only A's call
        assertThat(db.owner.queryForObject("SELECT count(*) FROM coach_message WHERE user_id = ?", Int::class.java, b)).isZero()

        // B's status is B's own: nothing linked, A's name is not shown.
        val statusB = JsonPath.parse(call("GET", "/api/integrations", cookieB).contentAsString)
        assertThat(statusB.read<String>("$.coach.provider")).isEqualTo("none")
        assertThat(statusB.read<Boolean>("$.coach.available")).isFalse()
        assertThat(statusB.read<Any?>("$.coach.providerName")).isNull()
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/integrations", cookieA).contentAsString, "$.coach.available")).isTrue()
    }

    @Test
    fun `each user reads, links and unlinks their own connection and conversation`() {
        stubModelServer()
        link(cookieA, KEY_A)
        link(cookieB, KEY_B)
        enableCoach(cookieA)
        enableCoach(cookieB)
        call("POST", "/api/coach/messages", cookieA, """{"text":"geheim van A"}""")
        call("POST", "/api/coach/messages", cookieB, """{"text":"geheim van B"}""")

        server.verify(1, postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withHeader("Authorization", equalTo("Bearer $KEY_A")))
        server.verify(1, postRequestedFor(urlPathEqualTo("/v1/chat/completions")).withHeader("Authorization", equalTo("Bearer $KEY_B")))
        assertThat(call("GET", "/api/coach/messages", cookieA).contentAsString).contains("geheim van A").doesNotContain("geheim van B")
        assertThat(call("GET", "/api/coach/messages", cookieB).contentAsString).contains("geheim van B").doesNotContain("geheim van A")

        assertThat(call("DELETE", "/api/coach/connection", cookieB).status).isEqualTo(204)
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/connection", cookieB).contentAsString, "$.provider")).isEqualTo("none")
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/connection", cookieA).contentAsString, "$.provider")).isEqualTo("openai-compatible")
        assertThat(db.owner.queryForObject("SELECT count(*) FROM integration_secret WHERE user_id = ? AND kind = 'COACH_KEY'", Int::class.java, a)).isEqualTo(1)
        assertThat(db.owner.queryForObject("SELECT count(*) FROM integration_secret WHERE user_id = ? AND kind = 'COACH_KEY'", Int::class.java, b)).isZero()
    }

    @Test
    fun `row-level security hides another user's connection and conversation and refuses a write for them`() {
        stubModelServer()
        link(cookieB, KEY_B)
        UserScope.run(b) { messages.appendTurn(UserId(b), "B's question", CoachReplyDraft("B's answer", ChatKind.TEXT, emptyList()), Instant.parse("2026-11-29T10:00:00Z")) }

        UserScope.run(a) {
            assertThat(connections.find(UserId(b))).describedAs("B's connection as A").isNull()
            assertThat(messages.recent(UserId(b), 10)).describedAs("B's messages as A").isEmpty()
            assertThat(messages.countUserMessages(UserId(b), Instant.EPOCH, Instant.parse("2027-01-01T00:00:00Z"))).isZero()
            assertThatThrownBy {
                messages.appendTurn(UserId(b), "planted", CoachReplyDraft("planted", ChatKind.TEXT, emptyList()), Instant.parse("2026-11-29T10:00:00Z"))
            }.isInstanceOf(DataAccessException::class.java)
        }
        UserScope.run(b) {
            assertThat(connections.find(UserId(b))).isNotNull()
            assertThat(messages.recent(UserId(b), 10).map { it.text }).containsExactly("B's question", "B's answer")
        }
        assertThat(db.owner.queryForObject("SELECT count(*) FROM coach_message WHERE text = 'planted'", Int::class.java)).isZero()
    }

    // ------------------------------------------------------------------------------------------------ admin

    @Test
    fun `the admin endpoints answer a USER 403 ADMIN_REQUIRED and change nothing, an ADMIN reads and sets the Mealie address`() {
        assertThat(call("GET", "/api/admin/setup", cookieB).also { assertThat(code(it)).isEqualTo("ADMIN_REQUIRED") }.status).isEqualTo(403)
        val put = call("PUT", "/api/admin/mealie", cookieB, """{"defaultUrl":"http://mealie.example:9000"}""")
        assertThat(put.status).isEqualTo(403)
        assertThat(code(put)).isEqualTo("ADMIN_REQUIRED")
        assertThat(db.owner.queryForObject("SELECT count(*) FROM server_setting", Int::class.java)).isZero()

        val empty = JsonPath.parse(call("GET", "/api/admin/setup", cookieA).contentAsString)
        assertThat(empty.read<Map<String, Any?>>("$")).containsOnlyKeys("mealie")
        assertThat(empty.read<Map<String, Any?>>("$.mealie")).containsOnlyKeys("defaultUrl", "managedBy")
        assertThat(empty.read<Any?>("$.mealie.defaultUrl")).isNull()
        assertThat(empty.read<Any?>("$.mealie.managedBy")).isNull()

        val saved = call("PUT", "/api/admin/mealie", cookieA, """{"defaultUrl":"${server.loopbackUrl}/"}""")
        assertThat(saved.status).describedAs(saved.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(saved.contentAsString, "$.mealie.defaultUrl")).isEqualTo(server.loopbackUrl)
        assertThat(JsonPath.read<String>(saved.contentAsString, "$.mealie.managedBy")).isEqualTo("UI")
        // Every user's integrations now offer it as the default, without a restart.
        assertThat(JsonPath.read<String>(call("GET", "/api/integrations", cookieB).contentAsString, "$.mealie.baseUrl")).isEqualTo(server.loopbackUrl)

        assertThat(call("PUT", "/api/admin/mealie", cookieA, """{"defaultUrl":null}""").status).isEqualTo(200)
        assertThat(JsonPath.read<Any?>(call("GET", "/api/admin/setup", cookieA).contentAsString, "$.mealie.defaultUrl")).isNull()
        assertThat(JsonPath.read<Any?>(call("GET", "/api/integrations", cookieB).contentAsString, "$.mealie.baseUrl")).isNull()
    }

    @Test
    fun `a bad Mealie address is 400 INVALID_URL and the stored one stays`() {
        call("PUT", "/api/admin/mealie", cookieA, """{"defaultUrl":"http://mealie.example:9000"}""")

        for (bad in listOf("ftp://mealie.example", "no url", "http://u:p@mealie.example", "http://169.254.169.254/")) {
            val r = call("PUT", "/api/admin/mealie", cookieA, """{"defaultUrl":"$bad"}""")
            assertThat(r.status).describedAs(bad).isEqualTo(400)
            assertThat(code(r)).isEqualTo("INVALID_URL")
        }
        assertThat(JsonPath.read<String>(call("GET", "/api/admin/setup", cookieA).contentAsString, "$.mealie.defaultUrl")).isEqualTo("http://mealie.example:9000")
    }

    // ------------------------------------------------------------------------------------------------ setup

    @Test
    fun `the setup steps of an ADMIN and a USER follow R16_6, COACH_ON only with a linked model, done from the existing state`() {
        stubModelServer()
        // This test is about the no-row state: A (the owner) starts without the bootstrap rows that truncateData restores.
        db.owner.update("DELETE FROM user_onboarding WHERE user_id = ?", a)
        db.owner.update("DELETE FROM user_functions WHERE user_id = ?", a)
        // ADR 0033 E17: without a user_functions row the live defaults apply: A (CONNECTED, no Garmin food or weigh-ins) and B (PENDING)
        // both have Eten and Gewicht off, so GOAL and the Mealie steps are not listed (section 3.3).
        assertThat(steps(cookieA)).containsExactly(entry("GARMIN_KEY", true), entry("CALENDAR", false), entry("COACH_MODEL", false))
        assertThat(steps(cookieB)).containsExactly(entry("GARMIN_KEY", false), entry("CALENDAR", false), entry("COACH_MODEL", false))
        // From here everything is on, as for every existing user (V46): the steps of R16_6.
        db.owner.allFunctionsOn(a)
        db.owner.allFunctionsOn(b)
        assertThat(steps(cookieA)).containsExactly(
            entry("GARMIN_KEY", true), entry("GOAL", false), entry("MEALIE_SERVER", false), entry("MEALIE_TOKEN", false), entry("CALENDAR", false), entry("COACH_MODEL", false),
        )
        assertThat(steps(cookieB)).containsExactly(entry("GARMIN_KEY", false), entry("GOAL", false), entry("MEALIE_TOKEN", false), entry("CALENDAR", false), entry("COACH_MODEL", false))
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/setup", cookieA).contentAsString, "$.show")).isTrue()

        call("PUT", "/api/admin/mealie", cookieA, """{"defaultUrl":"${server.loopbackUrl}"}""")
        server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withBody("{}")))
        server.stubFor(get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withBody("""{"total_pages":1,"items":[]}""")))
        assertThat(call("PUT", "/api/integrations/mealie", cookieA, """{"baseUrl":null,"token":"mealie-token-a"}""").status).isEqualTo(200)
        integrations.submit {}.get(30, TimeUnit.SECONDS)
        link(cookieA, KEY_A)

        assertThat(steps(cookieA)).containsExactly(
            entry("GARMIN_KEY", true), entry("GOAL", false), entry("MEALIE_SERVER", true), entry("MEALIE_TOKEN", true), entry("CALENDAR", false), entry("COACH_MODEL", true), entry("COACH_ON", false),
        )
        enableCoach(cookieA)
        assertThat(steps(cookieA)["COACH_ON"]).isTrue()
        assertThat(steps(cookieA)["GOAL"]).describedAs("enabling the coach does not choose a direction (ADR 0022 F23)").isFalse()
        // GOAL is done once the person chooses lose, maintain or gain (the step is for everyone, coach on or off).
        val chosen = call(
            "PUT", "/api/coach/profile", cookieA,
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl","weightDirection":"GAIN"}""",
        )
        assertThat(chosen.status).describedAs(chosen.contentAsString).isEqualTo(200)
        assertThat(steps(cookieA)["GOAL"]).isTrue()
        // B is untouched by what A did.
        assertThat(steps(cookieB)).containsExactly(entry("GARMIN_KEY", false), entry("GOAL", false), entry("MEALIE_TOKEN", false), entry("CALENDAR", false), entry("COACH_MODEL", false))
    }

    @Test
    fun `dismissing the setup hides it for that user only, and it hides itself when every step is done`() {
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/setup", cookieB).contentAsString, "$.show")).isTrue()

        assertThat(call("POST", "/api/setup/dismiss", cookieB).status).isEqualTo(204)

        assertThat(JsonPath.read<Boolean>(call("GET", "/api/setup", cookieB).contentAsString, "$.show")).isFalse()
        assertThat(JsonPath.read<Boolean>(call("GET", "/api/setup", cookieA).contentAsString, "$.show")).isTrue()
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile", cookieB).contentAsString, "$.setupDismissedAt")).isEqualTo("2026-11-29T10:00:00Z")
        assertThat(JsonPath.read<Any?>(call("GET", "/api/coach/profile", cookieA).contentAsString, "$.setupDismissedAt")).isNull()
        // Dismissing again changes nothing harmful, and saving the profile keeps the dismissal (it is read-only for PUT).
        assertThat(call("POST", "/api/setup/dismiss", cookieB).status).isEqualTo(204)
        enableCoach(cookieB)
        assertThat(JsonPath.read<String>(call("GET", "/api/coach/profile", cookieB).contentAsString, "$.setupDismissedAt")).isEqualTo("2026-11-29T10:00:00Z")
    }

    private fun entry(id: String, done: Boolean) = java.util.AbstractMap.SimpleEntry(id, done)

    companion object {
        private val ips = AtomicInteger()
        private val keyDir: Path = Files.createTempDirectory("garmincoach-coach-multiuser-key")
        private val keyFile: Path = keyDir.resolve("garmin").resolve("key")
    }
}
