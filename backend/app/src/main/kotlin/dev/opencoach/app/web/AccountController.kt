package dev.opencoach.app.web

import dev.opencoach.app.account.AccountExporter
import dev.opencoach.app.account.AccountInfo
import dev.opencoach.app.account.ExportAbortedException
import dev.opencoach.app.account.ExportLanguage
import dev.opencoach.app.account.ExportTickets
import dev.opencoach.app.auth.AuthException
import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.auth.AuthenticatedSession
import dev.opencoach.app.auth.OwnDeletion
import dev.opencoach.app.auth.UserAdminService
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.time.temporal.ChronoUnit

/** `POST /api/account/export`. Fields are read as plain JSON values: a wrong type is `400 INVALID_PARAMETER`, never a coerced value. */
class ExportRequest(val password: Any? = null, val lang: Any? = null, val code: Any? = null) {
    override fun toString() = "ExportRequest(redacted)"
}

/** `POST /api/account/delete`. */
class DeleteAccountRequest(val password: Any? = null, val code: Any? = null) {
    override fun toString() = "DeleteAccountRequest(redacted)"
}

/** What deleting the own account would do (ADR 0049 section 1.3): `ALLOWED`, `OWNER` or `LAST_ADMIN`. */
data class AccountResponse(val delete: String)

/** The one-use ticket of the download; [toString] hides it so that logging the answer can never leak it. */
class ExportTicketResponse(val ticket: String, val expiresAt: Instant) {
    override fun toString() = "ExportTicketResponse(redacted)"
}

/**
 * Your own data and your own account (ADR 0049 section 1.3, #45). Checks in this order, after the filters (Host, Origin, JSON, 401, 403
 * PASSWORD_CHANGE_REQUIRED, 413, 403 DEMO_READ_ONLY): auth off `404 AUTH_DISABLED`, the shape `400`, the state of the account `409`, the password
 * ([AuthService.confirmPassword]), then the action. The export is written on the request's own thread, so the user scope holds.
 */
@RestController
@RequestMapping("/api/account")
class AccountController(
    private val properties: AuthProperties,
    private val auth: AuthService,
    private val users: UserAdminService,
    private val tickets: ExportTickets,
    private val exporter: AccountExporter,
    private val cookies: SessionCookies,
) {

    @GetMapping
    fun account(http: HttpServletRequest): ResponseEntity<AccountResponse> {
        val session = session(http)
        return ResponseEntity.ok().body(AccountResponse(users.ownDeletion(session.user).name))
    }

    @PostMapping("/export")
    fun requestExport(@RequestBody request: ExportRequest, http: HttpServletRequest): ResponseEntity<ExportTicketResponse> {
        val session = session(http)
        val password = request.password as? String
        val lang = request.lang
        val code = request.code
        if (password == null || (lang != null && lang !is String) || (code != null && code !is String)) throw AuthException.invalidParameter()
        // The password comes first (nothing is said before it is right), then 409/429, then the code: a refused export never uses up a second-step code.
        auth.confirmPassword(session.user, password, code) {
            when (val refused = tickets.refusal(session.user.id)) {
                ExportTickets.Issue.Busy -> throw AuthException.exportBusy()
                is ExportTickets.Issue.Limit -> throw AuthException.exportLimit(refused.retryAfterSeconds)
                else -> Unit
            }
        }
        return when (val issue = tickets.issue(session.user.id, session.sessionId, ExportLanguage.of(lang))) {
            is ExportTickets.Issue.Issued -> ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, NO_STORE)
                .body(ExportTicketResponse(issue.ticket, issue.expiresAt.truncatedTo(ChronoUnit.SECONDS)))
            ExportTickets.Issue.Busy -> throw AuthException.exportBusy()
            is ExportTickets.Issue.Limit -> throw AuthException.exportLimit(issue.retryAfterSeconds)
        }
    }

    @GetMapping("/export/{ticket}")
    fun download(@PathVariable ticket: String, http: HttpServletRequest, response: HttpServletResponse) {
        val session = session(http)
        if (http.method == "HEAD") {
            // ADR 0049: a HEAD must not use the ticket up (the GET mapping answers it too): 405, nothing touched.
            response.status = HttpStatus.METHOD_NOT_ALLOWED.value()
            response.setHeader(HttpHeaders.ALLOW, "GET")
            return
        }
        when (val start = tickets.start(ticket, session.user.id, session.sessionId)) {
            ExportTickets.Start.Gone -> throw AuthException.exportTicketGone()
            ExportTickets.Start.Busy -> throw AuthException.exportBusy()
            is ExportTickets.Start.Started -> start.slot.use {
                val own = users.own(session.user)
                val info = AccountInfo(own.id, own.username, own.role.name, own.createdAt)
                response.contentType = "application/zip"
                response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(exporter.fileName()).build().toString())
                response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE)
                response.setHeader("X-Content-Type-Options", "nosniff")
                exporter.export(info, start.language, response.outputStream)
            }
        }
    }

    @PostMapping("/delete")
    fun delete(@RequestBody request: DeleteAccountRequest, http: HttpServletRequest): ResponseEntity<Void> {
        val session = session(http)
        val password = request.password as? String ?: throw AuthException.invalidParameter()
        val code = request.code
        if (code != null && code !is String) throw AuthException.invalidParameter()
        when (users.ownDeletion(session.user)) {
            OwnDeletion.OWNER -> throw AuthException.ownerProtected()
            OwnDeletion.LAST_ADMIN -> throw AuthException.lastAdmin()
            OwnDeletion.ALLOWED -> Unit
        }
        auth.confirmPassword(session.user, password, code)
        users.deleteOwn(session.user)
        tickets.forget(session.user.id)
        val presented = SessionRequests.token(http)
        val answer = ResponseEntity.noContent()
        if (presented == null || presented.fromCookie) answer.header(HttpHeaders.SET_COOKIE, cookies.clear())
        return answer.build()
    }

    /** The body is read before the method runs: an unreadable one repeats the checks that come before the shape (auth off, then `400`). */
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

    /**
     * The export stopped halfway. Once bytes went out, the same exception goes on to the container, which ends the connection: the browser
     * reports a failed download instead of keeping a ZIP that looks whole. Rethrowing the very exception keeps [ApiExceptionHandler]'s catch-all,
     * which would write a JSON body into the ZIP, out of it. Before the first byte the answer is a plain `500`.
     */
    @ExceptionHandler(ExportAbortedException::class)
    fun aborted(e: ExportAbortedException, response: HttpServletResponse): ResponseEntity<ProblemDetail> {
        if (response.isCommitted) throw e
        response.reset()
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error"))
    }

    private fun session(http: HttpServletRequest): AuthenticatedSession {
        if (!properties.enabled) throw AuthException.authDisabled()
        return SessionRequests.session(http) ?: throw AuthException.unauthenticated()
    }

    private companion object {
        const val NO_STORE = "private, no-store"
    }
}
