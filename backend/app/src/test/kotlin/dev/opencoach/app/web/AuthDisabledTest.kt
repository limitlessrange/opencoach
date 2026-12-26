package dev.opencoach.app.web

import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.support.ALLOWED_ORIGIN
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put

/** ADR 0018 with `garmincoach.auth.enabled` unset (the default): no login, nothing is enforced. */
@WebMvcTest(AuthController::class)
@Import(AuthDisabledTest.Beans::class)
class AuthDisabledTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Beans {
        @Bean fun authService(): AuthService = mockk()
        @Bean fun authProperties() = AuthProperties()
        @Bean fun demoProperties() = dev.opencoach.app.settings.DemoProperties()
        @Bean fun sessionCookies(properties: AuthProperties) = SessionCookies(properties)
    }

    @Autowired lateinit var mvc: MockMvc

    @Test
    fun `session reports auth disabled and authenticated`() {
        val version = System.getProperty("garmincoach.expected-app-version")
        assertThat(version).isNotBlank()
        mvc.get("/api/auth/session").andReturn().response.contentAsString.let {
            assertThat(it).isEqualTo(
                """{"authEnabled":false,"authenticated":true,"user":null,"server":{"version":"$version","api":${ServerApi.LEVEL}}}""",
            )
        }
    }

    @Test
    fun `login answers 404 AUTH_DISABLED and logout is a no-op 204`() {
        val login = mvc.post("/api/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            content = """{"username":"alex","password":"correct horse battery","client":"WEB"}"""
        }.andReturn().response
        assertThat(login.status).isEqualTo(404)
        assertThat(login.contentAsString).contains("AUTH_DISABLED")
        val logout = mvc.post("/api/auth/logout") { header("Origin", ALLOWED_ORIGIN) }.andReturn().response
        assertThat(logout.status).isEqualTo(204)
    }

    @Test
    fun `password change and logout-all answer 404 AUTH_DISABLED`() {
        for (response in listOf(
            mvc.put("/api/auth/password") {
                contentType = MediaType.APPLICATION_JSON
                header("Origin", ALLOWED_ORIGIN)
                content = """{"currentPassword":"correct horse battery","newPassword":"another long password"}"""
            }.andReturn().response,
            mvc.post("/api/auth/logout-all") { header("Origin", ALLOWED_ORIGIN) }.andReturn().response,
        )) {
            assertThat(response.status).isEqualTo(404)
            assertThat(response.contentAsString).contains("AUTH_DISABLED")
        }
    }

    @Test
    fun `the devices list, ending one and ending the others answer 404 AUTH_DISABLED before anything is read`() {
        for (response in listOf(
            mvc.get("/api/auth/sessions").andReturn().response,
            mvc.delete("/api/auth/sessions/5") { header("Origin", ALLOWED_ORIGIN) }.andReturn().response,
            mvc.delete("/api/auth/sessions/not-a-number") { header("Origin", ALLOWED_ORIGIN) }.andReturn().response,
            mvc.post("/api/auth/sessions/end-others") { header("Origin", ALLOWED_ORIGIN) }.andReturn().response,
        )) {
            assertThat(response.status).isEqualTo(404)
            assertThat(response.contentAsString).contains("\"code\":\"AUTH_DISABLED\"")
        }
    }
}
