package dev.opencoach.app.web

import dev.opencoach.app.auth.AuthException
import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.auth.AuthenticatedSession
import dev.opencoach.app.auth.SecondFactorService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.time.temporal.ChronoUnit

/** `POST /api/auth/second-factor/setup`. Fields are read as plain JSON values: a wrong type is `400 INVALID_PARAMETER`. */
class SecondFactorSetupRequest(val password: Any? = null) {
    override fun toString() = "(redacted)"
}

/** `POST /api/auth/second-factor/confirm`. */
class SecondFactorConfirmRequest(val code: Any? = null) {
    override fun toString() = "(redacted)"
}

/** `POST /api/auth/second-factor/recovery-codes` and `/off`: the password and a code of the phone or a recovery code. */
class SecondFactorProofRequest(val password: Any? = null, val code: Any? = null) {
    override fun toString() = "(redacted)"
}

data class SecondFactorStateResponse(val on: Boolean, val since: Instant?, val recoveryCodesLeft: Int)

class SecondFactorSetupResponse(val secret: String, val otpauthUri: String) {
    override fun toString() = "(redacted)"
}

class RecoveryCodesResponse(val recoveryCodes: List<String>) {
    override fun toString() = "(redacted)"
}

/**
 * The second step at login (ADR 0049 section 3.2, #47). Order after the filters: login off `404 AUTH_DISABLED`, the shape `400`, the state of the account
 * `409`, the password and the code ([AuthService.confirmPassword]), then the action. An answer with a secret or codes is `Cache-Control: private, no-store`.
 */
@RestController
@RequestMapping("/api/auth/second-factor")
class SecondFactorController(
    private val properties: AuthProperties,
    private val auth: AuthService,
    private val secondFactor: SecondFactorService,
) {

    @GetMapping
    fun state(http: HttpServletRequest): SecondFactorStateResponse {
        val state = secondFactor.state(session(http).user.id)
        return SecondFactorStateResponse(state.on, state.since?.truncatedTo(ChronoUnit.SECONDS), state.recoveryCodesLeft)
    }

    @PostMapping("/setup")
    fun setup(@RequestBody request: SecondFactorSetupRequest, http: HttpServletRequest): ResponseEntity<SecondFactorSetupResponse> {
        val user = session(http).user
        val password = request.password as? String ?: throw AuthException.invalidParameter()
        if (secondFactor.isOn(user.id)) throw AuthException.secondFactorOn()
        auth.confirmPassword(user, password)
        val setup = secondFactor.setup(user)
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE).body(SecondFactorSetupResponse(setup.secret, setup.otpauthUri))
    }

    @PostMapping("/confirm")
    fun confirm(@RequestBody request: SecondFactorConfirmRequest, http: HttpServletRequest): ResponseEntity<RecoveryCodesResponse> {
        val user = session(http).user
        val code = request.code as? String ?: throw AuthException.invalidParameter()
        val codes = secondFactor.confirm(user, code)
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE).body(RecoveryCodesResponse(codes))
    }

    @PostMapping("/recovery-codes")
    fun recoveryCodes(@RequestBody request: SecondFactorProofRequest, http: HttpServletRequest): ResponseEntity<RecoveryCodesResponse> {
        val user = session(http).user
        val (password, code) = proof(request)
        if (!secondFactor.isOn(user.id)) throw AuthException.secondFactorOff()
        auth.confirmPassword(user, password, code)
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE).body(RecoveryCodesResponse(secondFactor.newRecoveryCodes(user.id)))
    }

    @PostMapping("/off")
    fun off(@RequestBody request: SecondFactorProofRequest, http: HttpServletRequest): ResponseEntity<Void> {
        val user = session(http).user
        val (password, code) = proof(request)
        if (!secondFactor.isOn(user.id)) throw AuthException.secondFactorOff()
        auth.confirmPassword(user, password, code)
        secondFactor.clear(user.id)
        return ResponseEntity.noContent().header(HttpHeaders.CACHE_CONTROL, NO_STORE).build()
    }

    /** The body is read before the method runs: an unreadable one repeats the checks that come before the shape (login off, then `400`). */
    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun unreadable(http: HttpServletRequest): ResponseEntity<ProblemDetail> {
        val e = try {
            session(http)
            AuthException.invalidParameter()
        } catch (refused: AuthException) {
            refused
        }
        return ResponseEntity.status(e.status).body(ProblemDetail.forStatus(e.status).also { it.setProperty("code", e.code) })
    }

    private fun proof(request: SecondFactorProofRequest): Pair<String, String?> {
        val password = request.password as? String
        val code = request.code
        if (password == null || (code != null && code !is String)) throw AuthException.invalidParameter()
        return password to code
    }

    private fun session(http: HttpServletRequest): AuthenticatedSession {
        if (!properties.enabled) throw AuthException.authDisabled()
        return SessionRequests.session(http) ?: throw AuthException.unauthenticated()
    }

    private companion object {
        const val NO_STORE = "private, no-store"
    }
}
