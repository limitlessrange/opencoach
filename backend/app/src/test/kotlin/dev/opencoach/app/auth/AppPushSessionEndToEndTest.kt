package dev.opencoach.app.auth

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import dev.opencoach.app.push.Base64Url
import dev.opencoach.app.push.P256
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.core.notify.PushDevice
import dev.opencoach.core.notify.port.PushMessage
import dev.opencoach.core.notify.port.PushResult
import dev.opencoach.core.notify.port.PushSender
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.security.interfaces.ECPublicKey
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse battery"
private const val NEW_PASSWORD = "my own password 22"
private const val INITIAL = "initial password 1"

/**
 * ADR 0050 P5 and P6 end to end on real Postgres and a fake relay (WireMock, never the real one): the device of the iPhone app belongs to the login
 * session of the request that made it, and ends with it, whichever way the session ends. Auth is on, the relay is the WireMock server, and its host is also
 * named in `extra-hosts` to show that an address on the relay's host never takes the browsers' path.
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
        "garmincoach.push.allow-insecure-endpoints=true",
        "garmincoach.push.extra-hosts=127.0.0.1",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, AppPushSessionEndToEndTest.TestBeans::class)
class AppPushSessionEndToEndTest {

    /** Runs once inside `accepts`, which the subscribe calls after the login check and before the write: the login ends during the call. */
    class EndingSender(private val real: PushSender) : PushSender {
        override fun accepts(endpoint: String, p256dh: String, auth: String): Boolean {
            val hook = duringSubscribe
            duringSubscribe = null
            hook?.invoke()
            return real.accepts(endpoint, p256dh, auth)
        }

        override fun viaRelay(endpoint: String) = real.viaRelay(endpoint)

        override fun send(device: PushDevice, message: PushMessage): PushResult = real.send(device, message)
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun movableClock() = clock

        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), keyFile)

        companion object {
            @Bean
            @JvmStatic
            fun endingSenders(): BeanPostProcessor = object : BeanPostProcessor {
                override fun postProcessAfterInitialization(bean: Any, beanName: String): Any = if (bean is PushSender) EndingSender(bean) else bean
            }
        }
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var service: AuthService

    private val jdbc: JdbcTemplate get() = postgres.owner
    private val json = JsonMapper.builder().build()
    private val start = Instant.parse("2026-03-15T10:00:00Z")
    private val passwordHash: String by lazy { service.hash(PASSWORD) }
    private val deviceKey = Base64Url.encode(P256.encode(P256.generate().public as ECPublicKey))
    private val deviceAuth = Base64Url.encode(ByteArray(16) { 9 })

    /** Who calls: a bearer token (the app) or a cookie (a browser). */
    private class Who(val bearer: String? = null, val cookie: String? = null)

    @BeforeEach
    fun reset() {
        clock.now = start
        duringSubscribe = null
        jdbc.update("DELETE FROM push_subscription")
        jdbc.update("DELETE FROM auth_session")
        jdbc.update("DELETE FROM app_user WHERE username <> 'alex'")
        jdbc.update("UPDATE app_user SET password_hash = ?, disabled_at = NULL, must_change_password = false WHERE username = 'alex'", passwordHash)
        jdbc.update("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('bert', ?, 'USER', now()) ON CONFLICT DO NOTHING", passwordHash)
        relay.resetAll()
        relay.stubFor(post(urlPathMatching("/v1/push/.*")).willReturn(aResponse().withStatus(201)))
    }

    @AfterEach
    fun clearHook() {
        duringSubscribe = null
    }

    // --- helpers ---

    private fun freshIp() = "10.9.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"

    private fun MockHttpServletRequestDsl.by(who: Who) {
        who.cookie?.let { cookie(Cookie("gc_session", it)) }
        who.bearer?.let { header("Authorization", "Bearer $it") }
        with { it.also { r -> r.remoteAddr = freshIp() } }
    }

    private fun login(username: String, client: String): MvcResult = mvc.post("/api/auth/login") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = """{"username":"$username","password":"$PASSWORD","client":"$client"}"""
        with { it.also { r -> r.remoteAddr = freshIp() } }
    }.andReturn()

    private fun app(username: String = "alex"): Who =
        Who(bearer = Regex(""""token":"([^"]+)"""").find(login(username, "APP").response.contentAsString)!!.groupValues[1])

    private fun web(username: String = "alex"): Who =
        Who(cookie = login(username, "WEB").response.getHeader("Set-Cookie")!!.substringAfter("gc_session=").substringBefore(';'))

    private fun hex(n: Int) = n.toString(16).padStart(64, '0')
    private fun address(n: Int) = "${relay.loopbackUrl}/v1/push/${hex(n)}"

    private fun subscribe(who: Who, endpoint: String, label: String = "iPhone"): MvcResult = mvc.post("/api/notifications/devices") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = """{"endpoint":"$endpoint","keys":{"p256dh":"$deviceKey","auth":"$deviceAuth"},"label":"$label","language":"nl"}"""
        by(who)
    }.andReturn()

    private fun idOf(result: MvcResult): Long = Regex(""""id":(\d+)""").find(result.response.contentAsString)!!.groupValues[1].toLong()

    private fun deviceIds(who: Who): List<Long> {
        val result = mvc.get("/api/notifications/devices") { by(who) }.andReturn()
        assertThat(result.response.status).isEqualTo(200)
        return json.readTree(result.response.contentAsString).toList().map { it.get("id").asLong() }
    }

    private fun test(who: Who, id: Long): MvcResult = mvc.post("/api/notifications/devices/$id/test") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        by(who)
    }.andReturn()

    private fun sessionOf(username: String): Long = checkNotNull(
        jdbc.queryForObject("SELECT max(s.id) FROM auth_session s JOIN app_user u ON u.id = s.user_id WHERE u.username = ?", Long::class.java, username),
    )

    private fun rows(): List<String> = jdbc.queryForList(
        "SELECT u.username || ':' || coalesce(p.session_id::text, 'none') || ':' || p.endpoint FROM push_subscription p JOIN app_user u ON u.id = p.user_id ORDER BY p.id",
        String::class.java,
    ).filterNotNull()

    private fun row(username: String, session: Long?, n: Int) = "$username:${session ?: "none"}:${address(n)}"

    private fun callPost(path: String, who: Who): MvcResult = mvc.post(path) {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        by(who)
    }.andReturn()

    /** A phone: an app login that subscribed at the relay at address [n]. */
    private inner class Phone(val username: String, n: Int) {
        val who = app(username)
        val session = sessionOf(username)
        val device = idOf(subscribe(who, address(n)).also { assertThat(it.response.status).isEqualTo(200) })
    }

    private fun relayRequests(n: Int) = relay.allServeEvents.filter { it.request.url == "/v1/push/${hex(n)}" }

    // --- a, b, f ---

    @Test
    fun `a subscription at the relay from an app session is stored with that session, and the push arrives at the relay without an Authorization header`() {
        val who = app()
        val session = sessionOf("alex")
        val response = subscribe(who, address(1))
        assertThat(response.response.status).isEqualTo(200)
        assertThat(rows()).containsExactly(row("alex", session, 1))
        assertThat(response.response.contentAsString).describedAs("the address and keys never come back").doesNotContain(hex(1), deviceKey, deviceAuth)

        val test = test(who, idOf(response))
        assertThat(test.response.status).isEqualTo(200)
        assertThat(test.response.contentAsString).contains("\"ok\":true")
        relay.verify(
            1,
            postRequestedFor(urlPathEqualTo("/v1/push/${hex(1)}")).withHeader("TTL", equalTo("43200")).withHeader("Content-Encoding", equalTo("aes128gcm")).withoutHeader("Authorization"),
        )
        assertThat(relay.allServeEvents.single().request.body).hasSize(2150)
    }

    @Test
    fun `a web session cannot subscribe at the relay, 400 INVALID_SUBSCRIPTION, and a session id in the body is never read`() {
        val refused = subscribe(web(), address(2))
        assertThat(refused.response.status).isEqualTo(400)
        assertThat(refused.response.contentAsString).contains("INVALID_SUBSCRIPTION")
        assertThat(rows()).isEmpty()

        val other = sessionOf("alex") + 1000
        val body = """{"endpoint":"${address(3)}","sessionId":$other,"session_id":$other,"keys":{"p256dh":"$deviceKey","auth":"$deviceAuth"},"label":"iPhone"}"""
        val who = app()
        val stored = mvc.post("/api/notifications/devices") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            content = body
            by(who)
        }.andReturn()
        assertThat(stored.response.status).isEqualTo(200)
        assertThat(rows()).describedAs("the session of the request, not the body's").containsExactly(row("alex", sessionOf("alex"), 3))
    }

    @Test
    fun `an address on the relay's host that is not the relay's own never takes the browsers' path, even with the host in extra-hosts`() {
        val who = app()
        for (endpoint in listOf("${relay.loopbackUrl}/push/browser-style", "${address(4)}/", "${relay.loopbackUrl}/v1/push/${"a".repeat(63)}")) {
            val result = subscribe(who, endpoint)
            assertThat(result.response.status).describedAs(endpoint).isEqualTo(400)
            assertThat(result.response.contentAsString).contains("INVALID_SUBSCRIPTION")
        }
        assertThat(rows()).isEmpty()
    }

    @Test
    fun `browser devices behave as before, stored with no session from a web or an app login, and they stay when a login ends`() {
        val browser = web()
        val phone = app()
        val a = subscribe(browser, "https://fcm.googleapis.com/fcm/send/one")
        val b = subscribe(phone, "https://updates.push.services.mozilla.com/wpush/v2/two")
        assertThat(a.response.status).isEqualTo(200)
        assertThat(b.response.status).isEqualTo(200)
        assertThat(jdbc.queryForList("SELECT session_id FROM push_subscription", Long::class.javaObjectType)).containsExactly(null, null)
        assertThat(a.response.contentAsString).contains("\"label\":\"iPhone\"", "\"enabled\":true")

        callPost("/api/auth/logout-all", browser)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_subscription", Long::class.java)).describedAs("their rows keep null and live on").isEqualTo(2)
    }

    // --- d: every way a login ends ---

    @Test
    fun `signing out ends this phone's device only`() {
        val observer = web()
        val one = Phone("alex", 11)
        val two = Phone("alex", 12)
        assertThat(deviceIds(observer)).containsExactlyInAnyOrder(one.device, two.device)

        assertThat(callPost("/api/auth/logout", one.who).response.status).isEqualTo(204)

        assertThat(deviceIds(observer)).containsExactly(two.device)
        assertThat(rows()).containsExactly(row("alex", two.session, 12))
        assertThat(test(observer, one.device).response.status).describedAs("no push to it").isEqualTo(404)
        assertThat(relayRequests(11)).isEmpty()
    }

    @Test
    fun `ending a phone from another device ends its device`() {
        val observer = web()
        val one = Phone("alex", 21)
        val two = Phone("alex", 22)

        val ended = mvc.delete("/api/auth/sessions/${one.session}") {
            header("Origin", ALLOWED_ORIGIN)
            by(observer)
        }.andReturn()
        assertThat(ended.response.status).isEqualTo(204)

        assertThat(deviceIds(observer)).containsExactly(two.device)
        assertThat(test(observer, one.device).response.status).isEqualTo(404)
        assertThat(relayRequests(21)).isEmpty()
    }

    @Test
    fun `signing out everywhere ends every device of the person and not the other person's`() {
        val observer = web()
        Phone("alex", 31)
        Phone("alex", 32)
        val berts = Phone("bert", 33)

        assertThat(callPost("/api/auth/logout-all", observer).response.status).isEqualTo(204)

        assertThat(rows()).containsExactly(row("bert", berts.session, 33))
    }

    @Test
    fun `an admin's password reset ends the person's devices and not the admin's`() {
        val admin = app("alex")
        val adminSession = sessionOf("alex")
        val adminPhone = idOf(subscribe(admin, address(41)))
        val berts = Phone("bert", 42)
        val bertId = checkNotNull(jdbc.queryForObject("SELECT id FROM app_user WHERE username = 'bert'", Long::class.java))

        val reset = mvc.put("/api/admin/users/$bertId/password") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            content = """{"initialPassword":"$INITIAL"}"""
            by(admin)
        }.andReturn()
        assertThat(reset.response.status).isEqualTo(204)

        assertThat(rows()).containsExactly(row("alex", adminSession, 41))
        assertThat(deviceIds(admin)).containsExactly(adminPhone)
        assertThat(test(berts.who, berts.device).response.status).describedAs("bert's login is gone").isEqualTo(401)
    }

    @Test
    fun `a new password ends the other phones' devices, and the phone that changed it keeps its own`() {
        val observer = web()
        val here = Phone("alex", 51)
        val other = Phone("alex", 52)

        val changed = mvc.put("/api/auth/password") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            content = """{"currentPassword":"$PASSWORD","newPassword":"$NEW_PASSWORD"}"""
            by(here.who)
        }.andReturn()
        assertThat(changed.response.status).isEqualTo(204)

        assertThat(rows()).containsExactly(row("alex", here.session, 51))
        assertThat(deviceIds(here.who)).containsExactly(here.device)
        assertThat(test(here.who, other.device).response.status).isEqualTo(404)
        assertThat(test(observer, here.device).response.status).describedAs("the web login went with the others").isEqualTo(401)
        assertThat(relayRequests(52)).isEmpty()
    }

    @Test
    fun `an expired session that is not deleted yet ends its device too, from the list and from every send`() {
        val observer = web()
        val expired = Phone("alex", 61)
        val live = Phone("alex", 62)
        jdbc.update("UPDATE auth_session SET expires_at = ? WHERE id = ?", java.sql.Timestamp.from(start.minusSeconds(1)), expired.session)
        assertThat(rows()).describedAs("the row is still there: expired sessions are deleted at somebody's next login").hasSize(2)

        assertThat(deviceIds(observer)).containsExactly(live.device)
        assertThat(test(observer, expired.device).response.status).isEqualTo(404)
        assertThat(test(observer, live.device).response.status).isEqualTo(200)
        assertThat(relayRequests(61)).describedAs("no push to the expired one").isEmpty()
        assertThat(relayRequests(62)).hasSize(1)
    }

    private fun patch(who: Who, id: Long): MvcResult = mvc.patch("/api/notifications/devices/$id") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = """{"label":"Nieuw label"}"""
        by(who)
    }.andReturn()

    @Test
    fun `a PATCH on a phone whose session has expired is 404 and changes nothing, a DELETE of it still works`() {
        val observer = web()
        val expired = Phone("alex", 66)
        val live = Phone("alex", 67)
        assertThat(patch(observer, live.device).response.status).isEqualTo(200)
        jdbc.update("UPDATE auth_session SET expires_at = ? WHERE id = ?", java.sql.Timestamp.from(start.minusSeconds(1)), expired.session)

        assertThat(patch(observer, expired.device).response.status).isEqualTo(404)
        assertThat(jdbc.queryForObject("SELECT label FROM push_subscription WHERE id = ?", String::class.java, expired.device)).isEqualTo("iPhone")
        val removed = mvc.delete("/api/notifications/devices/${expired.device}") {
            header("Origin", ALLOWED_ORIGIN)
            by(observer)
        }.andReturn()
        assertThat(removed.response.status).describedAs("DELETE stays without the session condition").isEqualTo(204)
        assertThat(rows()).containsExactly(row("alex", live.session, 67))
    }

    @Test
    fun `a relay device without a session, left from before the logins were turned on, is gone from list and send, and registering again brings it back with the session`() {
        val observer = web()
        val phone = Phone("alex", 68)
        // A browser's row: no session, and it stays (the relay's host is no browser host here, so the row is written directly).
        val browser = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO push_subscription (user_id, endpoint, p256dh, auth, label, created_at) " +
                    "SELECT id, 'https://fcm.googleapis.com/fcm/send/browser-68', ?, ?, 'Mac', now() FROM app_user WHERE username = 'alex' RETURNING id",
                Long::class.java, deviceKey, deviceAuth,
            ),
        )
        // What a server without logins stored (ADR 0050 P5): the same row, with no session.
        jdbc.update("UPDATE push_subscription SET session_id = NULL WHERE id = ?", phone.device)
        assertThat(rows()).contains(row("alex", null, 68))

        assertThat(deviceIds(observer)).describedAs("gone from the list").containsExactly(browser)
        assertThat(test(observer, phone.device).response.status).describedAs("and from the send").isEqualTo(404)
        assertThat(patch(observer, phone.device).response.status).isEqualTo(404)
        assertThat(relayRequests(68)).isEmpty()

        val again = subscribe(phone.who, address(68))
        assertThat(again.response.status).isEqualTo(200)
        assertThat(idOf(again)).describedAs("the same device").isEqualTo(phone.device)
        assertThat(rows()).contains(row("alex", phone.session, 68))
        assertThat(deviceIds(observer)).containsExactly(phone.device, browser)
        assertThat(test(phone.who, phone.device).response.status).isEqualTo(200)
        assertThat(relayRequests(68)).hasSize(1)
    }

    @Test
    fun `a logout whose transaction is not committed yet and a POST of that session at the same time leave no device, and the POST is 401`() {
        val who = app()
        val session = sessionOf("alex")
        val pool = Executors.newSingleThreadExecutor()
        val postOutcome = try {
            // Its own connection: the shared owner connection must stay in autocommit for every other test.
            java.sql.DriverManager.getConnection(postgres.url, postgres.user, postgres.secret).use { logout ->
                logout.autoCommit = false
                logout.prepareStatement("DELETE FROM auth_session WHERE id = ?").use { it.setLong(1, session); check(it.executeUpdate() == 1) }
                // The logout holds the session's row, uncommitted: the POST still sees the session, passes its login check and waits at the write.
                val post = pool.submit(Callable { subscribe(who, address(111)) })
                val deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos()
                while (jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND datname = current_database()", Long::class.java) == 0L) {
                    check(System.nanoTime() < deadline) { "the POST never waited for the logout's row" }
                    check(!post.isDone) { "the POST was not held back by the logout's row" }
                    Thread.sleep(25)
                }
                logout.commit()
                post.get(20, TimeUnit.SECONDS)
            }
        } finally {
            pool.shutdownNow()
        }

        assertThat(postOutcome.response.status).describedAs("the login ended while the device was written").isEqualTo(401)
        assertThat(rows()).describedAs("no device is left").isEmpty()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_session WHERE id = ?", Long::class.java, session)).isZero()
    }

    // --- e ---

    @Test
    fun `the same address from a second session of the person moves the device to it, and the first session ending leaves it`() {
        val first = Phone("alex", 71)
        val reinstalled = app()
        val second = sessionOf("alex")
        val again = subscribe(reinstalled, address(71))
        assertThat(again.response.status).isEqualTo(200)
        assertThat(idOf(again)).describedAs("one device, not two").isEqualTo(first.device)
        assertThat(rows()).containsExactly(row("alex", second, 71))

        callPost("/api/auth/logout", first.who)
        assertThat(rows()).describedAs("the old login ending does not end the moved device").containsExactly(row("alex", second, 71))
        assertThat(test(reinstalled, first.device).response.status).isEqualTo(200)
    }

    @Test
    fun `two people on one phone each have their own row, and neither sees or deletes the other's`() {
        val alexPhone = Phone("alex", 81)
        val bert = app("bert")
        val bertSession = sessionOf("bert")
        val bertDevice = idOf(subscribe(bert, address(81)))

        assertThat(bertDevice).isNotEqualTo(alexPhone.device)
        assertThat(rows()).containsExactlyInAnyOrder(row("alex", alexPhone.session, 81), row("bert", bertSession, 81))
        assertThat(deviceIds(alexPhone.who)).containsExactly(alexPhone.device)
        assertThat(deviceIds(bert)).containsExactly(bertDevice)

        val foreign = mvc.delete("/api/notifications/devices/$bertDevice") {
            header("Origin", ALLOWED_ORIGIN)
            by(alexPhone.who)
        }.andReturn()
        assertThat(foreign.response.status).isEqualTo(404)
        assertThat(test(alexPhone.who, bertDevice).response.status).isEqualTo(404)
        assertThat(rows()).hasSize(2)
    }

    // --- h ---

    @Test
    fun `the relay's 410 deletes the device, 503 and 429 keep it and rest it`() {
        val phone = Phone("alex", 91)
        relay.stubFor(post(urlPathMatching("/v1/push/.*")).willReturn(aResponse().withStatus(503)))
        val busy = test(phone.who, phone.device)
        assertThat(busy.response.contentAsString).contains("\"ok\":false", "\"reason\":\"SERVICE_ERROR\"")
        assertThat(jdbc.queryForObject("SELECT enabled AND last_failure_at IS NOT NULL FROM push_subscription", Boolean::class.java)).describedAs("503: on, failure noted").isTrue()

        relay.stubFor(post(urlPathMatching("/v1/push/.*")).willReturn(aResponse().withStatus(429)))
        assertThat(test(phone.who, phone.device).response.contentAsString).contains("\"reason\":\"RATE_LIMITED\"")
        assertThat(jdbc.queryForObject("SELECT enabled FROM push_subscription", Boolean::class.java)).describedAs("429: still on").isTrue()

        relay.stubFor(post(urlPathMatching("/v1/push/.*")).willReturn(aResponse().withStatus(410)))
        assertThat(test(phone.who, phone.device).response.contentAsString).contains("\"reason\":\"GONE\"")
        assertThat(rows()).describedAs("410: Apple's own word, the device is deleted").isEmpty()
    }

    // --- the session that ends during the call, and P6 ---

    @Test
    fun `a session that ends during the call is 401 and nothing is stored`() {
        val who = app()
        val session = sessionOf("alex")
        duringSubscribe = { jdbc.update("DELETE FROM auth_session WHERE id = ?", session) }

        val result = subscribe(who, address(101))

        assertThat(result.response.status).isEqualTo(401)
        assertThat(result.response.contentAsString).contains("UNAUTHENTICATED")
        assertThat(rows()).isEmpty()
    }

    @Test
    fun `P6 the app asks where to subscribe and gets the relay, and needs a login to ask`() {
        val answer = mvc.get("/api/notifications/app-push") { by(app()) }.andReturn()
        assertThat(answer.response.status).isEqualTo(200)
        assertThat(answer.response.contentAsString).isEqualTo("""{"relay":"${relay.loopbackUrl}"}""")
        assertThat(mvc.get("/api/notifications/app-push").andReturn().response.status).isEqualTo(401)
    }

    companion object {
        private val ips = AtomicInteger()
        private val clock = MutableClock(Instant.parse("2026-03-15T10:00:00Z"))
        private val keyDir: Path = Files.createTempDirectory("garmincoach-app-push-key")
        private val keyFile: Path = keyDir.resolve("garmin").resolve("key")
        private val relay = loopbackWireMock()

        @Volatile
        var duringSubscribe: (() -> Unit)? = null

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.push.relay") { relay.loopbackUrl }
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            relay.stop()
        }
    }
}
