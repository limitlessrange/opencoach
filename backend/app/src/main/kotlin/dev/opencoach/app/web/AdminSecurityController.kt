package dev.opencoach.app.web

import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.security.SecurityStatusService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

data class StateResponse(val state: String)

data class BackupResponse(val state: String, val lastAt: Instant?)

data class SecondFactorResponse(val state: String, val admins: Int, val adminsWithout: Int)

/** `GET /api/admin/security` (ADR 0046 section 5): states only, never a password, key, token, role name or path. */
data class SecurityResponse(
    val loginRole: StateResponse,
    val backup: BackupResponse,
    val secondFactor: SecondFactorResponse,
    val version: String,
)

/**
 * The Veiligheid page's read (ADR 0046 sections 1.5 and 5). Admin only, same check order as `/api/admin/users`:
 * `404 AUTH_DISABLED`, `401 UNAUTHENTICATED`, `403 ADMIN_REQUIRED`. Always registered; a GET, so the demo allows it.
 */
@RestController
@RequestMapping("/api/admin/security")
class AdminSecurityController(
    private val service: SecurityStatusService,
    private val properties: AuthProperties,
) {

    @GetMapping
    fun get(http: HttpServletRequest): SecurityResponse {
        requireAdmin(properties, http)
        val status = service.status()
        return SecurityResponse(
            loginRole = StateResponse(status.loginRole.name),
            backup = BackupResponse(status.backup.state.name, status.backup.lastAt),
            // ADR 0049 section 3.5: ACT while an active admin has no second step. An older server says NOT_AVAILABLE (the client decides that).
            secondFactor = SecondFactorResponse(
                state = if (status.adminsWithoutSecondFactor > 0) "ACT" else "OK",
                admins = status.admins,
                adminsWithout = status.adminsWithoutSecondFactor,
            ),
            version = status.version,
        )
    }
}
