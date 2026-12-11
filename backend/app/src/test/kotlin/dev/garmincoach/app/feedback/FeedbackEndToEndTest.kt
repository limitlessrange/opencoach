package dev.garmincoach.app.feedback

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.auth.AuthService
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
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
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

private val github: WireMockServer by lazy { loopbackWireMock() }
private val NOW: Instant = Instant.parse("2026-12-04T10:00:00Z")
private const val PASSWORD = "correct horse battery"
private const val ADMIN = "fb-admin"
private const val MEMBER = "fb-member"
private const val TOKEN = "github_pat_FAKE_E2E_TOKEN_0123456789abcdef"
private const val ISSUES = "/repos/owner/name/issues"
private const val PUBLIC_URL = "https://garmin.example.org"

/**
 * ADR 0032 end to end (REST -> core -> Postgres, "GitHub" as WireMock; never the real API), with logins on: `GET`/`POST /api/feedback`, the issue that goes
 * out, the row that stays (no text), the screenshot (re-encoded JPEG without metadata, kept on the server), the daily limit, GitHub failures, the body
 * limit and the unchanged /api filter. The token appears in no response and no log line.
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=$ADMIN",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.feedback.github-token=$TOKEN",
        "garmincoach.feedback.github-repo=owner/name",
        "garmincoach.feedback.public-url=$PUBLIC_URL",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OutputCaptureExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, FeedbackEndToEndTest.TestConfig::class)
class FeedbackEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)
    }

    companion object {
        private val ips = AtomicInteger()

        @JvmStatic
        @DynamicPropertySource
        fun githubUrl(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.feedback.api-url") { github.loopbackUrl }
        }

        @JvmStatic
        @AfterAll
        fun stop() = github.stop()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var db: TestDatabase
    @Autowired lateinit var auth: AuthService

    private val json = JsonMapper.builder().build()
    private lateinit var adminCookie: String
    private lateinit var adminAppCookie: String
    private lateinit var memberCookie: String
    private var adminId = 0L
    private var memberId = 0L

    @BeforeEach
    fun setUp() {
        github.resetAll()
        github.stubFor(post(urlPathEqualTo(ISSUES)).willReturn(aResponse().withStatus(201).withBody("""{"number":42}""")))
        db.owner.update("DELETE FROM feedback")
        db.owner.update("DELETE FROM auth_session")
        adminId = db.ownerId()
        db.owner.update("DELETE FROM app_user WHERE id <> ?", adminId)
        memberId = checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, ?, 'USER', now()) RETURNING id",
                Long::class.java, MEMBER, auth.hash(PASSWORD),
            ),
        )
        adminCookie = login(ADMIN, "WEB")
        adminAppCookie = login(ADMIN, "APP")
        memberCookie = login(MEMBER, "APP")
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private fun login(username: String, client: String): String {
        val ip = "10.9.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"
        val result = mvc.perform(
            MockMvcRequestBuilders.post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).header("Origin", ALLOWED_ORIGIN)
                .content("""{"username":"$username","password":"$PASSWORD","client":"$client"}""")
                .with { it.also { r -> r.remoteAddr = ip } },
        ).andReturn()
        check(result.response.status in 200..299) { "login of $username: ${result.response.status}" }
        // A WEB login answers with the session cookie, an APP login with a bearer token in the body (ADR 0018).
        if (client == "APP") return "Bearer " + JsonPath.read<String>(result.response.contentAsString, "$.token")
        return checkNotNull(result.response.getHeader("Set-Cookie")).substringAfter("gc_session=").substringBefore(';')
    }

    private fun credential(request: MockHttpServletRequestBuilder, credential: String?) {
        when {
            credential == null -> Unit
            credential.startsWith("Bearer ") -> request.header("Authorization", credential)
            else -> request.cookie(Cookie("gc_session", credential))
        }
    }

    private fun get(path: String, cookie: String? = adminCookie): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.GET, path)
        credential(request, cookie)
        return mvc.perform(request).andReturn().response
    }

    private fun post(body: String, cookie: String? = adminCookie, origin: String? = ALLOWED_ORIGIN, type: MediaType = MediaType.APPLICATION_JSON): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.post("/api/feedback").contentType(type).content(body)
        if (origin != null) request.header("Origin", origin)
        credential(request, cookie)
        return mvc.perform(request).andReturn().response
    }

    private fun body(text: String? = "The week page is slow", page: String? = "week", appVersion: String? = "0.1.0 (1)", screenshot: ByteArray? = null, mime: String = "image/jpeg"): String =
        json.writeValueAsString(
            buildMap {
                put("text", text)
                put("page", page)
                put("appVersion", appVersion)
                if (screenshot != null) put("screenshot", mapOf("mimeType" to mime, "data" to FeedbackImages.base64(screenshot)))
            },
        )

    private fun code(response: MockHttpServletResponse): String = JsonPath.read(response.contentAsString, "$.code")

    private fun sent(): List<String> = github.findAll(postRequestedFor(urlPathEqualTo(ISSUES))).map { it.bodyAsString }

    private fun rowCount(user: Long): Long = checkNotNull(db.owner.queryForObject("SELECT count(*) FROM feedback WHERE user_id = ?", Long::class.java, user))

    // ------------------------------------------------------------------------------------------------ tests

    @Test
    fun `GET says available, screenshots and the daily limit`() {
        val response = get("/api/feedback")

        assertThat(response.status).isEqualTo(200)
        assertThat(JsonPath.read<Boolean>(response.contentAsString, "$.available")).isTrue()
        assertThat(JsonPath.read<Boolean>(response.contentAsString, "$.screenshots")).isTrue()
        assertThat(JsonPath.read<Int>(response.contentAsString, "$.dailyLimit")).isEqualTo(5)
    }

    @Test
    fun `204 creates one issue and one row with its number and no text`() {
        val text = "UNIQUE-TYPED-TEXT-7731 with an @mention"

        val response = post(body(text = text), cookie = adminAppCookie)

        assertThat(response.status).isEqualTo(204)
        assertThat(response.contentAsString).isEmpty()
        val issue = json.readTree(sent().single())
        assertThat(issue.get("title").asString()).isEqualTo("Feedback: " + text.replace("@m", "@​m"))
        assertThat(issue.get("labels").size()).isEqualTo(1)
        assertThat(issue.get("labels").get(0).asString()).isEqualTo("feedback")
        val issueBody = issue.get("body").asString()
        assertThat(issueBody).startsWith("```text\n$text\n```").contains("| From | `$ADMIN` |", "| Client | `app 0.1.0 (1)` |", "| Page | `week` |", "| Sent | 2026-12-04 10:00 UTC |", "| Screenshot | none |")
        // Nothing the person did not choose to send: no user id, no token, no cookie.
        assertThat(issueBody).doesNotContain(TOKEN, adminAppCookie, adminCookie, "user_id")
        assertThat(db.owner.queryForList("SELECT row_to_json(f)::text FROM feedback f", String::class.java).single())
            .contains("\"user_id\":$adminId", "\"issue_number\":42", "\"screenshot\":null").doesNotContain("UNIQUE-TYPED-TEXT", "mention")
        assertThat(rowCount(adminId)).isEqualTo(1)
    }

    @Test
    fun `the client of the session decides app or web in the issue`() {
        assertThat(post(body(appVersion = "3f2a9c1"), cookie = adminCookie).status).isEqualTo(204)

        assertThat(json.readTree(sent().single()).get("body").asString()).contains("| Client | `web 3f2a9c1` |")
    }

    @Test
    fun `a screenshot is stored as jpeg without exif and the issue links to it instead of carrying it`() {
        val original = FeedbackImages.jpegWithExif()
        assertThat(original.containsBytes("Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1))).describedAs("the fixture has Exif").isTrue()

        val response = post(body(screenshot = original))

        assertThat(response.status).isEqualTo(204)
        val stored = checkNotNull(db.owner.queryForObject("SELECT screenshot FROM feedback WHERE user_id = ?", ByteArray::class.java, adminId))
        assertThat(stored.take(3)).containsExactly(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
        assertThat(stored.containsBytes("Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1))).describedAs("no Exif in the stored bytes").isFalse()
        assertThat(stored.containsBytes(FeedbackImages.GPS_MARKER.toByteArray(Charsets.ISO_8859_1))).describedAs("no GPS marker").isFalse()
        val rowId = checkNotNull(db.owner.queryForObject("SELECT id::text FROM feedback WHERE user_id = ?", String::class.java, adminId))
        val sentBody = sent().single()
        assertThat(json.readTree(sentBody).get("body").asString())
            .contains("[open in OpenCoach]($PUBLIC_URL/settings/feedback/screenshot/$adminId/$rowId)", "deleted after 30 days")
        // GitHub never gets the image: not as base64, not as bytes.
        assertThat(sentBody).doesNotContain(FeedbackImages.base64(original).take(40), "/9j/")
        assertThat(sentBody.length).isLessThan(2000)
    }

    @Test
    fun `a png screenshot is accepted and stored as jpeg`() {
        assertThat(post(body(screenshot = FeedbackImages.png(), mime = "image/png")).status).isEqualTo(204)

        val stored = checkNotNull(db.owner.queryForObject("SELECT screenshot FROM feedback WHERE user_id = ?", ByteArray::class.java, adminId))
        assertThat(stored.take(2)).containsExactly(0xFF.toByte(), 0xD8.toByte())
    }

    @Test
    fun `github 503 answers 502 FEEDBACK_FAILED and leaves no row`(output: CapturedOutput) {
        github.stubFor(post(urlPathEqualTo(ISSUES)).willReturn(aResponse().withStatus(503).withBody("""{"message":"down"}""")))

        val response = post(body(screenshot = FeedbackImages.plainJpeg()))

        assertThat(response.status).isEqualTo(502)
        assertThat(code(response)).isEqualTo("FEEDBACK_FAILED")
        assertThat(rowCount(adminId)).isZero()
        assertThat(sent()).hasSize(1) // one attempt, no retry
        assertThat(response.contentAsString).doesNotContain(TOKEN, "The week page is slow")
        assertThat(output.all).contains("Feedback to GitHub failed: status 503").doesNotContain(TOKEN, "The week page is slow", ADMIN)
    }

    @Test
    fun `a failed send does not count towards the limit`() {
        github.stubFor(post(urlPathEqualTo(ISSUES)).willReturn(aResponse().withStatus(500)))
        repeat(6) { assertThat(post(body()).status).isEqualTo(502) }
        github.stubFor(post(urlPathEqualTo(ISSUES)).willReturn(aResponse().withStatus(201).withBody("""{"number":8}""")))

        assertThat(post(body()).status).isEqualTo(204)
    }

    @Test
    fun `the sixth answers 429 and makes no call`() {
        repeat(5) { assertThat(post(body()).status).describedAs("send ${it + 1}").isEqualTo(204) }
        assertThat(sent()).hasSize(5)

        val sixth = post(body())

        assertThat(sixth.status).isEqualTo(429)
        assertThat(code(sixth)).isEqualTo("FEEDBACK_DAILY_LIMIT")
        assertThat(sent()).describedAs("no call to GitHub for the sixth").hasSize(5)
        assertThat(rowCount(adminId)).isEqualTo(5)
        // The limit is per user: the other user's day is their own.
        assertThat(post(body(), cookie = memberCookie).status).isEqualTo(204)
    }

    @Test
    fun `two sends at once at limit minus one are one 204 and one 429 and five rows`() {
        // Several rounds: without the user's advisory lock the two counts overlap and both sends pass (ADR 0032 section 11.3).
        repeat(5) { round ->
            db.owner.update("DELETE FROM feedback WHERE user_id = ?", adminId)
            repeat(4) { db.owner.update("INSERT INTO feedback (user_id, id, created_at) VALUES (?, gen_random_uuid(), ?)", adminId, java.sql.Timestamp.from(NOW)) }
            val ready = java.util.concurrent.CountDownLatch(2)
            val go = java.util.concurrent.CountDownLatch(1)
            val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
            try {
                val results = List(2) {
                    pool.submit<Int> {
                        ready.countDown()
                        go.await()
                        post(body()).status
                    }
                }
                ready.await()
                go.countDown()
                val statuses = results.map { it.get(30, java.util.concurrent.TimeUnit.SECONDS) }

                assertThat(statuses).describedAs("round $round").containsExactlyInAnyOrder(204, 429)
                assertThat(rowCount(adminId)).describedAs("round $round").isEqualTo(5)
            } finally {
                pool.shutdownNow()
            }
        }
    }

    @Test
    fun `rows of yesterday's local day do not count`() {
        repeat(5) { db.owner.update("INSERT INTO feedback (user_id, id, created_at) VALUES (?, gen_random_uuid(), ?)", adminId, java.sql.Timestamp.from(NOW.minusSeconds(11 * 3600))) }

        assertThat(post(body()).status).describedAs("10:00 UTC today; those rows are from 23:00 yesterday").isEqualTo(204)
    }

    @Test
    fun `a blank text, a long text, a bad page or version and a bad screenshot are 400 and call nothing`() {
        val cases = listOf(
            body(text = "   ") to "INVALID_PARAMETER",
            body(text = "x".repeat(2001)) to "INVALID_PARAMETER",
            body(page = "Today/Herstel") to "INVALID_PARAMETER",
            body(appVersion = "1.0 <script>") to "INVALID_PARAMETER",
            body(screenshot = byteArrayOf(1, 2, 3)) to "PHOTO_INVALID",
            body(screenshot = FeedbackImages.png(), mime = "image/jpeg") to "PHOTO_INVALID",
        )
        for ((payload, expected) in cases) {
            val response = post(payload)
            assertThat(response.status).describedAs(expected).isEqualTo(400)
            assertThat(code(response)).isEqualTo(expected)
        }

        assertThat(sent()).isEmpty()
        assertThat(rowCount(adminId)).isZero()
    }

    @Test
    fun `a body over 2_5 MB answers 400 PHOTO_INVALID`() {
        val huge = body(text = "x") .dropLast(1) + ""","filler":"${"a".repeat(2_600_000)}"}"""

        val response = post(huge)

        assertThat(response.status).isEqualTo(400)
        assertThat(code(response)).isEqualTo("PHOTO_INVALID")
        assertThat(sent()).isEmpty()
    }

    @Test
    fun `no session is 401, a missing Origin is 403, a form body is 415`() {
        assertThat(post(body(), cookie = null).status).isEqualTo(401)
        assertThat(get("/api/feedback", cookie = null).status).isEqualTo(401)
        assertThat(post(body(), origin = null).status).isEqualTo(403)
        assertThat(post(body(), origin = "https://evil.example").status).isEqualTo(403)
        assertThat(post("text=hello", type = MediaType.APPLICATION_FORM_URLENCODED).status).isEqualTo(415)

        assertThat(sent()).isEmpty()
        assertThat(rowCount(adminId)).isZero()
    }

    @Test
    fun `an unreadable body is 400 and the token appears in no response and no log line`(output: CapturedOutput) {
        val responses = listOf(post("not json"), post(body()), get("/api/feedback"))

        assertThat(responses.map { it.status }).containsExactly(400, 204, 200)
        for (response in responses) assertThat(response.contentAsString + response.headerNames.joinToString { response.getHeader(it).orEmpty() }).doesNotContain(TOKEN)
        assertThat(output.all).doesNotContain(TOKEN, "github_pat_FAKE")
    }
}
