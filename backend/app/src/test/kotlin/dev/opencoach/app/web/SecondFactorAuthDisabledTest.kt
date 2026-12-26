package dev.opencoach.app.web

import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.auth.SecondFactorService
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
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

/**
 * ADR 0049 section 3.2 with `garmincoach.auth.enabled` unset: all five second-step endpoints answer `404 AUTH_DISABLED`, before the shape of the
 * body (also an unreadable one) and before anything is read or done. The collaborators are strict mocks: a call to any of them fails the request.
 */
@WebMvcTest(SecondFactorController::class)
@Import(SecondFactorAuthDisabledTest.Beans::class)
class SecondFactorAuthDisabledTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Beans {
        @Bean fun authProperties() = AuthProperties()
        @Bean fun authService(): AuthService = mockk()
        @Bean fun secondFactorService(): SecondFactorService = mockk()
    }

    @Autowired lateinit var mvc: MockMvc

    @Test
    fun `the state, setup, confirm, new codes and off all answer 404 AUTH_DISABLED, whatever the body`() {
        val responses = listOf(
            mvc.get("/api/auth/second-factor").andReturn().response,
        ) + listOf(
            "setup" to """{"password":"x"}""",
            "setup" to "{}",
            "confirm" to """{"code":123456}""",
            "recovery-codes" to """{"password":"x","code":"123456"}""",
            "off" to "not json",
        ).map { (path, body) ->
            mvc.post("/api/auth/second-factor/$path") {
                contentType = MediaType.APPLICATION_JSON
                header("Origin", ALLOWED_ORIGIN)
                content = body
            }.andReturn().response
        }
        for (response in responses) {
            assertThat(response.status).describedAs(response.contentAsString).isEqualTo(404)
            assertThat(response.contentAsString).contains("\"code\":\"AUTH_DISABLED\"")
        }
    }
}
