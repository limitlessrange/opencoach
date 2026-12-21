package dev.opencoach.app.web

import dev.opencoach.app.auth.AuthException
import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.auth.AuthenticatedSession
import dev.opencoach.app.auth.ClientType
import dev.opencoach.app.auth.normalizeUsername
import dev.opencoach.app.config.DemoProperties
import dev.opencoach.app.food.AppVersion
import com.fasterxml.jackson.annotation.JsonInclude
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** `toString` hides the password so that logging or debugging the request can never leak it. */
data class LoginRequest(val username: String?, val password: String?, val client: String?, val label: String? = null) {
    override fun toString() = "LoginRequest(***)"
}

data class ChangePasswordRequest(val currentPassword: String?, val newPassword: String?) {
    override fun toString() = "ChangePasswordRequest(***)"
}

data class TokenResponse(val token: String) {
    override fun toString() = "TokenResponse(***)"
}

/** ADR 0019 U9: [mustChangePassword] true means every endpoint outside `/api/auth/` answers 403 PASSWORD_CHANGE_REQUIRED. */
data class SessionUserResponse(val username: String, val role: String, val mustChangePassword: Boolean)

/** ADR 0044 D3: the public demo account, announced to every caller of the session endpoint. [toString] hides the password. */
data class DemoAccountResponse(val username: String, val password: String) {
    override fun toString() = "DemoAccountResponse(***)"
}

/** ADR 0044 section 4: [version] is the server's app version, [api] its API level ([ServerApi.LEVEL]). */
data class ServerInfoResponse(val version: String, val api: Int)

/** [demo] is absent from the JSON (not null) unless demo mode is on; `user` stays a key even when null; [server] is always there. */
data class SessionResponse(
    val authEnabled: Boolean,
    val authenticated: Boolean,
    val user: SessionUserResponse?,
    val server: ServerInfoResponse,
    @get:JsonInclude(JsonInclude.Include.NON_NULL) val demo: DemoAccountResponse? = null,
)

/** ADR 0018 section 3. With auth disabled only `GET /session` and an idempotent logout work; the rest answer 404 AUTH_DISABLED. */
@RestController
@RequestMapping("/api/auth")
class AuthController(
    private val service: AuthService,
    private val properties: AuthProperties,
    private val cookies: SessionCookies,
    private val demo: DemoProperties,
) {

    @PostMapping("/login")
    fun login(@RequestBody request: LoginRequest, http: HttpServletRequest): ResponseEntity<Any> {
        requireEnabled()
        val username = request.username
        val password = request.password
        val client = ClientType.entries.firstOrNull { it.name == request.client }
        val label = request.label?.trim()?.takeIf { it.isNotEmpty() }
        // No length cap on username or password: an over-long one is just a wrong one (R14, 401, counted).
        if (username.isNullOrBlank() || password.isNullOrEmpty() || client == null || (label != null && label.length > MAX_LABEL)) {
            throw AuthException.invalidLogin()
        }
        val result = service.login(username, password, client, label, ClientIp.of(http))
        // A browser that logs in again with a still-valid cookie must not leave the old session behind.
        SessionRequests.token(http)?.takeIf { it.fromCookie }?.let { service.logout(it.value) }
        return when (result.client) {
            ClientType.WEB -> ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.issue(result.token)).build()
            ClientType.APP -> ResponseEntity.ok(TokenResponse(result.token))
        }
    }

    @GetMapping("/session")
    fun session(http: HttpServletRequest): SessionResponse {
        val server = ServerInfoResponse(AppVersion.current, ServerApi.LEVEL)
        if (!properties.enabled) return SessionResponse(authEnabled = false, authenticated = true, user = null, server = server)
        val session = SessionRequests.session(http)
        return SessionResponse(
            true,
            session != null,
            session?.let { SessionUserResponse(it.user.username, it.user.role.name, it.mustChangePassword) },
            server,
            demoAccount(),
        )
    }

    private fun demoAccount(): DemoAccountResponse? {
        if (!demo.enabled) return null
        val username = normalizeUsername(properties.username) ?: return null
        val password = properties.password ?: return null
        return DemoAccountResponse(username, password)
    }

    @PutMapping("/password")
    fun changePassword(@RequestBody request: ChangePasswordRequest, http: HttpServletRequest): ResponseEntity<Void> {
        val session = currentSession(http)
        val current = request.currentPassword
        val new = request.newPassword
        if (current == null || new == null) throw AuthException.invalidLogin()
        service.changePassword(session.user, session, current, new)
        return ResponseEntity.noContent().build()
    }

    /** Idempotent: no or an unknown session still gives 204. The cookie is cleared unless a bearer token was used. */
    @PostMapping("/logout")
    fun logout(http: HttpServletRequest): ResponseEntity<Void> {
        val presented = SessionRequests.token(http)
        if (properties.enabled && presented != null) service.logout(presented.value)
        val response = ResponseEntity.noContent()
        if (presented == null || presented.fromCookie) response.header(HttpHeaders.SET_COOKIE, cookies.clear())
        return response.build()
    }

    @PostMapping("/logout-all")
    fun logoutAll(http: HttpServletRequest): ResponseEntity<Void> {
        service.logoutAll(currentSession(http).user)
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.clear()).build()
    }

    private fun requireEnabled() {
        if (!properties.enabled) throw AuthException.authDisabled()
    }

    private fun currentSession(http: HttpServletRequest): AuthenticatedSession {
        requireEnabled()
        return SessionRequests.session(http) ?: throw AuthException.unauthenticated()
    }

    private companion object {
        const val MAX_LABEL = 60
    }
}
