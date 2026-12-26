package dev.opencoach.app.auth

import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse battery"

/**
 * ADR 0049 section 3.2 and 3.4 end to end against real Postgres: the list of a person's devices, ending one, ending all
 * the others, the label a web session gets from its User-Agent. The key set of an item is the ADR's fixture.
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=alex",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, SessionsEndToEndTest.TestBeans::class)
class SessionsEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun movableClock() = clock

        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), keyFile)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var service: AuthService

    private val jdbc: JdbcTemplate get() = postgres.owner
    private val json = JsonMapper.builder().build()
    private val fixture = json.readTree(Files.readString(Path.of("../../docs/adr/0049-fixtures/sessions.json")))
    private val start = Instant.parse("2026-03-15T10:00:00Z")
    private val passwordHash: String by lazy { service.hash(PASSWORD) }

    @BeforeEach
    fun reset() {
        clock.now = start
        jdbc.update("DELETE FROM auth_session")
        jdbc.update("UPDATE app_user SET password_hash = ?, disabled_at = NULL WHERE username = 'alex'", passwordHash)
        jdbc.update("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('bert', ?, 'USER', now()) ON CONFLICT DO NOTHING", passwordHash)
    }

    private fun freshIp() = "10.7.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"

    private fun MockHttpServletRequestDsl.fromIp(ip: String) {
        with { it.also { r -> r.remoteAddr = ip } }
    }

    private fun login(username: String = "alex", client: String = "WEB", label: String? = null, userAgent: String? = null): MvcResult =
        mvc.post("/api/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            if (userAgent != null) header("User-Agent", userAgent)
            content = buildString {
                append("""{"username":"$username","password":"$PASSWORD","client":"$client"""")
                if (label != null) append(""","label":"$label"""")
                append("}")
            }
            fromIp(freshIp())
        }.andReturn()

    private fun MvcResult.cookie(): String = response.getHeader("Set-Cookie")!!.substringAfter("gc_session=").substringBefore(';')
    private fun MvcResult.token(): String = Regex(""""token":"([^"]+)"""").find(response.contentAsString)!!.groupValues[1]

    private fun webCookie(userAgent: String? = null, label: String? = null, username: String = "alex") = login(username, "WEB", label, userAgent).cookie()
    private fun appToken(label: String? = null) = login("alex", "APP", label).token()

    private fun list(cookie: String? = null, bearer: String? = null): MvcResult = mvc.get("/api/auth/sessions") {
        if (cookie != null) cookie(Cookie("gc_session", cookie))
        if (bearer != null) header("Authorization", "Bearer $bearer")
        fromIp(freshIp())
    }.andReturn()

    private fun end(id: Any, cookie: String? = null, bearer: String? = null): MvcResult = mvc.delete("/api/auth/sessions/$id") {
        header("Origin", ALLOWED_ORIGIN)
        if (cookie != null) cookie(Cookie("gc_session", cookie))
        if (bearer != null) header("Authorization", "Bearer $bearer")
        fromIp(freshIp())
    }.andReturn()

    private fun endOthers(cookie: String? = null, bearer: String? = null): MvcResult = mvc.post("/api/auth/sessions/end-others") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        if (cookie != null) cookie(Cookie("gc_session", cookie))
        if (bearer != null) header("Authorization", "Bearer $bearer")
        fromIp(freshIp())
    }.andReturn()

    private fun sessionsOf(result: MvcResult): List<JsonNode> = json.readTree(result.response.contentAsString).get("sessions").toList()

    private fun idOf(username: String, label: String): Long =
        jdbc.queryForObject("SELECT s.id FROM auth_session s JOIN app_user u ON u.id = s.user_id WHERE u.username = ? AND s.label = ?", Long::class.java, username, label)!!

    @Test
    fun `the list names the current device first, then the others by last use and id, and leaves out an expired one`() {
        val current = webCookie(userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15")
        val phone = appToken(label = "iPhone")
        val windows = webCookie(label = "Chrome · Windows")
        val old = webCookie(label = "Old one")
        val oldId = idOf("alex", "Old one")
        val phoneId = idOf("alex", "iPhone")
        val windowsId = idOf("alex", "Chrome · Windows")
        jdbc.update("UPDATE auth_session SET last_used_at = ? WHERE id = ?", java.sql.Timestamp.from(start.plusSeconds(600)), phoneId)
        jdbc.update("UPDATE auth_session SET last_used_at = ? WHERE id = ?", java.sql.Timestamp.from(start.plusSeconds(300)), windowsId)
        jdbc.update("UPDATE auth_session SET last_used_at = ? WHERE id = ?", java.sql.Timestamp.from(start.plusSeconds(300)), oldId)
        // the fourth one is past its end
        jdbc.update("UPDATE auth_session SET expires_at = ? WHERE id = ?", java.sql.Timestamp.from(start.minusSeconds(1)), oldId)
        check(old.isNotEmpty() && phone.isNotEmpty() && windows.isNotEmpty())

        val result = list(cookie = current)
        assertThat(result.response.status).isEqualTo(200)
        val sessions = sessionsOf(result)
        assertThat(sessions.map { it.get("label").let { l -> if (l.isNull) null else l.asString() } })
            .containsExactly("Safari · Mac", "iPhone", "Chrome · Windows")
        assertThat(sessions.map { it.get("current").asBoolean() }).containsExactly(true, false, false)
        assertThat(sessions.map { it.get("client").asString() }).containsExactly("WEB", "APP", "WEB")
    }

    @Test
    fun `an item has exactly the keys of the fixture and the list holds nothing of anyone else`() {
        val cookie = webCookie()
        webCookie(username = "bert")
        val result = list(cookie = cookie)
        val sessions = sessionsOf(result)
        assertThat(sessions).hasSize(1)
        val expectedKeys = fixture.get("onlyThis").get("sessions").get(0).propertyNames().toSet()
        assertThat(sessions.single().propertyNames().toSet()).isEqualTo(expectedKeys)
        assertThat(result.response.contentAsString).doesNotContain("token", "sha256", "bert")
    }

    @Test
    fun `a web login names the device from the User-Agent, a label sent by the client wins, an app session without one has none`() {
        webCookie(userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36 Edg/140.0.0.0")
        webCookie(userAgent = "Mozilla/5.0 (Windows NT 10.0) Chrome/140.0.0.0", label = "My laptop")
        val app = appToken()
        webCookie(userAgent = "curl/8.7.1")
        val labels = jdbc.queryForList("SELECT label FROM auth_session ORDER BY id").map { it["label"] }
        assertThat(labels).containsExactly("Edge · Windows", "My laptop", null, null)
        assertThat(sessionsOf(list(bearer = app)).map { it.get("client").asString() }).containsExactlyInAnyOrder("WEB", "WEB", "APP", "WEB")
    }

    @Test
    fun `ending another device takes effect at once, ending the current one is 409 and another person's id is 404`() {
        val current = webCookie()
        val phone = appToken(label = "iPhone")
        val phoneId = idOf("alex", "iPhone")
        val bertCookie = webCookie(username = "bert", label = "Bert's")
        val bertId = idOf("bert", "Bert's")
        val currentId = jdbc.queryForObject("SELECT id FROM auth_session WHERE label IS NULL AND client = 'WEB' AND user_id = (SELECT id FROM app_user WHERE username = 'alex')", Long::class.java)!!

        assertThat(end(currentId, cookie = current).response.status).isEqualTo(409)
        assertThat(end(currentId, cookie = current).response.contentAsString).contains("SESSION_IS_CURRENT")
        assertThat(end(bertId, cookie = current).response.status).isEqualTo(404)
        assertThat(end(bertId, cookie = current).response.contentAsString).contains("SESSION_NOT_FOUND")
        assertThat(end(999_999_999L, cookie = current).response.status).isEqualTo(404)
        assertThat(end("not-a-number", cookie = current).response.status).isEqualTo(404)
        assertThat(list(cookie = bertCookie).response.status).isEqualTo(200)
        assertThat(sessionsOf(list(cookie = bertCookie))).hasSize(1)

        assertThat(list(bearer = phone).response.status).isEqualTo(200)
        assertThat(end(phoneId, cookie = current).response.status).isEqualTo(204)
        assertThat(list(bearer = phone).response.status).isEqualTo(401)
        assertThat(sessionsOf(list(cookie = current))).hasSize(1)
        assertThat(end(phoneId, cookie = current).response.status).isEqualTo(404)
    }

    @Test
    fun `ending the others keeps the current device and the sessions of other people`() {
        val current = webCookie()
        val phone = appToken(label = "iPhone")
        val other = webCookie(label = "Other")
        val bert = webCookie(username = "bert")

        assertThat(endOthers(cookie = current).response.status).isEqualTo(204)

        assertThat(list(bearer = phone).response.status).isEqualTo(401)
        assertThat(list(cookie = other).response.status).isEqualTo(401)
        assertThat(sessionsOf(list(cookie = current))).hasSize(1)
        assertThat(sessionsOf(list(cookie = bert))).hasSize(1)
        assertThat(endOthers(cookie = current).response.status).isEqualTo(204)
        assertThat(sessionsOf(list(cookie = current))).hasSize(1)
    }

    @Test
    fun `without a session all three answer 401`() {
        assertThat(list().response.status).isEqualTo(401)
        assertThat(end(1).response.status).isEqualTo(401)
        assertThat(endOthers().response.status).isEqualTo(401)
    }

    companion object {
        private val ips = AtomicInteger()
        private val clock = MutableClock(Instant.parse("2026-03-15T10:00:00Z"))
        private val keyDir: Path = Files.createTempDirectory("garmincoach-sessions-key")
        private val keyFile: Path = keyDir.resolve("garmin").resolve("key")
    }
}
