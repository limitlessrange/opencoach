package dev.opencoach.app.auth

import dev.opencoach.app.account.ExportTickets
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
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
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse battery"

/**
 * ADR 0049 section 3 end to end against real Postgres: turning the second step on and off, the recovery codes, and (with commit (c)) login and every
 * "password again" with the code, row by row of the table of section 3.3. Every test makes its own person, so the per-name limit of one test never
 * reaches another. The clock is movable: a code is made for the step of the moment, and each fresh code moves it by one step.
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
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, SecondFactorEndToEndTest.TestBeans::class)
class SecondFactorEndToEndTest {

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
    @Autowired lateinit var tickets: ExportTickets

    private val jdbc: JdbcTemplate get() = postgres.owner
    private val json = JsonMapper.builder().build()
    private val fixture = json.readTree(Files.readString(Path.of("../../docs/adr/0049-fixtures/second-factor.json")))
    private val passwordHash: String by lazy { service.hash(PASSWORD) }

    /** A person of this test: a fresh name, the common password, no second step. */
    private inner class Person(val name: String) {
        val id: Long = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, ?, 'USER', now()) RETURNING id", Long::class.java, name, passwordHash,
            ),
        )
        var secret: String? = null
        var codes: List<String> = emptyList()

        fun login(password: String = PASSWORD, code: String? = null, ip: String = freshIp()): MockHttpServletResponse = loginAs(name, password, code, ip)
        fun cookie(): String = login().cookie()
        fun sessions(): Int = checkNotNull(jdbc.queryForObject("SELECT count(*) FROM auth_session WHERE user_id = ?", Int::class.java, id))
        fun secondFactorRows(): Int = checkNotNull(jdbc.queryForObject("SELECT count(*) FROM second_factor WHERE user_id = ?", Int::class.java, id))
        fun recoveryRows(): Int = checkNotNull(jdbc.queryForObject("SELECT count(*) FROM recovery_code WHERE user_id = ?", Int::class.java, id))

        /** The code of the next step: the clock moves to it, so it is later than every code made before. */
        fun nextCode(): String {
            clock.now = clock.now.plusSeconds(Totp.STEP_SECONDS)
            return Totp.code(Totp.fromBase32(checkNotNull(secret))!!, Totp.stepOf(clock.now))
        }

        /** Setup and confirm through the API: returns the cookie that did it. */
        fun turnOn(): String {
            val cookie = cookie()
            val setup = post("/api/auth/second-factor/setup", cookie, """{"password":"$PASSWORD"}""")
            assertThat(setup.status).describedAs(setup.contentAsString).isEqualTo(200)
            secret = json.readTree(setup.contentAsString).get("secret").asString()
            val confirm = post("/api/auth/second-factor/confirm", cookie, """{"code":"${nextCode()}"}""")
            assertThat(confirm.status).describedAs(confirm.contentAsString).isEqualTo(200)
            codes = json.readTree(confirm.contentAsString).get("recoveryCodes").values().map { it.asString() }
            return cookie
        }
    }

    private fun person(): Person = Person("sf" + names.incrementAndGet() + "x" + System.nanoTime() % 100_000)

    private fun freshIp() = "10.8.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"

    private fun MockHttpServletRequestDsl.fromIp(ip: String) {
        with { it.also { r -> r.remoteAddr = ip } }
    }

    private fun loginAs(name: String, password: String, code: String?, ip: String): MockHttpServletResponse = mvc.post("/api/auth/login") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = buildString {
            append("""{"username":"$name","password":"$password","client":"WEB"""")
            if (code != null) append(""","code":"$code"""")
            append("}")
        }
        fromIp(ip)
    }.andReturn().response

    private fun MockHttpServletResponse.cookie(): String = checkNotNull(getHeader("Set-Cookie")) { "no cookie: $status $contentAsString" }.substringAfter("gc_session=").substringBefore(';')

    private fun post(path: String, cookie: String?, body: String?): MockHttpServletResponse = mvc.post(path) {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        if (cookie != null) cookie(Cookie("gc_session", cookie))
        if (body != null) content = body
        fromIp(freshIp())
    }.andReturn().response

    private fun get(path: String, cookie: String?): MockHttpServletResponse = mvc.get(path) {
        if (cookie != null) cookie(Cookie("gc_session", cookie))
        fromIp(freshIp())
    }.andReturn().response

    private fun MockHttpServletResponse.body(): JsonNode = json.readTree(contentAsString)
    private fun MockHttpServletResponse.code(): String = body().get("code").asString()

    // --- the state ---

    @Test
    fun `the state of a person without a second step is off, with the keys of the fixture, and needs a session`() {
        val p = person()
        val answer = get("/api/auth/second-factor", p.cookie())
        assertThat(answer.status).isEqualTo(200)
        assertThat(answer.body()).isEqualTo(fixture.get("off"))
        assertThat(get("/api/auth/second-factor", null).status).isEqualTo(401)
    }

    @Test
    fun `turned on, the state has the keys of the fixture and counts the recovery codes that are left`() {
        val p = person()
        val cookie = p.turnOn()
        val on = get("/api/auth/second-factor", cookie).body()
        assertThat(on.propertyNames().toSet()).isEqualTo(fixture.get("on").propertyNames().toSet())
        assertThat(on.get("on").asBoolean()).isTrue()
        assertThat(on.get("recoveryCodesLeft").asInt()).isEqualTo(10)
        assertThat(Instant.parse(on.get("since").asString())).isEqualTo(clock.now.truncatedTo(java.time.temporal.ChronoUnit.SECONDS))
        jdbc.update("UPDATE recovery_code SET used_at = now() WHERE user_id = ? AND code_sha256 IN (SELECT code_sha256 FROM recovery_code WHERE user_id = ? LIMIT 8)", p.id, p.id)
        assertThat(get("/api/auth/second-factor", cookie).body().get("recoveryCodesLeft").asInt()).isEqualTo(2)
    }

    // --- setup ---

    @Test
    fun `setup asks the password first, then gives the secret and the link, keeps no plaintext and is not cached`() {
        val p = person()
        val cookie = p.cookie()
        val wrong = post("/api/auth/second-factor/setup", cookie, """{"password":"wrong password here"}""")
        assertThat(wrong.status).isEqualTo(401)
        assertThat(wrong.code()).isEqualTo("INVALID_CREDENTIALS")
        assertThat(p.secondFactorRows()).describedAs("a wrong password starts nothing").isZero()

        val setup = post("/api/auth/second-factor/setup", cookie, """{"password":"$PASSWORD"}""")
        assertThat(setup.status).isEqualTo(200)
        assertThat(setup.getHeader("Cache-Control")).isEqualTo("private, no-store")
        val body = setup.body()
        assertThat(body.propertyNames().toSet()).isEqualTo(fixture.get("setup").propertyNames().toSet())
        val secret = body.get("secret").asString()
        assertThat(secret).matches("[A-Z2-7]{32}")
        assertThat(body.get("otpauthUri").asString()).isEqualTo("otpauth://totp/OpenCoach:${p.name}?secret=$secret&issuer=OpenCoach")
        assertThat(get("/api/auth/second-factor", cookie).body().get("on").asBoolean()).describedAs("not on until confirmed").isFalse()
        val stored = jdbc.queryForMap("SELECT secret_nonce, secret_ciphertext, confirmed_at FROM second_factor WHERE user_id = ?", p.id)
        assertThat(stored["confirmed_at"]).isNull()
        assertThat((stored["secret_nonce"] as ByteArray)).hasSize(12)
        assertThat(String(stored["secret_ciphertext"] as ByteArray, Charsets.ISO_8859_1)).doesNotContain(secret)
        assertThat(String(Totp.fromBase32(secret)!!, Charsets.ISO_8859_1)).isNotEmpty()
    }

    @Test
    fun `setup again before confirm makes a new secret, and the old one no longer confirms`() {
        val p = person()
        val cookie = p.cookie()
        val first = post("/api/auth/second-factor/setup", cookie, """{"password":"$PASSWORD"}""").body().get("secret").asString()
        val second = post("/api/auth/second-factor/setup", cookie, """{"password":"$PASSWORD"}""").body().get("secret").asString()
        assertThat(second).isNotEqualTo(first)
        assertThat(p.secondFactorRows()).isEqualTo(1)
        clock.now = clock.now.plusSeconds(Totp.STEP_SECONDS)
        val oldCode = Totp.code(Totp.fromBase32(first)!!, Totp.stepOf(clock.now))
        val refused = post("/api/auth/second-factor/confirm", cookie, """{"code":"$oldCode"}""")
        assertThat(refused.status).isEqualTo(401)
        assertThat(refused.code()).isEqualTo("SECOND_FACTOR_INVALID")
        val newCode = Totp.code(Totp.fromBase32(second)!!, Totp.stepOf(clock.now))
        assertThat(post("/api/auth/second-factor/confirm", cookie, """{"code":"$newCode"}""").status).isEqualTo(200)
    }

    @Test
    fun `setup while it is on is 409 SECOND_FACTOR_ON before the password is looked at`() {
        val p = person()
        val cookie = p.turnOn()
        val answer = post("/api/auth/second-factor/setup", cookie, """{"password":"not the password"}""")
        assertThat(answer.status).isEqualTo(409)
        assertThat(answer.code()).isEqualTo("SECOND_FACTOR_ON")
        assertThat(p.secondFactorRows()).isEqualTo(1)
    }

    // --- confirm ---

    @Test
    fun `confirm turns it on and gives ten recovery codes in the shown form, stored only as hashes`() {
        val p = person()
        val cookie = p.cookie()
        post("/api/auth/second-factor/setup", cookie, """{"password":"$PASSWORD"}""").also { p.secret = it.body().get("secret").asString() }
        val answer = post("/api/auth/second-factor/confirm", cookie, """{"code":"${p.nextCode()}"}""")
        assertThat(answer.status).isEqualTo(200)
        assertThat(answer.getHeader("Cache-Control")).isEqualTo("private, no-store")
        val codes = answer.body().get("recoveryCodes").values().map { it.asString() }
        assertThat(codes).hasSize(10).doesNotHaveDuplicates()
        assertThat(codes).allMatch { it.matches(Regex("[0-9A-HJKMNP-TV-Z]{4}(-[0-9A-HJKMNP-TV-Z]{4}){3}")) }
        val stored = jdbc.queryForList("SELECT code_sha256 FROM recovery_code WHERE user_id = ?", String::class.java, p.id)
        assertThat(stored).containsExactlyInAnyOrderElementsOf(codes.map { RecoveryCodes.hashOfShown(it) })
        assertThat(stored.joinToString()).doesNotContain(codes.first().replace("-", ""))
        assertThat(jdbc.queryForObject("SELECT used_at IS NULL FROM recovery_code WHERE user_id = ? LIMIT 1", Boolean::class.java, p.id)).isTrue()
    }

    @Test
    fun `confirm without a setup is 409 SECOND_FACTOR_NOT_STARTED, and a second confirm is 409 SECOND_FACTOR_ON`() {
        val p = person()
        val cookie = p.cookie()
        val none = post("/api/auth/second-factor/confirm", cookie, """{"code":"123456"}""")
        assertThat(none.status).isEqualTo(409)
        assertThat(none.code()).isEqualTo("SECOND_FACTOR_NOT_STARTED")
        val on = p.turnOn()
        val again = post("/api/auth/second-factor/confirm", on, """{"code":"${p.nextCode()}"}""")
        assertThat(again.status).isEqualTo(409)
        assertThat(again.code()).isEqualTo("SECOND_FACTOR_ON")
    }

    @Test
    fun `a secret that was started more than thirty minutes ago is 409 SECOND_FACTOR_NOT_STARTED, one just inside is good`() {
        val p = person()
        val cookie = p.cookie()
        post("/api/auth/second-factor/setup", cookie, """{"password":"$PASSWORD"}""").also { p.secret = it.body().get("secret").asString() }
        clock.now = clock.now.plus(Duration.ofMinutes(30))
        val late = post("/api/auth/second-factor/confirm", cookie, """{"code":"${Totp.code(Totp.fromBase32(p.secret!!)!!, Totp.stepOf(clock.now))}"}""")
        assertThat(late.status).describedAs("exactly thirty minutes is still inside").isEqualTo(200)

        val q = person()
        val qCookie = q.cookie()
        post("/api/auth/second-factor/setup", qCookie, """{"password":"$PASSWORD"}""").also { q.secret = it.body().get("secret").asString() }
        clock.now = clock.now.plus(Duration.ofMinutes(30)).plusSeconds(1)
        val expired = post("/api/auth/second-factor/confirm", qCookie, """{"code":"${Totp.code(Totp.fromBase32(q.secret!!)!!, Totp.stepOf(clock.now))}"}""")
        assertThat(expired.status).isEqualTo(409)
        assertThat(expired.code()).isEqualTo("SECOND_FACTOR_NOT_STARTED")
        assertThat(get("/api/auth/second-factor", qCookie).body().get("on").asBoolean()).isFalse()
    }

    @Test
    fun `a wrong code at confirm is 401 SECOND_FACTOR_INVALID and counts in the limit per name, ten an hour, then 429`() {
        val p = person()
        val cookie = p.cookie()
        post("/api/auth/second-factor/setup", cookie, """{"password":"$PASSWORD"}""").also { p.secret = it.body().get("secret").asString() }
        // The login and the setup gave their attempts back; each wrong code stays.
        repeat(10) {
            val wrong = post("/api/auth/second-factor/confirm", cookie, """{"code":"00000$it"}""")
            assertThat(wrong.status).describedAs("try $it").isEqualTo(401)
            assertThat(wrong.code()).isEqualTo("SECOND_FACTOR_INVALID")
        }
        val limited = post("/api/auth/second-factor/confirm", cookie, """{"code":"${p.nextCode()}"}""")
        assertThat(limited.status).isEqualTo(429)
        assertThat(limited.code()).isEqualTo("TOO_MANY_ATTEMPTS")
        assertThat(limited.getHeader("Retry-After")).isNotNull()
        assertThat(get("/api/auth/second-factor", cookie).body().get("on").asBoolean()).isFalse()
    }

    @Test
    fun `a right code at confirm uses its step up, so the same code is refused once it is on`() {
        val p = person()
        val cookie = p.cookie()
        post("/api/auth/second-factor/setup", cookie, """{"password":"$PASSWORD"}""").also { p.secret = it.body().get("secret").asString() }
        val code = p.nextCode()
        assertThat(post("/api/auth/second-factor/confirm", cookie, """{"code":"$code"}""").status).isEqualTo(200)
        assertThat(jdbc.queryForObject("SELECT last_used_step FROM second_factor WHERE user_id = ?", Long::class.java, p.id)).isEqualTo(Totp.stepOf(clock.now))
        val reuse = post("/api/auth/second-factor/off", cookie, """{"password":"$PASSWORD","code":"$code"}""")
        assertThat(reuse.status).isEqualTo(401)
        assertThat(reuse.code()).isEqualTo("SECOND_FACTOR_INVALID")
        assertThat(p.secondFactorRows()).isEqualTo(1)
    }

    @Test
    fun `two confirms with one code at the same moment, one turns it on and the other gets 409`() {
        val p = person()
        val cookie = p.cookie()
        post("/api/auth/second-factor/setup", cookie, """{"password":"$PASSWORD"}""").also { p.secret = it.body().get("secret").asString() }
        val code = p.nextCode()
        val pool = Executors.newFixedThreadPool(2)
        try {
            val results = pool.invokeAll(List(2) { Callable { post("/api/auth/second-factor/confirm", cookie, """{"code":"$code"}""").status } }).map { it.get() }
            assertThat(results.sorted()).containsExactly(200, 409)
            assertThat(p.recoveryRows()).isEqualTo(10)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `two confirms with two different good codes at the same moment, one turns it on and the other gets 409, and the codes are made once`() {
        val p = person()
        val cookie = p.cookie()
        post("/api/auth/second-factor/setup", cookie, """{"password":"$PASSWORD"}""").also { p.secret = it.body().get("secret").asString() }
        val key = Totp.fromBase32(p.secret!!)!!
        val now = Totp.stepOf(clock.now)
        val codes = listOf(Totp.code(key, now), Totp.code(key, now + 1))
        val pool = Executors.newFixedThreadPool(2)
        try {
            val results = pool.invokeAll(codes.map { code -> Callable { post("/api/auth/second-factor/confirm", cookie, """{"code":"$code"}""").status } }).map { it.get() }
            assertThat(results.sorted()).containsExactly(200, 409)
            assertThat(p.recoveryRows()).isEqualTo(10)
        } finally {
            pool.shutdownNow()
        }
    }

    // --- recovery codes ---

    @Test
    fun `new recovery codes need the password and a code, replace the old ones and end no session`() {
        val p = person()
        val cookie = p.turnOn()
        val old = p.codes
        val sessions = p.sessions()

        assertThat(post("/api/auth/second-factor/recovery-codes", cookie, """{"password":"$PASSWORD"}""").code()).isEqualTo("SECOND_FACTOR_REQUIRED")
        assertThat(post("/api/auth/second-factor/recovery-codes", cookie, """{"password":"wrong password here","code":"${p.nextCode()}"}""").code()).isEqualTo("INVALID_CREDENTIALS")
        val answer = post("/api/auth/second-factor/recovery-codes", cookie, """{"password":"$PASSWORD","code":"${p.nextCode()}"}""")
        assertThat(answer.status).isEqualTo(200)
        assertThat(answer.getHeader("Cache-Control")).isEqualTo("private, no-store")
        val fresh = answer.body().get("recoveryCodes").values().map { it.asString() }
        assertThat(fresh).hasSize(10).doesNotContainAnyElementsOf(old)
        assertThat(jdbc.queryForList("SELECT code_sha256 FROM recovery_code WHERE user_id = ?", String::class.java, p.id))
            .containsExactlyInAnyOrderElementsOf(fresh.map { RecoveryCodes.hashOfShown(it) })
        assertThat(p.sessions()).isEqualTo(sessions)
        assertThat(get("/api/auth/second-factor", cookie).status).describedAs("the session stays").isEqualTo(200)
    }

    @Test
    fun `new recovery codes while it is off is 409 SECOND_FACTOR_OFF`() {
        val p = person()
        val answer = post("/api/auth/second-factor/recovery-codes", p.cookie(), """{"password":"$PASSWORD","code":"123456"}""")
        assertThat(answer.status).isEqualTo(409)
        assertThat(answer.code()).isEqualTo("SECOND_FACTOR_OFF")
    }

    // --- off ---

    @Test
    fun `off with the password and a code empties both tables for this person only and ends no session`() {
        val p = person()
        val cookie = p.turnOn()
        val other = person()
        other.turnOn()
        val sessions = p.sessions()

        assertThat(post("/api/auth/second-factor/off", cookie, """{"password":"$PASSWORD"}""").code()).isEqualTo("SECOND_FACTOR_REQUIRED")
        val off = post("/api/auth/second-factor/off", cookie, """{"password":"$PASSWORD","code":"${p.nextCode()}"}""")
        assertThat(off.status).isEqualTo(204)
        assertThat(p.secondFactorRows()).isZero()
        assertThat(p.recoveryRows()).isZero()
        assertThat(other.secondFactorRows()).isEqualTo(1)
        assertThat(other.recoveryRows()).isEqualTo(10)
        assertThat(p.sessions()).isEqualTo(sessions)
        assertThat(get("/api/auth/second-factor", cookie).body()).isEqualTo(fixture.get("off"))
        val again = post("/api/auth/second-factor/off", cookie, """{"password":"$PASSWORD","code":"123456"}""")
        assertThat(again.status).isEqualTo(409)
        assertThat(again.code()).isEqualTo("SECOND_FACTOR_OFF")
    }

    @Test
    fun `a recovery code is taken as the code in any spelling, and the old set is gone once new codes were made`() {
        val p = person()
        val cookie = p.turnOn()
        val code = p.codes.first()
        val off = post("/api/auth/second-factor/recovery-codes", cookie, """{"password":"$PASSWORD","code":"${code.lowercase().replace('-', ' ')}"}""")
        assertThat(off.status).isEqualTo(200)
        val again = post("/api/auth/second-factor/off", cookie, """{"password":"$PASSWORD","code":"$code"}""")
        assertThat(again.status).describedAs("the code of the old set is gone with the old set").isEqualTo(401)
        assertThat(again.code()).isEqualTo("SECOND_FACTOR_INVALID")
    }

    // --- shape ---

    @Test
    fun `a field of the wrong type is 400 INVALID_PARAMETER and an unreadable body too, with nothing started`() {
        val p = person()
        val cookie = p.cookie()
        for ((path, body) in listOf(
            "/api/auth/second-factor/setup" to """{"password":123}""",
            "/api/auth/second-factor/setup" to """{}""",
            "/api/auth/second-factor/confirm" to """{"code":123456}""",
            "/api/auth/second-factor/confirm" to """{}""",
            "/api/auth/second-factor/recovery-codes" to """{"password":"$PASSWORD","code":123456}""",
            "/api/auth/second-factor/off" to """{"password":true}""",
            "/api/auth/second-factor/setup" to "not json",
        )) {
            val answer = post(path, cookie, body)
            assertThat(answer.status).describedAs("$path $body: ${answer.contentAsString}").isEqualTo(400)
            assertThat(answer.code()).isEqualTo("INVALID_PARAMETER")
        }
        assertThat(p.secondFactorRows()).isZero()
    }

    @Test
    fun `without a session every endpoint answers 401`() {
        for (path in listOf("setup", "confirm", "recovery-codes", "off")) {
            assertThat(post("/api/auth/second-factor/$path", null, "{}").status).describedAs(path).isEqualTo(401)
        }
    }

    // --- login: the table of section 3.3, row by row ---

    private fun put(path: String, cookie: String?, body: String): MockHttpServletResponse = mvc.put(path) {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        if (cookie != null) cookie(Cookie("gc_session", cookie))
        content = body
        fromIp(freshIp())
    }.andReturn().response

    private fun MockHttpServletResponse.problem(expectedStatus: Int, expectedCode: String) {
        assertThat(status).describedAs(contentAsString).isEqualTo(expectedStatus)
        assertThat(body().get("code").asString()).isEqualTo(expectedCode)
    }

    @Test
    fun `row 1, a wrong name or password is 401 INVALID_CREDENTIALS with the very same answer whether a second step is on or not, and counts`() {
        val plain = person()
        val guarded = person().also { it.turnOn() }
        val answers = listOf(
            loginAs("nobody-here", PASSWORD, null, freshIp()),
            plain.login(password = "wrong password here"),
            guarded.login(password = "wrong password here"),
            guarded.login(password = "wrong password here", code = guarded.nextCode()),
        )
        for (answer in answers) answer.problem(401, "INVALID_CREDENTIALS")
        assertThat(answers.map { it.contentAsString }.toSet()).describedAs("the same bytes for all four").hasSize(1)
        assertThat(answers.map { it.headerNames.toSet() }.toSet()).describedAs("and the same headers").hasSize(1)

        val ip = freshIp()
        repeat(5) { plain.login(password = "wrong password here", ip = ip).problem(401, "INVALID_CREDENTIALS") }
        plain.login(ip = ip).problem(429, "TOO_MANY_ATTEMPTS")
    }

    @Test
    fun `row 2, the password is right, a second step is on and no code came, 401 SECOND_FACTOR_REQUIRED without a session, and the attempt is given back`() {
        val p = person()
        p.turnOn()
        val sessions = p.sessions()
        val ip = freshIp()
        repeat(12) { p.login(ip = ip).problem(401, "SECOND_FACTOR_REQUIRED") }
        assertThat(p.sessions()).isEqualTo(sessions)
        assertThat(p.login(ip = ip).getHeader("Set-Cookie")).describedAs("no cookie with it").isNull()
        // The attempts were given back: neither the address (5 an 15 minutes) nor the name (10 an hour) is used up.
        assertThat(p.login(code = p.nextCode(), ip = ip).status).isEqualTo(204)
        // A code that is only blanks is no code.
        p.login(code = "  ", ip = ip).problem(401, "SECOND_FACTOR_REQUIRED")
    }

    @Test
    fun `row 3, a wrong, used or malformed code is 401 SECOND_FACTOR_INVALID and counts for the address and for the name, with one WARN each`(output: CapturedOutput) {
        val p = person()
        p.turnOn()
        val ip = freshIp()
        p.login(code = "000000", ip = ip).problem(401, "SECOND_FACTOR_INVALID")
        p.login(code = "not a code", ip = ip).problem(401, "SECOND_FACTOR_INVALID")
        val used = p.nextCode()
        assertThat(p.login(code = used, ip = ip).status).isEqualTo(204)
        p.login(code = used, ip = ip).problem(401, "SECOND_FACTOR_INVALID")
        assertThat(Regex("Second step refused: wrong or used code \\(user ${p.id}\\)").findAll(output.all).count()).isEqualTo(3)
        assertThat(output.all).doesNotContain(used).doesNotContain(checkNotNull(p.secret))
        // Three counted: two more from this address, then the sixth is 429, even with a good code.
        p.login(code = "000001", ip = ip).problem(401, "SECOND_FACTOR_INVALID")
        p.login(code = "000002", ip = ip).problem(401, "SECOND_FACTOR_INVALID")
        p.login(code = p.nextCode(), ip = ip).problem(429, "TOO_MANY_ATTEMPTS")

        // The name too: ten wrong codes from ten addresses, then a good code from a new one is 429.
        val q = person()
        q.turnOn()
        repeat(10) { q.login(code = "00000$it").problem(401, "SECOND_FACTOR_INVALID") }
        q.login(code = q.nextCode()).problem(429, "TOO_MANY_ATTEMPTS")
    }

    @Test
    fun `row 4, a right code gives the session as without a second step, and gives the attempt back`() {
        val p = person()
        p.turnOn()
        val ip = freshIp()
        repeat(8) {
            val answer = p.login(code = p.nextCode(), ip = ip)
            assertThat(answer.status).describedAs("login $it").isEqualTo(204)
            assertThat(get("/api/auth/session", answer.cookie()).body().get("authenticated").asBoolean()).isTrue()
        }
        assertThat(p.sessions()).isEqualTo(9)
    }

    @Test
    fun `row 5, six digits when the sealed secret does not open is 503 SECRETS_KEY_MISSING with one WARN, a recovery code still works, and the attempt is given back`(output: CapturedOutput) {
        val p = person()
        p.turnOn()
        jdbc.update("UPDATE second_factor SET secret_ciphertext = decode('00112233445566778899aabbccddeeff', 'hex') WHERE user_id = ?", p.id)
        val ip = freshIp()
        val code = "123456"
        repeat(7) { p.login(code = code, ip = ip).problem(503, "SECRETS_KEY_MISSING") }
        assertThat(Regex("the secret of user ${p.id} does not open").findAll(output.all).count()).describedAs("one WARN a login").isEqualTo(7)
        assertThat(output.all).doesNotContain(checkNotNull(p.secret))
        assertThat(p.login(code = p.codes[0], ip = ip).status).describedAs("a recovery code needs no key").isEqualTo(204)
        p.login(code = p.codes[0], ip = ip).problem(401, "SECOND_FACTOR_INVALID")
    }

    @Test
    fun `row 6, a second step that is off ignores a code that was sent`() {
        val p = person()
        assertThat(p.login(code = "123456").status).isEqualTo(204)
        assertThat(p.login(code = "garbage").status).isEqualTo(204)
        val q = person()
        q.turnOn()
        val cookie = q.login(code = q.nextCode()).cookie()
        assertThat(post("/api/auth/second-factor/off", cookie, """{"password":"$PASSWORD","code":"${q.nextCode()}"}""").status).isEqualTo(204)
        assertThat(q.secondFactorRows()).isZero()
        assertThat(q.login(code = "000000").status).isEqualTo(204)
    }

    @Test
    fun `a login without a second step is the same as before the code existed, answer and headers`() {
        val never = person()
        val turnedOff = person()
        val cookie = turnedOff.turnOn()
        assertThat(post("/api/auth/second-factor/off", cookie, """{"password":"$PASSWORD","code":"${turnedOff.nextCode()}"}""").status).isEqualTo(204)
        val a = never.login()
        val b = turnedOff.login()
        assertThat(a.status).isEqualTo(204)
        assertThat(b.status).isEqualTo(204)
        assertThat(a.contentAsString).isEmpty()
        assertThat(b.contentAsString).isEqualTo(a.contentAsString)
        assertThat(b.headerNames.toSet()).isEqualTo(a.headerNames.toSet())
        assertThat(a.getHeader("Set-Cookie")).matches("gc_session=[A-Za-z0-9_-]+; .*")
    }

    @Test
    fun `a recovery code logs in once, in any spelling, and the count goes down`() {
        val p = person()
        p.turnOn()
        val code = p.codes[3]
        assertThat(p.login(code = code.lowercase().replace('-', ' ')).status).isEqualTo(204)
        p.login(code = code).problem(401, "SECOND_FACTOR_INVALID")
        assertThat(get("/api/auth/second-factor", p.login(code = p.codes[4]).cookie()).body().get("recoveryCodesLeft").asInt()).isEqualTo(8)
    }

    @Test
    fun `two logins with one code at the same moment, one gets in and the other is 401, also with one recovery code`() {
        val p = person()
        p.turnOn()
        val pool = Executors.newFixedThreadPool(2)
        try {
            val code = p.nextCode()
            assertThat(pool.invokeAll(List(2) { Callable { p.login(code = code).status } }).map { it.get() }.sorted()).containsExactly(204, 401)
            val recovery = p.codes[0]
            assertThat(pool.invokeAll(List(2) { Callable { p.login(code = recovery).status } }).map { it.get() }.sorted()).containsExactly(204, 401)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `an older client that types the code behind the password gets in, and a wrong appended code is SECOND_FACTOR_INVALID`() {
        val p = person()
        p.turnOn()
        assertThat(p.login(password = PASSWORD + p.nextCode()).status).isEqualTo(204)
        p.login(password = PASSWORD + "000000").problem(401, "SECOND_FACTOR_INVALID")
        // The whole password right wins over a split, and then no code came.
        p.login().problem(401, "SECOND_FACTOR_REQUIRED")
        // A wrong password that ends in digits is just wrong.
        p.login(password = "wrong password here" + p.nextCode()).problem(401, "INVALID_CREDENTIALS")
        // Never for a recovery code: sixteen characters behind the password are a wrong password.
        p.login(password = PASSWORD + p.codes[0].replace("-", "")).problem(401, "INVALID_CREDENTIALS")
    }

    @Test
    fun `the appended code opens nothing for a person without a second step, an unknown name or a disabled person`() {
        val plain = person()
        plain.login(password = PASSWORD + "123456").problem(401, "INVALID_CREDENTIALS")
        loginAs("nobody-here", PASSWORD + "123456", null, freshIp()).problem(401, "INVALID_CREDENTIALS")
        val gone = person()
        gone.turnOn()
        jdbc.update("UPDATE app_user SET disabled_at = now() WHERE id = ?", gone.id)
        gone.login(password = PASSWORD + gone.nextCode()).problem(401, "INVALID_CREDENTIALS")
    }

    @Test
    fun `the appended code costs a second bcrypt for an unknown name and for a person without a second step too, so the time says nothing`() {
        val plain = person()
        val guarded = person().also { it.turnOn() }
        // Counted, not timed: the number of bcrypt comparisons is what the time would show.
        fun checks(run: () -> MockHttpServletResponse): Long {
            val before = service.passwordChecks.get()
            run()
            return service.passwordChecks.get() - before
        }
        assertThat(checks { loginAs("nobody-here", "wrong password here", null, freshIp()) }).describedAs("a wrong password without digits").isEqualTo(1)
        assertThat(checks { loginAs("nobody-here", "wrong password here123456", null, freshIp()) }).describedAs("unknown name").isEqualTo(2)
        assertThat(checks { plain.login(password = "wrong password here123456") }).describedAs("no second step").isEqualTo(2)
        assertThat(checks { guarded.login(password = "wrong password here123456") }).describedAs("second step on").isEqualTo(2)
        assertThat(checks { guarded.login(password = PASSWORD + "000000") }).describedAs("the split that gets as far as the code").isEqualTo(2)
        assertThat(checks { guarded.login(password = PASSWORD, code = "000000") }).describedAs("a code sent as a field: one").isEqualTo(1)
    }

    @Test
    fun `an export that is busy or over its limit does not use up a code, a recovery code or the attempt`() {
        val p = person()
        val cookie = p.turnOn()
        repeat(5) { assertThat(post("/api/account/export", cookie, """{"password":"$PASSWORD","code":"${p.nextCode()}"}""").status).isEqualTo(200) }
        val stepBefore = jdbc.queryForObject("SELECT last_used_step FROM second_factor WHERE user_id = ?", Long::class.java, p.id)
        val left = jdbc.queryForObject("SELECT count(*) FROM recovery_code WHERE user_id = ? AND used_at IS NULL", Int::class.java, p.id)

        post("/api/account/export", cookie, """{"password":"$PASSWORD","code":"${p.nextCode()}"}""").problem(429, "EXPORT_LIMIT")
        post("/api/account/export", cookie, """{"password":"$PASSWORD","code":"${p.codes[0]}"}""").problem(429, "EXPORT_LIMIT")

        assertThat(jdbc.queryForObject("SELECT last_used_step FROM second_factor WHERE user_id = ?", Long::class.java, p.id)).describedAs("the code stays unused").isEqualTo(stepBefore)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recovery_code WHERE user_id = ? AND used_at IS NULL", Int::class.java, p.id)).isEqualTo(left)
        // Ten refusals do not reach the limit of attempts: the right password gave its attempt back.
        repeat(12) { post("/api/account/export", cookie, """{"password":"$PASSWORD","code":"000000"}""").problem(429, "EXPORT_LIMIT") }
    }

    @Test
    fun `an export that is busy with a running download does not use up a code either`() {
        val p = person()
        val cookie = p.turnOn()
        val ticket = post("/api/account/export", cookie, """{"password":"$PASSWORD","code":"${p.nextCode()}"}""").body().get("ticket").asString()
        val sessionId = checkNotNull(jdbc.queryForObject("SELECT max(id) FROM auth_session WHERE user_id = ?", Long::class.java, p.id))
        val running = tickets.start(ticket, p.id, sessionId) as ExportTickets.Start.Started
        try {
            val stepBefore = jdbc.queryForObject("SELECT last_used_step FROM second_factor WHERE user_id = ?", Long::class.java, p.id)
            post("/api/account/export", cookie, """{"password":"$PASSWORD","code":"${p.nextCode()}"}""").problem(409, "EXPORT_BUSY")
            post("/api/account/export", cookie, """{"password":"$PASSWORD","code":"${p.codes[0]}"}""").problem(409, "EXPORT_BUSY")
            assertThat(jdbc.queryForObject("SELECT last_used_step FROM second_factor WHERE user_id = ?", Long::class.java, p.id)).isEqualTo(stepBefore)
            assertThat(jdbc.queryForObject("SELECT count(*) FROM recovery_code WHERE user_id = ? AND used_at IS NULL", Int::class.java, p.id)).isEqualTo(10)
        } finally {
            running.slot.close()
        }
    }

    // --- every "password again" ---

    @Test
    fun `a person who still has to choose a password gets in with the code and changes it without one`() {
        val p = person()
        p.turnOn()
        jdbc.update("UPDATE app_user SET must_change_password = true WHERE id = ?", p.id)
        val cookie = p.login(code = p.nextCode()).cookie()
        val changed = put("/api/auth/password", cookie, """{"currentPassword":"$PASSWORD","newPassword":"a completely new password"}""")
        assertThat(changed.status).describedAs(changed.contentAsString).isEqualTo(204)
        assertThat(p.secondFactorRows()).describedAs("the second step stays on").isEqualTo(1)
    }

    @Test
    fun `a password change asks the code like a login does, also when it is typed behind the password`() {
        val p = person()
        val cookie = p.turnOn()
        val body = { current: String, code: String? ->
            """{"currentPassword":"$current","newPassword":"a completely new password"""" + (if (code != null) ""","code":"$code"""" else "") + "}"
        }
        put("/api/auth/password", cookie, body(PASSWORD, null)).problem(401, "SECOND_FACTOR_REQUIRED")
        put("/api/auth/password", cookie, body(PASSWORD, "000000")).problem(401, "SECOND_FACTOR_INVALID")
        assertThat(put("/api/auth/password", cookie, body(PASSWORD + p.nextCode(), null)).status).describedAs("typed behind the password").isEqualTo(204)
    }

    @Test
    fun `an export asks the code through the same check, and so does the delete of the account`() {
        val p = person()
        val cookie = p.turnOn()
        post("/api/account/export", cookie, """{"password":"$PASSWORD"}""").problem(401, "SECOND_FACTOR_REQUIRED")
        post("/api/account/export", cookie, """{"password":"$PASSWORD","code":"000000"}""").problem(401, "SECOND_FACTOR_INVALID")
        post("/api/account/export", cookie, """{"password":"$PASSWORD","code":123456}""").problem(400, "INVALID_PARAMETER")
        val export = post("/api/account/export", cookie, """{"password":"$PASSWORD","code":"${p.nextCode()}"}""")
        assertThat(export.status).describedAs(export.contentAsString).isEqualTo(200)

        post("/api/account/delete", cookie, """{"password":"$PASSWORD"}""").problem(401, "SECOND_FACTOR_REQUIRED")
        post("/api/account/delete", cookie, """{"password":"$PASSWORD","code":"000000"}""").problem(401, "SECOND_FACTOR_INVALID")
        assertThat(p.secondFactorRows()).isEqualTo(1)
        val deleted = post("/api/account/delete", cookie, """{"password":"$PASSWORD","code":"${p.nextCode()}"}""")
        assertThat(deleted.status).describedAs(deleted.contentAsString).isEqualTo(204)
        assertThat(p.secondFactorRows()).describedAs("both tables go with the person").isZero()
        assertThat(p.recoveryRows()).isZero()
    }

    @Test
    fun `an export of a person without a second step takes no code and ignores one`() {
        val p = person()
        val cookie = p.cookie()
        assertThat(post("/api/account/export", cookie, """{"password":"$PASSWORD"}""").status).isEqualTo(200)
        assertThat(post("/api/account/export", cookie, """{"password":"$PASSWORD","code":"123456"}""").status).isEqualTo(200)
    }

    @Test
    fun `deleting the person takes both tables with them`() {
        val p = person()
        p.turnOn()
        jdbc.update("DELETE FROM app_user WHERE id = ?", p.id)
        assertThat(p.secondFactorRows()).isZero()
        assertThat(p.recoveryRows()).isZero()
    }

    companion object {
        private val ips = AtomicInteger()
        private val names = AtomicInteger()
        private val clock = MutableClock(Instant.parse("2026-03-15T10:00:00Z"))
        private val keyDir: Path = Files.createTempDirectory("garmincoach-second-factor-key")
        private val keyFile: Path = keyDir.resolve("garmin").resolve("key")
    }
}
