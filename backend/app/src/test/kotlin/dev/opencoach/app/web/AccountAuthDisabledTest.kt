package dev.opencoach.app.web

import dev.opencoach.app.account.AccountExporter
import dev.opencoach.app.account.AccountInfo
import dev.opencoach.app.account.ExportLanguage
import dev.opencoach.app.account.ExportTickets
import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.auth.UserAdminService
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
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
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.Instant

/**
 * ADR 0049 section 1.3 with `garmincoach.auth.enabled` unset: all four endpoints answer `404 AUTH_DISABLED`, before the shape of the body (also an
 * unreadable one) and before anything is read or done. There is no password to ask then; `deploy/backup.sh` is the way. The collaborators are strict
 * mocks: a call to any of them fails the request.
 */
@WebMvcTest(AccountController::class)
@Import(AccountAuthDisabledTest.Beans::class)
class AccountAuthDisabledTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Beans {
        @Bean fun authProperties() = AuthProperties()
        @Bean fun authService(): AuthService = mockk()
        @Bean fun userAdminService(): UserAdminService = mockk()
        @Bean fun exportTickets() = ExportTickets(MutableClock(Instant.EPOCH), { "t" }, { it })
        @Bean fun accountExporter(): AccountExporter = mockk()
        @Bean fun sessionCookies(properties: AuthProperties) = SessionCookies(properties)
    }

    @Autowired lateinit var mvc: MockMvc

    private fun post(path: String, body: String) = mvc.post(path) {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = body
    }.andReturn().response

    private fun assertDisabled(response: org.springframework.mock.web.MockHttpServletResponse, what: String) {
        assertThat(response.status).describedAs("$what: ${response.contentAsString}").isEqualTo(404)
        assertThat(response.contentAsString).describedAs(what).contains("\"code\":\"AUTH_DISABLED\"")
    }

    @Test
    fun `the state, the export, the download and the delete all answer 404 AUTH_DISABLED`() {
        assertDisabled(mvc.get("/api/account").andReturn().response, "GET /api/account")
        assertDisabled(post("/api/account/export", """{"password":"correct horse battery","lang":"nl"}"""), "POST export")
        assertDisabled(mvc.get("/api/account/export/some-ticket").andReturn().response, "GET download")
        assertDisabled(post("/api/account/delete", """{"password":"correct horse battery"}"""), "POST delete")
    }

    @Test
    fun `it comes before the shape of the body, an unreadable one included`() {
        assertDisabled(post("/api/account/export", """{"password":5}"""), "wrong type")
        assertDisabled(post("/api/account/export", "not json"), "unreadable export")
        assertDisabled(post("/api/account/delete", "{}"), "no password")
        assertDisabled(post("/api/account/delete", "not json"), "unreadable delete")
    }

    @Test
    fun `what carries a ticket, a password or a name answers toString without it`() {
        val info = AccountInfo(1, "anna-LEAK", "USER", Instant.EPOCH)
        assertThat(info.toString()).doesNotContain("anna-LEAK").contains("redacted")
        assertThat(ExportRequest("pw-LEAK", "nl").toString()).doesNotContain("pw-LEAK").contains("redacted")
        assertThat(DeleteAccountRequest("pw-LEAK").toString()).doesNotContain("pw-LEAK").contains("redacted")
        assertThat(ExportTicketResponse("ticket-LEAK", Instant.EPOCH).toString()).doesNotContain("ticket-LEAK").contains("redacted")
        assertThat(ExportLanguage.of("en")).isEqualTo(ExportLanguage.EN)
    }
}
