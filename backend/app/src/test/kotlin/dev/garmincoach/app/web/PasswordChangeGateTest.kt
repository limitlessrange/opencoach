package dev.garmincoach.app.web

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.auth.AuthenticatedSession
import dev.garmincoach.app.auth.ClientType
import dev.garmincoach.app.auth.CurrentUser
import dev.garmincoach.app.auth.Role
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

/**
 * ADR 0019 U9/U14: the gate on its own, with a session whose user must change the password. Only the typed
 * [AuthProperties.enabled] decides whether it applies (an end-to-end test with auth off has no session to hold).
 */
class PasswordChangeGateTest {
    private fun requestWithMustChangeSession(path: String) = MockHttpServletRequest("GET", path).apply {
        servletPath = path
        SessionRequests.setSession(
            this,
            AuthenticatedSession(CurrentUser(2, "anna", Role.USER), sessionId = 7, client = ClientType.WEB, refreshed = false, mustChangePassword = true),
        )
    }

    /** The status the gate answers, or null when it passed the request on. */
    private fun gate(enabled: Boolean, path: String = "/api/home"): Int? {
        val chain = MockFilterChain()
        val response = MockHttpServletResponse()
        PasswordChangeGate(AuthProperties(enabled = enabled)).doFilter(requestWithMustChangeSession(path), response, chain)
        return if (chain.request != null) null else response.status
    }

    @Test
    fun `with auth on a must-change session is held on api endpoints but not under api auth`() {
        assertThat(gate(enabled = true)).isEqualTo(403)
        assertThat(gate(enabled = true, path = "/api/authx")).describedAs("only the /api/auth/ prefix is exempt").isEqualTo(403)
        assertThat(gate(enabled = true, path = "/api/auth/password")).isNull()
    }

    @Test
    fun `the refusal carries the PASSWORD_CHANGE_REQUIRED code`() {
        val chain = MockFilterChain()
        val response = MockHttpServletResponse()
        PasswordChangeGate(AuthProperties(enabled = true)).doFilter(requestWithMustChangeSession("/api/home"), response, chain)

        assertThat(response.contentAsString).contains("\"code\":\"PASSWORD_CHANGE_REQUIRED\"")
    }

    @Test
    fun `with auth off the gate passes a must-change session through`() {
        assertThat(gate(enabled = false)).isNull()
    }
}
