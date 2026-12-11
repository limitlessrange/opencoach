package dev.garmincoach.app.web

import dev.garmincoach.app.auth.AuthProperties
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class SessionCookiesTest {
    @Test
    fun `the cookie is HttpOnly, SameSite=Strict, Path=slash, 30 days and Secure by default`() {
        val cookie = SessionCookies(AuthProperties()).issue("tok")
        assertThat(cookie).startsWith("gc_session=tok;").contains("HttpOnly").contains("SameSite=Strict").contains("Path=/")
            .contains("Max-Age=2592000").contains("Secure")
    }

    @Test
    fun `Secure is absent when cookie-secure is false`() {
        val cookie = SessionCookies(AuthProperties(cookieSecure = false)).issue("tok")
        assertThat(cookie).doesNotContain("Secure").contains("HttpOnly").contains("SameSite=Strict")
    }

    @Test
    fun `clearing sets Max-Age 0`() {
        assertThat(SessionCookies(AuthProperties()).clear()).startsWith("gc_session=;").contains("Max-Age=0")
    }
}
