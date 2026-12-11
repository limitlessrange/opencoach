package dev.garmincoach.app.web

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@WebMvcTest(ApiExceptionHandlerTest.FailingController::class)
@Import(ApiExceptionHandlerTest.FailingController::class)
class ApiExceptionHandlerTest {

    @TestConfiguration(proxyBeanMethods = false)
    @RestController
    class FailingController {
        @GetMapping("/test/boom")
        fun boom(): String = throw IllegalStateException("secret internal detail: jdbc:postgresql://db/garmincoach")

        @GetMapping("/test/number")
        fun number(@RequestParam n: Int): Int = n
    }

    @Autowired lateinit var mvc: MockMvc

    @Test
    fun `an unexpected exception is a 500 problem+json without internal details`() {
        mvc.get("/test/boom").andExpect {
            status { isInternalServerError() }
            content { contentTypeCompatibleWith("application/problem+json") }
            jsonPath("$.status") { value(500) }
            jsonPath("$.title") { value("Internal Server Error") }
            jsonPath("$.detail") { value("Unexpected error") }
            content { string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))) }
            content { string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("jdbc"))) }
        }
    }

    @Test
    fun `framework errors stay problem+json with their own status`() {
        mvc.get("/test/number?n=abc").andExpect {
            status { isBadRequest() }
            content { contentTypeCompatibleWith("application/problem+json") }
            jsonPath("$.status") { value(400) }
        }
    }
}
