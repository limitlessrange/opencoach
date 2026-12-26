package dev.opencoach.app.demo

import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.PostgresTestContainer
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put

private const val PASSWORD = "correct horse battery"

/** ADR 0044 D1: with the flag off (the default) the demo mode is inert: no `demo` key, the filter and the restart job do nothing, the password change works. */
@SpringBootTest(
    properties = [
        "garmincoach.demo.enabled=false",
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
@Import(PostgresTestContainer::class, DemoOffTest.TestBeans::class)
class DemoOffTest {
    @Autowired lateinit var exit: DemoEndToEndTest.RecordingExit
    @Autowired lateinit var job: dev.opencoach.app.config.DemoRestartJob
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var context: ApplicationContext

    private fun MockHttpServletRequestDsl.fromIp(ip: String) {
        with { it.also { r -> r.remoteAddr = ip } }
    }

    @Test
    fun `the raw session JSON has no demo key, and user stays a null key`() {
        val body = mvc.get("/api/auth/session") { fromIp("10.9.0.1") }.andReturn().response.contentAsString
        val version = System.getProperty("garmincoach.expected-app-version")
        assertThat(body).isEqualTo(
            """{"authEnabled":true,"authenticated":false,"user":null,"server":{"version":"$version","api":${dev.opencoach.app.web.ServerApi.LEVEL}}}""",
        )
    }

    @Test
    fun `the restart job does nothing with the flag off`() {
        exit.statuses.clear()
        job.restart()
        assertThat(exit.statuses).isEmpty()
        assertThat(context.getBean(dev.opencoach.app.settings.DemoProperties::class.java).enabled).isFalse()
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        fun recordingExit() = DemoEndToEndTest.RecordingExit()
    }

    @Test
    fun `a password change works as before`() {
        val login = mvc.post("/api/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            content = """{"username":"alex","password":"$PASSWORD","client":"WEB"}"""
            fromIp("10.9.0.2")
        }.andReturn()
        val token = login.response.getHeader("Set-Cookie")!!.substringAfter("gc_session=").substringBefore(';')
        val changed = mvc.put("/api/auth/password") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            content = """{"currentPassword":"$PASSWORD","newPassword":"another long password"}"""
            cookie(Cookie("gc_session", token))
            fromIp("10.9.0.3")
        }.andReturn()
        assertThat(changed.response.status).isEqualTo(204)
    }
}
