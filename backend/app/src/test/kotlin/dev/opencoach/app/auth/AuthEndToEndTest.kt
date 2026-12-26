package dev.opencoach.app.auth

import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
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
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import org.springframework.test.web.servlet.request
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse battery"
private const val NEW_PASSWORD = "another long password"

/**
 * ADR 0018 end to end: login, cookie and bearer sessions, enforcement on every `/api` endpoint, throttling and the
 * leak checks, against real Postgres. The clock is movable; each request uses its own client IP unless a test
 * is about the IP. No test reaches Garmin, and the key file is a temp file (no real key is ever touched).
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
        "logging.level.dev.opencoach=DEBUG",
        "logging.level.org.springframework.web=DEBUG",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, AuthEndToEndTest.TestBeans::class)
@ExtendWith(OutputCaptureExtension::class)
class AuthEndToEndTest {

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

    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    @Autowired lateinit var service: AuthService
    @Autowired @Qualifier("requestMappingHandlerMapping") lateinit var mappings: RequestMappingHandlerMapping

    private val start = Instant.parse("2026-03-15T10:00:00Z")

    @BeforeEach
    fun reset() {
        clock.now = start
        jdbc.update("DELETE FROM auth_session")
        jdbc.update("UPDATE app_user SET password_hash = ?, disabled_at = NULL WHERE username = 'alex'", passwordHash)
    }

    private val passwordHash: String by lazy { service.hash(PASSWORD) }

    private fun freshIp() = "10.1.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"

    private fun MockHttpServletRequestDsl.fromIp(ip: String) {
        with { it.also { r -> r.remoteAddr = ip } }
    }

    private fun MockMvc.login(
        username: String = "alex", password: String = PASSWORD, client: String? = "WEB", ip: String = freshIp(), label: String? = null,
    ): MvcResult = post("/api/auth/login") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = buildString {
            append("""{"username":"$username","password":"$password"""")
            if (client != null) append(""","client":"$client"""")
            if (label != null) append(""","label":"$label"""")
            append("}")
        }
        fromIp(ip)
    }.andReturn()

    private fun MvcResult.cookieToken(): String =
        response.getHeader("Set-Cookie")!!.substringAfter("gc_session=").substringBefore(';')

    private fun MvcResult.appToken(): String = Regex(""""token":"([^"]+)"""").find(response.contentAsString)!!.groupValues[1]

    private fun webToken() = mvc.login().cookieToken()
    private fun appToken() = mvc.login(client = "APP").appToken()

    private fun MockMvc.getHome(cookie: String? = null, bearer: String? = null): MvcResult = get("/api/home") {
        if (cookie != null) cookie(Cookie("gc_session", cookie))
        if (bearer != null) header("Authorization", "Bearer $bearer")
        fromIp(freshIp())
    }.andReturn()

    private fun MockMvc.postJson(path: String, cookie: String? = null, bearer: String? = null, body: String? = null): MvcResult =
        post(path) {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            if (body != null) content = body
            if (cookie != null) cookie(Cookie("gc_session", cookie))
            if (bearer != null) header("Authorization", "Bearer $bearer")
            fromIp(freshIp())
        }.andReturn()

    private fun MockMvc.changePassword(cookie: String, current: String, new: String): MvcResult = put("/api/auth/password") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = """{"currentPassword":"$current","newPassword":"$new"}"""
        cookie(Cookie("gc_session", cookie))
        fromIp(freshIp())
    }.andReturn()

    private fun MvcResult.status() = response.status
    private fun MvcResult.code() = Regex(""""code":"([A-Z_]+)"""").find(response.contentAsString)?.groupValues?.get(1)

    // --- enforcement ---

    @Test
    @Tag("guard")
    fun `every existing api endpoint answers 401 UNAUTHENTICATED without a session`() {
        val endpoints = apiEndpoints()
        assertThat(endpoints.size).describedAs("endpoints found: $endpoints").isGreaterThan(40)
        for ((path, method) in endpoints) {
            val result = mvc.request(method, path) {
                contentType = MediaType.APPLICATION_JSON
                header("Origin", ALLOWED_ORIGIN)
                content = "{}"
                fromIp(freshIp())
            }.andReturn()
            assertThat(result.status()).describedAs("$method $path").isEqualTo(401)
            assertThat(result.code()).describedAs("$method $path").isEqualTo("UNAUTHENTICATED")
            assertThat(result.response.contentType).startsWith("application/problem+json")
        }
    }

    @Test
    fun `the 401 body has exactly the contract shape`() {
        val result = mvc.getHome()
        assertThat(result.status()).isEqualTo(401)
        assertThat(result.response.contentAsString)
            .isEqualTo("""{"type":"about:blank","title":"Unauthorized","status":401,"code":"UNAUTHENTICATED"}""")
    }

    @Test
    @Tag("guard")
    fun `every read endpoint lets a valid cookie or bearer token through`() {
        val cookie = webToken()
        val bearer = appToken()
        val reads = apiEndpoints().filter { it.second == HttpMethod.GET && !it.first.startsWith("/api/auth/") }
        assertThat(reads).isNotEmpty()
        for ((path, _) in reads) {
            for ((how, result) in listOf(
                "cookie" to mvc.get(path) { cookie(Cookie("gc_session", cookie)); fromIp(freshIp()) }.andReturn(),
                "bearer" to mvc.get(path) { header("Authorization", "Bearer $bearer"); fromIp(freshIp()) }.andReturn(),
            )) {
                assertThat(result.status()).describedAs("GET $path with $how").isNotIn(401, 403)
            }
        }
        assertThat(mvc.getHome(cookie = cookie).status()).isEqualTo(200)
        assertThat(mvc.getHome(bearer = bearer).status()).isEqualTo(200)
    }

    @Test
    fun `the Host and Origin rules run before authentication`() {
        val noOrigin = mvc.post("/api/sync/run") { contentType = MediaType.APPLICATION_JSON; content = "{}" }.andReturn()
        assertThat(noOrigin.status()).isEqualTo(403)
        assertThat(noOrigin.code()).isEqualTo("ORIGIN_NOT_ALLOWED")
        val badHost = mvc.get("/api/home") { header("Host", "evil.example") }.andReturn()
        assertThat(badHost.status()).isEqualTo(403)
        val loginWithoutOrigin = mvc.post("/api/auth/login") { contentType = MediaType.APPLICATION_JSON; content = "{}" }.andReturn()
        assertThat(loginWithoutOrigin.status()).isEqualTo(403)
    }

    @Test
    fun `the session check and the health endpoint stay open`() {
        val anonymous = mvc.get("/api/auth/session").andReturn()
        assertThat(anonymous.status()).isEqualTo(200)
        val version = System.getProperty("garmincoach.expected-app-version")
        assertThat(version).isNotBlank()
        val server = """"server":{"version":"$version","api":${dev.opencoach.app.web.ServerApi.LEVEL}}"""
        assertThat(anonymous.response.contentAsString).isEqualTo("""{"authEnabled":true,"authenticated":false,"user":null,$server}""")
        assertThat(mvc.get("/actuator/health").andReturn().status()).isEqualTo(200)

        val signedIn = mvc.get("/api/auth/session") { cookie(Cookie("gc_session", webToken())) }.andReturn()
        assertThat(signedIn.response.contentAsString)
            .isEqualTo("""{"authEnabled":true,"authenticated":true,"user":{"username":"alex","role":"ADMIN","mustChangePassword":false},$server}""")
    }

    @Test
    fun `a bearer token wins over a cookie`() {
        val good = webToken()
        assertThat(mvc.getHome(cookie = good, bearer = "not-a-token").status()).isEqualTo(401)
        assertThat(mvc.getHome(cookie = "not-a-token", bearer = good).status()).isEqualTo(200)
    }

    // --- login ---

    @Test
    fun `web login sets a hardened cookie and the session works with it`() {
        val result = mvc.login()
        assertThat(result.status()).isEqualTo(204)
        assertThat(result.response.contentAsString).isEmpty()
        val header = result.response.getHeader("Set-Cookie")!!
        assertThat(header).startsWith("gc_session=")
        assertThat(header.split("; ").map { it.substringBefore('=') }).contains("HttpOnly", "Secure", "SameSite", "Path", "Max-Age")
        assertThat(header).contains("HttpOnly").contains("SameSite=Strict").contains("Path=/").contains("Max-Age=2592000").contains("Secure")
        assertThat(mvc.getHome(cookie = result.cookieToken()).status()).isEqualTo(200)
    }

    @Test
    fun `app login returns a 43 character token and only its SHA-256 is stored`() {
        val result = mvc.login(client = "APP", label = "iPhone")
        assertThat(result.status()).isEqualTo(200)
        val token = result.appToken()
        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+")
        assertThat(result.response.getHeader("Set-Cookie")).isNull()

        val stored = jdbc.queryForList("SELECT token_sha256, label, client FROM auth_session")
        assertThat(stored).hasSize(1)
        assertThat(stored.single()["token_sha256"]).isEqualTo(SessionTokens.sha256Hex(token)).isNotEqualTo(token)
        assertThat(stored.single()["label"]).isEqualTo("iPhone")
        assertThat(stored.single()["client"]).isEqualTo("APP")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_session WHERE token_sha256 = ?", Long::class.java, token)).isZero()
    }

    @Test
    fun `username is trimmed and case-insensitive`() {
        assertThat(mvc.login(username = " ALEX ").status()).isEqualTo(204)
    }

    @Test
    fun `wrong password, unknown user and disabled user all give the same 401 INVALID_CREDENTIALS`() {
        jdbc.update("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('off-user', ?, 'USER', now()) ON CONFLICT DO NOTHING", passwordHash)
        jdbc.update("UPDATE app_user SET disabled_at = now() WHERE username = 'off-user'")
        val bodies = listOf(
            mvc.login(password = "wrong password!"), mvc.login(username = "nobody-here"), mvc.login(username = "off-user"),
        ).map {
            assertThat(it.status()).isEqualTo(401)
            it.response.contentAsString
        }
        assertThat(bodies.toSet()).hasSize(1)
        assertThat(bodies.first()).contains(""""status":401""").contains(""""title":"Unauthorized"""").contains(""""code":"INVALID_CREDENTIALS"""")
            .doesNotContain("detail")
        jdbc.update("DELETE FROM app_user WHERE username = 'off-user'")
    }

    @Test
    fun `an incomplete login request is 400 INVALID_LOGIN`() {
        for (result in listOf(
            mvc.login(client = null), mvc.login(client = "web"), mvc.login(client = "TV"), mvc.login(label = "x".repeat(61)),
            mvc.login(password = ""),
        )) {
            assertThat(result.status()).isEqualTo(400)
            assertThat(result.code()).isEqualTo("INVALID_LOGIN")
        }
        assertThat(mvc.login(label = "x".repeat(60)).status()).isEqualTo(204)
    }

    // --- session lifetime ---

    @Test
    fun `expired, disabled-user and revoked sessions are 401`() {
        val expiring = webToken()
        clock.now = start.plus(Duration.ofDays(30)).plusSeconds(1)
        assertThat(mvc.getHome(cookie = expiring).status()).isEqualTo(401)

        clock.now = start
        val disabled = webToken()
        jdbc.update("UPDATE app_user SET disabled_at = now() WHERE username = 'alex'")
        assertThat(mvc.getHome(cookie = disabled).status()).isEqualTo(401)
        jdbc.update("UPDATE app_user SET disabled_at = NULL WHERE username = 'alex'")
        assertThat(mvc.getHome(cookie = disabled).status()).isEqualTo(200)

        jdbc.update("DELETE FROM auth_session")
        assertThat(mvc.getHome(cookie = disabled).status()).isEqualTo(401)
    }

    @Test
    fun `an app session outlives the web lifetime and the cookie is renewed together with the server-side expiry`() {
        val app = appToken()
        val web = webToken()
        clock.now = start.plus(Duration.ofDays(31))
        assertThat(mvc.getHome(bearer = app).status()).isEqualTo(200)
        assertThat(mvc.getHome(cookie = web).status()).isEqualTo(401)

        clock.now = start.plus(Duration.ofDays(40))
        val renewed = mvc.login().also { clock.now = clock.now.plus(Duration.ofHours(2)) }.cookieToken()
        val result = mvc.getHome(cookie = renewed)
        assertThat(result.status()).isEqualTo(200)
        assertThat(result.response.getHeader("Set-Cookie")).contains("gc_session=$renewed").contains("Max-Age=2592000")
        assertThat(mvc.getHome(cookie = renewed).response.getHeader("Set-Cookie")).describedAs("written at most once an hour").isNull()
    }

    // --- logout and password ---

    @Test
    fun `logout ends the session, clears the cookie and is idempotent`() {
        val token = webToken()
        val out = mvc.postJson("/api/auth/logout", cookie = token)
        assertThat(out.status()).isEqualTo(204)
        assertThat(out.response.getHeader("Set-Cookie")).startsWith("gc_session=;").contains("Max-Age=0")
        assertThat(mvc.getHome(cookie = token).status()).isEqualTo(401)

        for (again in listOf(mvc.postJson("/api/auth/logout", cookie = token), mvc.postJson("/api/auth/logout"), mvc.postJson("/api/auth/logout", cookie = "junk"))) {
            assertThat(again.status()).isEqualTo(204)
        }
    }

    @Test
    fun `logout with a bearer token ends only that session`() {
        val app = appToken()
        val web = webToken()
        assertThat(mvc.postJson("/api/auth/logout", bearer = app).status()).isEqualTo(204)
        assertThat(mvc.getHome(bearer = app).status()).isEqualTo(401)
        assertThat(mvc.getHome(cookie = web).status()).isEqualTo(200)
    }

    @Test
    fun `logout-all ends every session of the user including this one`() {
        val web = webToken()
        val app = appToken()
        assertThat(mvc.postJson("/api/auth/logout-all", cookie = web).status()).isEqualTo(204)
        assertThat(mvc.getHome(cookie = web).status()).isEqualTo(401)
        assertThat(mvc.getHome(bearer = app).status()).isEqualTo(401)
        assertThat(mvc.postJson("/api/auth/logout-all", cookie = web).status()).isEqualTo(401)
    }

    @Test
    fun `changing the password ends the other sessions, keeps this one and switches the password`() {
        val here = webToken()
        val other = appToken()
        val result = mvc.changePassword(here, PASSWORD, NEW_PASSWORD)
        assertThat(result.status()).isEqualTo(204)
        assertThat(mvc.getHome(cookie = here).status()).isEqualTo(200)
        assertThat(mvc.getHome(bearer = other).status()).isEqualTo(401)
        assertThat(mvc.login(password = PASSWORD).status()).isEqualTo(401)
        assertThat(mvc.login(password = NEW_PASSWORD).status()).isEqualTo(204)
    }

    @Test
    fun `wrong current password is 401 and a short new password is 400, changing nothing`() {
        val here = webToken()
        val wrong = mvc.changePassword(here, "not the password", NEW_PASSWORD)
        assertThat(wrong.status()).isEqualTo(401)
        assertThat(wrong.code()).isEqualTo("INVALID_CREDENTIALS")
        val short = mvc.changePassword(here, PASSWORD, "short")
        assertThat(short.status()).isEqualTo(400)
        assertThat(short.code()).isEqualTo("PASSWORD_TOO_SHORT")
        assertThat(mvc.login(password = PASSWORD).status()).isEqualTo(204)
    }

    @Test
    fun `changing the password needs a session`() {
        val result = mvc.put("/api/auth/password") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            content = """{"currentPassword":"$PASSWORD","newPassword":"$NEW_PASSWORD"}"""
        }.andReturn()
        assertThat(result.status()).isEqualTo(401)
        assertThat(result.code()).isEqualTo("UNAUTHENTICATED")
    }

    // --- throttle ---

    @Test
    fun `the sixth failed login from one IP is 429 with Retry-After, even with the right password`() {
        val ip = freshIp()
        repeat(5) { assertThat(mvc.login(username = "ghost$it", password = "nope nope nope", ip = ip).status()).isEqualTo(401) }
        clock.now = start.plus(Duration.ofMinutes(6))
        val blocked = mvc.login(password = PASSWORD, ip = ip)
        assertThat(blocked.status()).isEqualTo(429)
        assertThat(blocked.code()).isEqualTo("TOO_MANY_ATTEMPTS")
        assertThat(blocked.response.getHeader("Retry-After")).isEqualTo("540")
        assertThat(blocked.response.contentAsString).contains(""""status":429""").contains(""""title":"Too Many Requests"""").doesNotContain("detail")
        assertThat(blocked.response.contentType).startsWith("application/problem+json")
        assertThat(mvc.login(ip = freshIp()).status()).describedAs("another IP is not affected").isEqualTo(204)
    }

    @Test
    fun `the eleventh failure for one username in an hour is 429 from a new IP, also for unknown names`() {
        for (name in listOf("alex-x", "unknown-name")) {
            repeat(10) { assertThat(mvc.login(username = name, password = "nope nope nope").status()).isEqualTo(401) }
            val blocked = mvc.login(username = name, password = "nope nope nope")
            assertThat(blocked.status()).describedAs(name).isEqualTo(429)
            assertThat(blocked.response.getHeader("Retry-After")!!.toLong()).isBetween(1, 3600)
        }
        assertThat(mvc.login(username = "someone-else", password = "nope nope nope").status()).isEqualTo(401)
    }

    // --- leaks ---

    @Test
    fun `password, token and hash never appear in other responses or in the logs`(output: CapturedOutput) {
        val responses = mutableListOf<MvcResult>()
        val web = mvc.login()
        val webToken = web.cookieToken()
        val appResult = mvc.login(client = "APP")
        val appToken = appResult.appToken()
        val hash = jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username = 'alex'", String::class.java)!!
        val wrongPassword = "wrong-pw-LEAKCHECK-1"

        responses += mvc.login(password = wrongPassword)
        responses += mvc.login(username = "lEaKcHeCk-name", password = wrongPassword)
        responses += mvc.login(client = null, password = wrongPassword)
        responses += mvc.getHome(cookie = webToken)
        responses += mvc.getHome(bearer = appToken)
        responses += mvc.getHome(bearer = "junk-token-LEAKCHECK")
        responses += mvc.get("/api/auth/session") { cookie(Cookie("gc_session", webToken)) }.andReturn()
        responses += mvc.changePassword(webToken, wrongPassword, NEW_PASSWORD)
        responses += mvc.changePassword(webToken, PASSWORD, "short")
        responses += mvc.postJson("/api/auth/login", body = """{"username":"alex","password":"$wrongPassword""") // malformed JSON
        responses += mvc.postJson("/api/auth/logout", cookie = webToken)
        responses += mvc.postJson("/api/auth/logout-all", bearer = appToken)

        val visible = responses.joinToString("\n") { r ->
            r.response.contentAsString + r.response.headerNames.filter { it != "Set-Cookie" }.joinToString { n -> r.response.getHeaders(n).joinToString() }
        }
        val secrets = listOf(PASSWORD, wrongPassword, NEW_PASSWORD, webToken, appToken, hash)
        for (secret in secrets) {
            assertThat(visible).describedAs("responses").doesNotContain(secret)
            assertThat(output.all).describedAs("logs").doesNotContain(secret)
        }
        assertThat(output.all).doesNotContain("lEaKcHeCk-name").doesNotContain(SessionTokens.sha256Hex(webToken))
        assertThat(output.all).contains("Login failed")
    }

    // --- R8: password change is throttled per username ---

    private fun otherUserSession(name: String): String {
        jdbc.update("INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, ?, 'USER', now()) ON CONFLICT DO NOTHING", name, passwordHash)
        return mvc.login(username = name).cookieToken()
    }

    @Test
    fun `wrong current passwords on password change count towards the username limit and end in 429 with Retry-After`() {
        val here = otherUserSession("pw-throttled")
        repeat(10) {
            val r = mvc.changePassword(here, "not the password", NEW_PASSWORD)
            assertThat(r.status()).describedAs("attempt ${it + 1}").isEqualTo(401)
        }
        val blocked = mvc.changePassword(here, PASSWORD, NEW_PASSWORD)
        assertThat(blocked.status()).describedAs("even the right current password is refused while throttled").isEqualTo(429)
        assertThat(blocked.code()).isEqualTo("TOO_MANY_ATTEMPTS")
        assertThat(blocked.response.getHeader("Retry-After")!!.toLong()).isBetween(1, 3600)
        // the same per-username limit also blocks the login
        assertThat(mvc.login(username = "pw-throttled").status()).isEqualTo(429)
    }

    @Test
    fun `the new password is validated before the throttle, so a short password is 400 even while throttled`() {
        val here = otherUserSession("pw-validation")
        repeat(10) { mvc.changePassword(here, "not the password", NEW_PASSWORD) }
        assertThat(mvc.changePassword(here, "not the password", NEW_PASSWORD).status()).isEqualTo(429)
        val short = mvc.changePassword(here, "not the password", "short")
        assertThat(short.status()).isEqualTo(400)
        assertThat(short.code()).isEqualTo("PASSWORD_TOO_SHORT")
    }

    @Test
    fun `a successful password change does not count towards the limit`() {
        val here = otherUserSession("pw-success")
        repeat(9) { assertThat(mvc.changePassword(here, "not the password", NEW_PASSWORD).status()).isEqualTo(401) }
        assertThat(mvc.changePassword(here, PASSWORD, NEW_PASSWORD).status()).isEqualTo(204)
        assertThat(mvc.changePassword(here, NEW_PASSWORD, PASSWORD).status()).describedAs("the success was removed again").isEqualTo(204)
    }

    // --- R14, R3, nits ---

    @Test
    fun `an over-long password at login is a wrong password, 401 INVALID_CREDENTIALS, however long`() {
        for (length in listOf(73, 200, 201, 5000)) {
            val r = mvc.login(password = "x".repeat(length))
            assertThat(r.status()).describedAs("length $length").isEqualTo(401)
            assertThat(r.code()).isEqualTo("INVALID_CREDENTIALS")
        }
    }

    @Test
    fun `logout with a junk, expired or no cookie still sends the clearing cookie`() {
        val expired = webToken()
        clock.now = start.plus(Duration.ofDays(31))
        for (token in listOf("junk", expired, null)) {
            val r = mvc.postJson("/api/auth/logout", cookie = token)
            assertThat(r.status()).isEqualTo(204)
            assertThat(r.response.getHeader("Set-Cookie")).describedAs("cookie $token").startsWith("gc_session=;").contains("Max-Age=0")
        }
    }

    @Test
    fun `a web login with a still valid cookie session ends that old session`() {
        val old = webToken()
        val renewed = mvc.postJson("/api/auth/login", cookie = old, body = """{"username":"alex","password":"$PASSWORD","client":"WEB"}""")
        assertThat(renewed.status()).isEqualTo(204)
        assertThat(mvc.getHome(cookie = old).status()).isEqualTo(401)
        assertThat(mvc.getHome(cookie = renewed.cookieToken()).status()).isEqualTo(200)
    }

    // --- helpers ---

    /** Every (method, path) under /api of the real handler mappings, path variables filled with a dummy value. */
    private fun apiEndpoints(): List<Pair<String, HttpMethod>> = mappings.handlerMethods.keys.flatMap { info ->
        val paths = info.pathPatternsCondition?.patternValues.orEmpty()
        val methods = info.methodsCondition.methods.map { HttpMethod.valueOf(it.name) }.ifEmpty { listOf(HttpMethod.GET) }
        paths.filter { it.startsWith("/api/") }.flatMap { p -> methods.map { m -> p.replace(Regex("\\{[^}]*}"), "x") to m } }
    }.distinct().filterNot { (path, method) -> method == HttpMethod.POST && path == "/api/auth/login" }
        .filterNot { (path, method) -> (method == HttpMethod.POST && path == "/api/auth/logout") || (method == HttpMethod.GET && path == "/api/auth/session") }

    companion object {
        private val ips = AtomicInteger() // static: JUnit makes a new test instance per method, the throttle lives in the shared context
        private val clock = MutableClock(Instant.parse("2026-03-15T10:00:00Z"))
        private val keyDir: Path = Files.createTempDirectory("garmincoach-auth-key")
        private val keyFile: Path = keyDir.resolve("garmin").resolve("key")
    }
}
