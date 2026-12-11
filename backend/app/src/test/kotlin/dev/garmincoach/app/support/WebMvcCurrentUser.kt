package dev.garmincoach.app.support

import dev.garmincoach.app.auth.CurrentUser
import dev.garmincoach.app.auth.Role
import dev.garmincoach.app.web.SessionRequests
import dev.garmincoach.core.TEST_USER
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.web.filter.OncePerRequestFilter

/**
 * A `@WebMvcTest` slice has no [dev.garmincoach.app.web.UserScopeFilter], which sets the current user of every `/api`
 * request in the app. `@Import` this so every request of the slice acts as [TEST_USER] (the user the in-memory fakes
 * of core testFixtures key their short accessors by), and controllers that pass the current user on can be tested.
 */
@TestConfiguration(proxyBeanMethods = false)
class WebMvcCurrentUser {
    @Bean
    fun webMvcCurrentUserFilter(): Filter = object : OncePerRequestFilter() {
        override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
            SessionRequests.setCurrentUser(request, CurrentUser(TEST_USER.value, "owner", Role.ADMIN))
            chain.doFilter(request, response)
        }
    }
}
