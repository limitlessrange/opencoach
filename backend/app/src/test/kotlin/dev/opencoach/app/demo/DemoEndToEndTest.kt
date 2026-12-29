package dev.opencoach.app.demo

import dev.opencoach.app.config.DemoExit
import dev.opencoach.app.config.DemoRestartJob
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.PostgresTestContainer
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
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
import org.springframework.core.env.Environment
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.request
import org.springframework.scheduling.annotation.Scheduled
import org.junit.jupiter.api.extension.ExtendWith
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.stream.Stream

private const val DEMO_PASSWORD = "a long public password"

/** ADR 0044 section 5.1 D3, D4, D5b and D6 with demo mode on, against real Postgres (the wipe D5a is in [DemoStartupTest]). */
@SpringBootTest(
    properties = [
        // D15: Spring's boolean conversion also reads "1" as true: the typed flag is the only gate, so everything below must still be on.
        "garmincoach.demo.enabled=1",
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=Demo",
        "garmincoach.auth.password=$DEMO_PASSWORD",
        "garmincoach.coach.provider=fake",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class, DemoEndToEndTest.TestBeans::class)
@ExtendWith(OutputCaptureExtension::class)
class DemoEndToEndTest {

    class RecordingExit : DemoExit {
        val statuses = CopyOnWriteArrayList<Int>()
        override fun exit(status: Int) {
            statuses += status
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun recordingExit() = RecordingExit()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var exit: RecordingExit
    @Autowired lateinit var job: DemoRestartJob
    @Autowired lateinit var environment: Environment
    @Autowired lateinit var jdbc: JdbcTemplate

    private val ips = AtomicInteger()
    private fun freshIp() = "10.7.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"

    private fun MockHttpServletRequestDsl.fromIp(ip: String) {
        with { it.also { r -> r.remoteAddr = ip } }
    }

    private fun login(password: String = DEMO_PASSWORD, ip: String = freshIp()): MvcResult = mvc.post("/api/auth/login") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = """{"username":"demo","password":"$password","client":"WEB"}"""
        fromIp(ip)
    }.andReturn()

    private fun demoCookie() = login().response.getHeader("Set-Cookie")!!.substringAfter("gc_session=").substringBefore(';')

    private fun send(method: String, path: String, cookie: String?, body: String = "{}"): MvcResult = mvc.request(HttpMethod.valueOf(method), path) {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = body
        if (cookie != null) cookie(Cookie("gc_session", cookie))
        fromIp(freshIp())
    }.andReturn()

    @Test
    fun `the session answer announces the demo account, also without a session, and the user stays a null key`() {
        val body = mvc.get("/api/auth/session") { fromIp(freshIp()) }.andReturn().response.contentAsString
        val version = System.getProperty("garmincoach.expected-app-version")
        assertThat(version).isNotBlank()
        assertThat(body).isEqualTo(
            """{"authEnabled":true,"authenticated":false,"user":null,"server":{"version":"$version","api":${dev.opencoach.app.web.ServerApi.LEVEL}},"demo":{"username":"demo","password":"$DEMO_PASSWORD"}}""",
        )
    }

    @Test
    fun `the announced account logs in`() {
        assertThat(login().response.status).isEqualTo(204)
    }

    @ParameterizedTest(name = "{0} {1} is refused")
    @MethodSource("refused")
    fun `every refused request of D4 answers 403 DEMO_READ_ONLY for the demo user`(method: String, path: String) {
        val response = send(method, path, demoCookie()).response
        assertThat(response.status).isEqualTo(403)
        assertThat(response.contentAsString).contains(""""code":"DEMO_READ_ONLY"""").contains(""""title":"Not available in the demo"""")
    }

    @ParameterizedTest(name = "{0} {1} without a session stays 401")
    @MethodSource("refused")
    fun `a refused path without a session keeps the 401 of authentication`(method: String, path: String) {
        val response = send(method, path, cookie = null).response
        assertThat(response.status).isEqualTo(401)
        assertThat(response.contentAsString).contains("UNAUTHENTICATED")
    }

    @ParameterizedTest(name = "{0} {1} stays open")
    @MethodSource("open")
    fun `siblings of refused rows are not refused by the demo filter`(method: String, path: String) {
        val response = send(method, path, demoCookie()).response
        assertThat(response.contentAsString).doesNotContain("DEMO_READ_ONLY")
        assertThat(response.status).isNotEqualTo(403)
    }

    @Test
    fun `a refused password change and logout-all change nothing, the session and the password still work`() {
        val cookie = demoCookie()
        val change = send("PUT", "/api/auth/password", cookie, """{"currentPassword":"$DEMO_PASSWORD","newPassword":"another long password"}""")
        assertThat(change.response.status).isEqualTo(403)
        assertThat(change.response.contentAsString).contains("DEMO_READ_ONLY")
        assertThat(send("POST", "/api/auth/logout-all", cookie).response.status).isEqualTo(403)
        assertThat(mvc.get("/api/auth/session") { cookie(Cookie("gc_session", cookie)); fromIp(freshIp()) }.andReturn().response.contentAsString)
            .contains(""""authenticated":true""")
        assertThat(login().response.status).isEqualTo(204)
    }

    @Test
    fun `what visitors try stays writable and an estimate stays pure computation`() {
        val cookie = demoCookie()
        val journal = mvc.put("/api/journal/yesterday/SAUNA", cookie)
        assertThat(journal.response.status).isEqualTo(200)
        val estimate = mvc.request(HttpMethod.POST, "/api/coach/connection/estimate") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            content = """{"baseUrl":"https://generativelanguage.googleapis.com/v1beta/openai/","model":"gemini-3.1-flash-lite"}"""
            cookie(Cookie("gc_session", cookie))
            fromIp(freshIp())
        }.andReturn()
        assertThat(estimate.response.status).isEqualTo(200)
    }

    private fun MockMvc.put(path: String, cookie: String) = request(HttpMethod.PUT, path) {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = "{}"
        cookie(Cookie("gc_session", cookie))
        fromIp(freshIp())
    }.andReturn()

    @Test
    fun `eleven wrong passwords for demo from rotating IPs do not block a correct login from a fresh IP`() {
        repeat(11) { assertThat(login(password = "wrong wrong wrong", ip = "10.8.0.${it + 1}").response.status).isEqualTo(401) }
        assertThat(login(ip = "10.8.1.1").response.status).isEqualTo(204)
    }

    @Test
    fun `the per-IP limit stays in demo mode`() {
        val ip = "10.8.2.1"
        repeat(5) { assertThat(login(password = "wrong wrong wrong", ip = ip).response.status).isEqualTo(401) }
        assertThat(login(ip = ip).response.status).isEqualTo(429)
    }

    @Test
    fun `the restart job ends the process with status 0 through the injected exit, and its cron is the configured one`() {
        exit.statuses.clear()
        job.restart()
        assertThat(exit.statuses).containsExactly(0)

        val scheduled = DemoRestartJob::class.java.getMethod("restart").getAnnotation(Scheduled::class.java)
        assertThat(environment.resolvePlaceholders(scheduled.cron)).isEqualTo("0 30 4 * * *")
        assertThat(environment.resolvePlaceholders(scheduled.zone)).isEqualTo("UTC")
    }

    @Test
    fun `the admin security read is allowed in the demo`() {
        val response = send("GET", "/api/admin/security", demoCookie()).response
        assertThat(response.status).describedAs(response.contentAsString).isEqualTo(200)
        assertThat(response.contentAsString).contains(""""secondFactor":{"state":"ACT","admins":1,"adminsWithout":1}""")
    }

    @Test
    fun `the demo user exists with the normalized name`() {
        assertThat(jdbc.queryForList("SELECT username FROM app_user", String::class.java)).containsExactly("demo")
    }

    companion object {
        @JvmStatic
        fun refused(): Stream<Arguments> = Stream.of(
            "PUT" to "/api/auth/password",
            "POST" to "/api/auth/logout-all",
            "POST" to "/api/admin/users",
            "PUT" to "/api/admin/users/1/disabled",
            "PUT" to "/api/admin/users/1/password",
            "DELETE" to "/api/admin/users/1",
            "PUT" to "/api/garmin/key",
            "DELETE" to "/api/garmin/key",
            "PUT" to "/api/coach/connection",
            "DELETE" to "/api/coach/connection",
            "POST" to "/api/coach/connection/models",
            "PUT" to "/api/admin/mealie",
            "PUT" to "/api/integrations/mealie",
            "DELETE" to "/api/integrations/mealie",
            "POST" to "/api/integrations/calendar/feeds",
            "PUT" to "/api/integrations/calendar/devices/abc",
            "POST" to "/api/notifications/devices",
            "POST" to "/api/notifications/devices/5/test",
            "POST" to "/api/feedback",
            // D15
            "PUT" to "/api/functions/food",
            "PUT" to "/api/functions/garmin",
            // ADR 0051 section 6.1: the answer to "Hulp bij plannen" and the report that the question was on a screen (H7.6).
            "PUT" to "/api/functions/planning",
            "PUT" to "/api/functions/planning/asked",
            "DELETE" to "/api/energy",
            // ADR 0049 rule 6: every POST, PUT and DELETE under /api/account (the shared demo account is neither exported nor deleted).
            "POST" to "/api/account/export",
            "POST" to "/api/account/delete",
            "PUT" to "/api/account",
            "DELETE" to "/api/account/export/abc",
            // ADR 0049 section 2.5: the demo's one shared history is not shortened by a visitor (the nightly job would delete it).
            "PUT" to "/api/account/retention",
            // ADR 0046 section 2.3: a visitor does not switch the demo's routes (turning them off deletes the stored points for everyone).
            "PUT" to "/api/account/routes",
            // ADR 0049 section 3 rule 6: the sessions are other visitors' devices (every method, GET too), and nobody sets a second step on the shared account.
            "GET" to "/api/auth/sessions",
            "DELETE" to "/api/auth/sessions/5",
            "POST" to "/api/auth/sessions/end-others",
            "POST" to "/api/auth/second-factor/setup",
            "POST" to "/api/auth/second-factor/confirm",
            "POST" to "/api/auth/second-factor/recovery-codes",
            "POST" to "/api/auth/second-factor/off",
        ).map { Arguments.of(it.first, it.second) }

        /** Siblings of refused rows that must stay open: never 403 DEMO_READ_ONLY. */
        @JvmStatic
        fun open(): Stream<Arguments> = Stream.of(
            "GET" to "/api/admin/users",
            "GET" to "/api/admin/security",
            "GET" to "/api/account",
            "GET" to "/api/account/export/abc",
            "GET" to "/api/account/retention",
            "GET" to "/api/account/retention/preview",
            "GET" to "/api/account/routes",
            "GET" to "/api/auth/second-factor",
            "DELETE" to "/api/integrations/calendar/feeds/1",
            "PATCH" to "/api/notifications/devices/1",
            "DELETE" to "/api/energy/moments/1",
            // ADR 0022 F36: saved meals are food writes like the entries, so the demo keeps them open.
            "POST" to "/api/food/meals",
            "PUT" to "/api/food/meals/1",
            "DELETE" to "/api/food/meals/1",
            "POST" to "/api/food/days/2026-01-01/meals",
        ).map { Arguments.of(it.first, it.second) }
    }
}
