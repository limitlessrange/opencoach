package dev.opencoach.app.web

import dev.opencoach.app.account.OwnRoutes
import dev.opencoach.app.account.RoutesPut
import dev.opencoach.app.auth.AuthException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class RoutesResponse(val on: Boolean)

/**
 * ADR 0046 section 2.3: whether the server keeps the CURRENT person's routes (default off, no row). Turning them off removes every stored point for
 * good, so it needs `"confirmed": true` (else `409 ROUTES_CONFIRM_REQUIRED`, nothing changes). The person comes from [UserScopeFilter]; the demo
 * refuses the PUT in [DemoReadOnlyFilter]. No password: it is the person's own choice about their own data.
 */
@RestController
@RequestMapping("/api/account/routes")
class RoutesController(private val routes: OwnRoutes) {

    @GetMapping
    fun choice(http: HttpServletRequest): RoutesResponse = RoutesResponse(routes.isOn(http.userId().value))

    @PutMapping
    fun save(@RequestBody(required = false) body: Any?, http: HttpServletRequest): RoutesResponse {
        val map = body as? Map<*, *> ?: throw InvalidParameterException("The body must be a JSON object")
        val on = map["on"] as? Boolean ?: throw InvalidParameterException("on must be true or false")
        val confirmed = when (val value = map["confirmed"]) {
            null -> false
            is Boolean -> value
            else -> throw InvalidParameterException("confirmed must be true or false")
        }
        return when (val result = routes.put(http.userId().value, on, confirmed)) {
            is RoutesPut.Saved -> RoutesResponse(result.on)
            RoutesPut.ConfirmRequired -> throw AuthException.routesConfirmRequired()
        }
    }
}
