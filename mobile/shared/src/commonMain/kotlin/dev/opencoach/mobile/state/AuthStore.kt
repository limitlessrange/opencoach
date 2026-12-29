package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.PASSWORD_CHANGE_REQUIRED
import dev.opencoach.mobile.api.UNAUTHENTICATED
import dev.opencoach.mobile.auth.TokenStore
import dev.opencoach.mobile.auth.deviceLabel
import dev.opencoach.mobile.push.NoPushLeaving
import dev.opencoach.mobile.push.PushLeaving
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.text.SecondCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Why a login did not work, as the login screen words it. Unknown user and wrong password are the same on purpose. */
data class LoginError(val kind: Kind, val minutes: Int = 0) {
    enum class Kind { INVALID_CREDENTIALS, TOO_MANY_ATTEMPTS, NETWORK, INVALID_URL, FAILED, EMPTY,

        /** The server field is empty: `server.empty` (ADR 0044 D16). */
        SERVER_EMPTY,

        /** ADR 0049 section 3.3 (#47): the password was right and the account has a second step: `401 SECOND_FACTOR_REQUIRED`. Not an error to show: the login asks for the code. */
        SECOND_REQUIRED,

        /** `401 SECOND_FACTOR_INVALID`: the code was wrong, used or not a code (`second.wrong`). */
        SECOND_INVALID,

        /** `503 SECRETS_KEY_MISSING`: the server cannot open the secret; a recovery code still works (`second.serverKey`). */
        SECOND_KEY_MISSING,
    }
}

/** What the login screen's server field must show now (ADR 0044 D17b). [seq] makes two equal answers two events. */
data class ServerFieldCommand(val seq: Int, val address: String)

/** What the login screen's username field must show now: the typed name back after a failed demo (ADR 0044 D17d). */
data class UsernameCommand(val seq: Int, val username: String)

sealed interface AuthState {
    /** The first session check is running; the app shows a quiet "connecting" state. */
    data object Checking : AuthState

    /** No login needed (local server) or the session is accepted: the app runs. */
    data object Ready : AuthState

    /**
     * ADR 0019 U9: the session is accepted but the user still has the initial password. The app shows one blocking
     * screen (text and "Uitloggen", no link) and makes no data calls; logging out is the only way on.
     */
    data object PasswordChangeRequired : AuthState

    /**
     * The session check found no server (no answer within 4 s / 8 s, or a 5xx) and no stored token or "no login" memory lets the app
     * open anyway. The checking frame says so with "Opnieuw proberen" ([AuthStore.recheck]) and "Ander adres" ([AuthStore.useServer]);
     * [invalidUrl] when the address typed there was not an address. Never a dead end.
     */
    data class Unreachable(val invalidUrl: Boolean = false) : AuthState

    /**
     * A real session answer says the server's api is below [ServerNeed.api] of the app (ADR 0044 section 4, BL-005). The checking frame
     * shows "Werk je server bij" with [version] (null = not told) and [minimum], "Opnieuw proberen" and "Ander adres"; no stores are
     * built and no other request is sent. [invalidUrl]: the address typed there was not an address (the form stays, the field is flagged).
     */
    data class ServerTooOld(val version: String?, val minimum: String, val invalidUrl: Boolean = false) : AuthState

    /**
     * Show the login screen; [busy] while a login or a re-check runs. [canRetry] stays true after a failed session
     * check, whatever the user types or taps next (R10: the app never ends in a state it cannot leave).
     */
    data class LoginRequired(val error: LoginError? = null, val busy: Boolean = false, val canRetry: Boolean = false) : AuthState
}

/**
 * Login and session (ADR 0018 sections 3 and 7, rulings R9-R12). At start `GET /api/auth/session` decides: auth off ->
 * the app as before (any stored token is ignored); auth on and accepted -> the app; otherwise the login screen. A `401
 * UNAUTHENTICATED` anywhere ([onUnauthenticated], wired into the API client) deletes the token and returns to login.
 * [generation] changes whenever the user changes (login, logout, rejected token, another server) so the app builds
 * fresh stores and never shows one user's data to the next. Every path ends in Ready or LoginRequired, never stuck.
 */
class AuthStore(
    private val scope: CoroutineScope,
    private val settings: AppSettings,
    private val tokens: TokenStore,
    private val apiFor: (String) -> OpenCoachApi,
    private val label: () -> String = ::deviceLabel,
    initial: AuthState = AuthState.Checking,
    /** The session check counts as "unreachable" after this long (R12); null = no limit (tests with virtual time). */
    private val sessionTimeoutMs: Long? = 8_000,
    /** What the app needs of the server; tests raise it. */
    private val minServer: ServerNeed = MIN_SERVER,
    /** ADR 0050 A4: what every way out calls first (the phone's notifications end with the login). */
    private val push: PushLeaving = NoPushLeaving,
) {
    private val _state = MutableStateFlow(initial)

    private val _demoServer = MutableStateFlow(false)

    /** The last session answer carried `demo` (ADR 0044 D3), also after the login: the demo refuses every write, so notifications are not asked for (ADR 0050 A2 state 3). */
    val demoServer: StateFlow<Boolean> = _demoServer.asStateFlow()

    private val _demoKnown = MutableStateFlow(false)

    /** A real session answer of the CURRENT server has been read, so [demoServer] is its flag and no longer the "not yet" default. */
    val demoKnown: StateFlow<Boolean> = _demoKnown.asStateFlow()

    private fun noteDemo(demo: Boolean) {
        _demoServer.value = demo
        _demoKnown.value = true
    }

    /** Another server address: what the last one said about a demo is not this server's (ADR 0050 N3). */
    private fun forgetDemo() {
        _demoServer.value = false
        _demoKnown.value = false
    }

    /** [AppSettings.setServerUrl], and the demo flag of the old address goes when the address changed. */
    private fun setServer(url: String): Boolean {
        val before = settings.serverUrl.value
        val ok = settings.setServerUrl(url)
        if (ok && settings.serverUrl.value != before) forgetDemo()
        return ok
    }

    /**
     * The session's demo flag, read now when it is not known yet (the tap of "Meldingen aanzetten" asks before iOS does; ADR 0050 A2). Null = it could not
     * be read. A stand-in answer (a server from before the session path) is no demo.
     */
    suspend fun readDemo(): Boolean? {
        if (_demoKnown.value) return _demoServer.value
        val url = settings.serverUrl.value
        return try {
            val answer = api().sessionAnswer(quick = true)
            if (settings.serverUrl.value != url) return null
            noteAge(answer, url)
            if (answer.real) noteDemo(answer.session.demo != null)
            answer.session.demo != null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: ApiException) {
            null
        }
    }

    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val _generation = MutableStateFlow(0)
    val generation: StateFlow<Int> = _generation.asStateFlow()

    private val _canLogOut = MutableStateFlow(false)

    /** True when this server has logins and this device has a session: Settings shows "Uitloggen". */
    val canLogOut: StateFlow<Boolean> = _canLogOut.asStateFlow()

    private val _username = MutableStateFlow<String?>(null)

    /** Who is logged in (from the session or the login), for "Ingelogd als" in Settings; null when unknown. */
    val username: StateFlow<String?> = _username.asStateFlow()

    private val _role = MutableStateFlow<String?>(null)

    /** The session's role ("ADMIN" or "USER"); null with logins off or when unknown. Decides the admin-only settings pages. */
    val role: StateFlow<String?> = _role.asStateFlow()

    private val _passwordChanged = MutableStateFlow(false)

    /** Wachtwoord wijzigen succeeded in this run: the Account footnote reads `account.changed` instead of the log-out note. */
    val passwordChanged: StateFlow<Boolean> = _passwordChanged.asStateFlow()

    private val _logoutAllFailed = MutableStateFlow(false)

    /** "Overal uitloggen" did not work: the session stays, the Account footnote says so (`account.logoutFailed`). */
    val logoutAllFailed: StateFlow<Boolean> = _logoutAllFailed.asStateFlow()

    private val _logoutAllRefused = MutableStateFlow(false)

    /** With [logoutAllFailed]: the failure was a demo server's `DEMO_READ_ONLY` (the footnote reads `demo.readOnly`). */
    val logoutAllRefused: StateFlow<Boolean> = _logoutAllRefused.asStateFlow()

    fun notePasswordChanged() {
        _passwordChanged.value = true
    }

    /** ADR 0018: ends all sessions of this user, this one included; then the login screen (as "Uitloggen"). */
    fun logoutAll(): Job = scope.launch {
        _logoutAllFailed.value = false
        _logoutAllRefused.value = false
        try {
            api().logoutAll()
        } catch (e: ApiException) {
            // A 401 already ended the session through the client; anything else leaves the user logged in, and says so.
            if (!(e.status == 401 && e.code == UNAUTHENTICATED)) {
                _logoutAllFailed.value = true
                // ADR 0044 D12: a demo server refuses it; the footnote says so instead of "did not work".
                _logoutAllRefused.value = e.isDemoReadOnly
                return@launch
            }
        }
        // ADR 0050 A4: every session of this person is gone on the server, this phone's notification row with it: nothing to ask there.
        push.leave(settings.serverUrl.value, null, delete = false)
        tokens.clear()
        // ADR 0022 F26.4: the kept describe text goes with the session ("Overal uitloggen" too).
        dev.opencoach.mobile.settings.FoodDraftStore.clearAll(settings.keyValues)
        // o3-fixes-2 A10: and so does the Garmin mode Vandaag last saw.
        dev.opencoach.mobile.settings.TodayPrefs.forgetMode(settings.keyValues)
        loginRequired()
    }

    /** The first-login password was chosen: ask the session again (the gate is lifted), with fresh stores. */
    fun passwordChosen(): Job = scope.launch {
        _generation.value += 1
        check()
    }

    private var started = false
    private var cached: Pair<String, OpenCoachApi>? = null

    /** One client per server address, closed when the address changes. */
    private fun api(): OpenCoachApi {
        val url = settings.serverUrl.value
        cached?.let { (u, api) -> if (u == url) return api else api.close() }
        return apiFor(url).also { cached = url to it }
    }

    /** The startup check; a second call does nothing. */
    fun start(): Job {
        if (started) return scope.launch { }
        started = true
        // ADR 0049 section 1.4: an export file never outlives the run that made it.
        dev.opencoach.mobile.export.clearExportFiles()
        // ADR 0044 D10: no server configured: the login screen at once, no network call.
        if (settings.serverUrl.value.isEmpty()) {
            loginRequired()
            return scope.launch { }
        }
        return scope.launch { check() }
    }

    /** "Opnieuw proberen" on the login screen (the address may have changed). */
    fun retry(serverUrl: String): Job {
        // ADR 0044 D17d: the same synchronous guard as login() and tryDemo(): busy is set before the launch, a call while busy does nothing.
        val s = _state.value
        if (s is AuthState.LoginRequired && s.busy) return scope.launch { }
        checkSeq++
        val keep = canRetryNow()
        _demoFailed.value = false
        _state.value = AuthState.LoginRequired(busy = true, canRetry = keep)
        return scope.launch {
            if (!setServer(serverUrl)) {
                _state.value = AuthState.LoginRequired(LoginError(LoginError.Kind.INVALID_URL), canRetry = keep)
                return@launch
            }
            check()
        }
    }

    /** "Opnieuw proberen" on the unreachable frame: the checking frame again, then the session decides. */
    fun recheck(): Job = scope.launch {
        checkSeq++
        _state.value = AuthState.Checking
        check()
    }

    /**
     * "Ander adres" on the unreachable frame: the address is saved (an invalid one stays on the frame, flagged) and checked at once,
     * with fresh stores like any other server change.
     */
    fun useServer(serverUrl: String): Job = scope.launch {
        checkSeq++
        if (!setServer(serverUrl)) {
            val now = _state.value
            _state.value = if (now is AuthState.ServerTooOld) now.copy(invalidUrl = true) else AuthState.Unreachable(invalidUrl = true)
            return@launch
        }
        // ADR 0051 H9: another server is another account's local data: the Friday kept for the old one is not sent to this one.
        dev.opencoach.mobile.settings.PlanningKept.forget(settings.keyValues)
        _generation.value += 1
        _canLogOut.value = false
        _state.value = AuthState.Checking
        check()
    }

    /** Settings saved another server address: new stores, and the session of the new server decides what shows. */
    fun serverChanged(): Job = scope.launch {
        checkSeq++
        forgetDemo()
        dev.opencoach.mobile.settings.PlanningKept.forget(settings.keyValues)
        _generation.value += 1
        _canLogOut.value = false
        check()
    }

    private fun canRetryNow(): Boolean = (_state.value as? AuthState.LoginRequired)?.canRetry == true

    /** Counts the session checks: only the latest one may set the state (an answer for an old address or an old tap is dropped). */
    private var checkSeq = 0

    /**
     * Asks the session (with the quick 4 s / 8 s limit, every time) and sets the state. A result that is no longer the latest check
     * is dropped. [requireReal]: the R9 stand-in for a session 404 does not count as "no logins" (a proxy may 404 one path only):
     * the state is a plain [AuthState.LoginRequired] then, for the caller to word.
     */
    private suspend fun check(requireReal: Boolean = false) {
        val mine = ++checkSeq
        val url = settings.serverUrl.value
        // No server configured (a re-check of the empty default): nothing to ask, the login screen.
        if (url.isEmpty()) {
            loginRequired()
            return
        }
        try {
            val answer = (if (sessionTimeoutMs == null) api().sessionAnswer(quick = true) else withTimeoutOrNull(sessionTimeoutMs) { api().sessionAnswer(quick = true) })
                ?: throw ApiException(ApiException.Kind.NETWORK)
            if (mine != checkSeq) return
            val session = answer.session
            noteAge(answer, url)
            // ADR 0044 section 4: a server below the app's minimum is turned away before anything else; only a real answer can do it.
            if (answer.real && tooOld(session)) {
                serverTooOld(session.server?.version)
                return
            }
            // Only a real body is remembered per address: the stand-in of a 404 must never make a later outage open the app.
            if (answer.real) settings.rememberAuthEnabled(session.authEnabled, url)
            when {
                !answer.real && requireReal -> _state.value = AuthState.LoginRequired()
                !session.authEnabled -> ready(canLogOut = false)
                session.authenticated && session.user?.mustChangePassword == true ->
                    mustChange(session.user.username)
                session.authenticated -> ready(canLogOut = true, username = session.user?.username, role = session.user?.role)
                else -> {
                    // ADR 0050 A4: a login the server does not accept (any more) ends this phone's notifications; there is nothing to ask the server with it.
                    push.leaveInBackground(url, null, delete = false)
                    tokens.clear()
                    loginRequired()
                }
            }
            // ADR 0050 A2 state 3: a demo server says so in every session answer, also to a logged-in caller.
            if (answer.real) noteDemo(session.demo != null)
            // ADR 0050 A4: a session that is open without a login (none needed, or a stored one the server accepts) is a "next login": turning on is allowed again.
            if (_state.value == AuthState.Ready) push.loggedIn()
        } catch (e: ApiException) {
            if (mine != checkSeq) return
            fail(e)
            // The app opened without an answer (a server known to need no login, or a stored login): the same, else the button would do nothing.
            if (_state.value == AuthState.Ready) push.loggedIn()
        }
    }

    private fun tooOld(session: dev.opencoach.mobile.api.AuthSession): Boolean = (session.server?.api ?: 0) < minServer.api

    /** Every real session answer: whether that server is below the minimum, kept per address, for a later start that cannot reach it. */
    private fun noteAge(answer: OpenCoachApi.SessionAnswer, url: String) {
        if (answer.real) settings.rememberTooOld(tooOld(answer.session), answer.session.server?.version, url)
    }

    private fun serverTooOld(version: String?) {
        _canLogOut.value = false
        _username.value = null
        _role.value = null
        _state.value = AuthState.ServerTooOld(version, minServer.version)
    }

    private fun fail(e: ApiException) {
        val unreachable = e.kind == ApiException.Kind.NETWORK || (e.status ?: 0) >= 500
        val tooOld = if (unreachable) settings.lastTooOld() else null
        when {
            // ADR 0044 section 4: a server last known to be below the minimum stays turned away, whatever is stored for it.
            tooOld != null -> serverTooOld(tooOld.ifEmpty { null })
            // The client already deleted the token; busy must not stay on (the callback ignores a LoginRequired state).
            e.status == 401 && e.code == UNAUTHENTICATED -> loginRequired()
            e.status == 403 && e.code == PASSWORD_CHANGE_REQUIRED -> mustChange(_username.value)
            // A server without logins must never trap the user behind a login screen (R10).
            unreachable && settings.lastAuthEnabled() == false -> ready(canLogOut = false)
            // A stored token is kept when the server cannot be asked: screens show their own errors, a later 401 sends
            // the user to login.
            unreachable && tokens.get() != null -> ready(canLogOut = true)
            // No answer from the server: the checking frame becomes "Kan <host> niet bereiken" with a retry and another address.
            unreachable -> _state.value = AuthState.Unreachable()
            else -> _state.value = AuthState.LoginRequired(failure(e), canRetry = true)
        }
    }

    /**
     * The Inloggen button. Busy is set before the launch and a call while busy does nothing (ADR 0044 D17b): two taps in one frame, or
     * Inloggen and "Probeer de demo" together, run one login and typed credentials never go to the other server.
     */
    fun login(serverUrl: String, username: String, password: String, code: String? = null): Job {
        val s = _state.value
        if (s is AuthState.LoginRequired && s.busy) return scope.launch { }
        checkSeq++
        val keep = canRetryNow()
        _demoFailed.value = false
        _accountDeleted.value = false
        _state.value = AuthState.LoginRequired(busy = true, canRetry = keep)
        return scope.launch { runLogin(serverUrl, username, password, keep, code) }
    }

    private suspend fun runLogin(serverUrl: String, username: String, password: String, keep: Boolean, code: String? = null) {
        // ADR 0044 D16: an empty server field says `server.empty`.
        if (serverUrl.isBlank()) {
            _state.value = AuthState.LoginRequired(LoginError(LoginError.Kind.SERVER_EMPTY), canRetry = keep)
            return
        }
        val before = settings.serverUrl.value
        if (!setServer(serverUrl)) {
            _state.value = AuthState.LoginRequired(LoginError(LoginError.Kind.INVALID_URL), canRetry = keep)
            return
        }
        if (settings.serverUrl.value != before) {
            // Another server: ask its session first, before the empty-credentials check (ADR 0044 D17c). No logins there (or no answer) ends
            // the login; only "login wanted" goes on to the credentials.
            _generation.value += 1
            check()
            val s = _state.value
            if (!(s is AuthState.LoginRequired && s.error == null)) return
            _state.value = AuthState.LoginRequired(busy = true, canRetry = keep)
        }
        if (username.isBlank() || password.isEmpty()) {
            _state.value = AuthState.LoginRequired(LoginError(LoginError.Kind.EMPTY), canRetry = keep)
            return
        }
        try {
            val token = api().login(username.trim(), password, label(), code?.let { SecondCode.normalize(it) })
            // ADR 0050 A4: a login that replaces a stored one leaves for the old one first, with the old login (nothing is stored after a logout, so then nothing is asked).
            val replaced = tokens.get()
            if (!tokens.set(token)) {
                _state.value = AuthState.LoginRequired(LoginError(LoginError.Kind.FAILED), canRetry = keep)
                return
            }
            // ADR 0051 H9: a login that replaces another one (an account switch) does not go through loginRequired: the old person's kept Friday goes here.
            if (replaced != null) dev.opencoach.mobile.settings.PlanningKept.forget(settings.keyValues)
            if (replaced != null) push.leaveInBackground(settings.serverUrl.value, replaced)
            push.loggedIn()
            _generation.value += 1
            val name = username.trim().lowercase()
            // The login answer has no flag: ask the session once (exempt from the gate). A rejected token (401
            // UNAUTHENTICATED, the client already deleted it) is the login screen, never the app. Network or server
            // trouble opens the app; a 403 PASSWORD_CHANGE_REQUIRED on the first data call still ends up on the
            // blocking screen. (The generation was bumped above, so the app builds fresh stores either way.)
            val user = try {
                val answer = api().sessionAnswer()
                noteAge(answer, settings.serverUrl.value)
                if (answer.real && tooOld(answer.session)) {
                    serverTooOld(answer.session.server?.version)
                    return
                }
                if (answer.real) noteDemo(answer.session.demo != null)
                answer.session.user
            } catch (e: ApiException) {
                if (e.status == 401 && e.code == UNAUTHENTICATED) {
                    tokens.clear()
                    loginRequired()
                    return
                }
                null
            }
            if (user?.mustChangePassword == true) mustChange(name) else ready(canLogOut = true, username = name, role = user?.role)
        } catch (e: ApiException) {
            if (e.status == 404) {
                // R5: the server has no logins after all: ask the session and open the app only on a real answer. AUTH_DISABLED says so
                // itself; any other 404 (a proxy that lacks only this path) needs a real `authEnabled:false` body. Otherwise: an error, no loop.
                check(requireReal = e.code != "AUTH_DISABLED")
                val s = _state.value
                if (s is AuthState.LoginRequired && s.error == null && !s.busy) {
                    _state.value = AuthState.LoginRequired(failure(e), canRetry = true)
                }
            } else {
                val err = failure(e)
                _state.value = AuthState.LoginRequired(err, canRetry = keep || err.kind == LoginError.Kind.NETWORK)
            }
        }
    }

    /**
     * "Probeer de demo" (ADR 0044 D11): the server becomes [AppSettings.DEMO_SERVER_URL], its session is read, and the `demo` block of it
     * logs in through the normal login path. Every failed attempt (no block, no answer, or the login itself failing) ends busy, restores the
     * previous server and sets [demoFailed] (`demo.unreachable`, D17a). A tap while busy does nothing and so does [login] and [retry] while the
     * demo runs (the busy state is set before the launch, D17b/d). [typedServer] and [typedUsername] are what the fields hold: after a failure
     * [serverField] and [usernameField] say to show them again (D17d). The error line above the Primary stays as it was before the tap.
     * The password is read from the session answer and handed to the one login call; it is never stored or logged.
     */
    fun tryDemo(typedServer: String, typedUsername: String): Job {
        val s = _state.value
        if (s !is AuthState.LoginRequired || s.busy) return scope.launch { }
        val keep = s.canRetry
        val prior = s.error
        _demoFailed.value = false
        _accountDeleted.value = false
        _state.value = AuthState.LoginRequired(prior, busy = true, canRetry = keep)
        _demoBusy.value = true
        showField(AppSettings.DEMO_SERVER_URL)
        return scope.launch {
            try {
                val mine = ++checkSeq
                val before = settings.serverUrl.value
                setServer(AppSettings.DEMO_SERVER_URL)
                _generation.value += 1
                // The demo's name is in the field only after it was written there; a name typed during the run is never overwritten (D11).
                var wroteUsername = false
                val failed = {
                    settings.restoreServerUrl(before)
                    forgetDemo()
                    _generation.value += 1
                    _state.value = AuthState.LoginRequired(prior, canRetry = keep)
                    _demoFailed.value = true
                    showField(typedServer)
                    if (wroteUsername) showUsername(typedUsername)
                }
                val demo = try {
                    val answer = (if (sessionTimeoutMs == null) api().sessionAnswer(quick = true) else withTimeoutOrNull(sessionTimeoutMs) { api().sessionAnswer(quick = true) })
                    answer?.let { noteAge(it, AppSettings.DEMO_SERVER_URL) }
                    // ADR 0044 section 4: a demo server below the app's minimum ends as any demo failure, before its login.
                    answer?.takeIf { it.real && !tooOld(it.session) }?.session?.demo?.takeIf { it.username.isNotBlank() && it.password.isNotEmpty() }
                } catch (_: ApiException) {
                    null
                }
                if (mine != checkSeq) {
                    // Another action took over: the field and the settings must name the same server (D17d).
                    // The demo's name was never written into the field here, so the username is left alone.
                    showField(settings.serverUrl.value)
                    return@launch
                }
                if (demo == null) {
                    failed()
                    return@launch
                }
                _demoUsername.value = demo.username
                wroteUsername = true
                runLogin(AppSettings.DEMO_SERVER_URL, demo.username, demo.password, keep)
                val end = _state.value
                if (end !is AuthState.Ready && end !is AuthState.PasswordChangeRequired) failed()
            } finally {
                _demoUsername.value = null
                _demoBusy.value = false
            }
        }
    }

    private var fieldSeq = 0
    private val _serverField = MutableStateFlow<ServerFieldCommand?>(null)

    /** The address the login screen's server field must show (ADR 0044 D17b): the demo address while it runs, the typed one after a failure. */
    val serverField: StateFlow<ServerFieldCommand?> = _serverField.asStateFlow()

    private fun showField(address: String) {
        _serverField.value = ServerFieldCommand(++fieldSeq, address)
    }

    private val _usernameField = MutableStateFlow<UsernameCommand?>(null)

    /** The username the login screen's field must show after a failed demo: the name the person had typed (D17d). The password is never touched. */
    val usernameField: StateFlow<UsernameCommand?> = _usernameField.asStateFlow()

    private fun showUsername(username: String) {
        _usernameField.value = UsernameCommand(++fieldSeq, username)
    }

    private val _demoFailed = MutableStateFlow(false)

    /** The last "Probeer de demo" failed (no block, no answer, or its login failed): the line under the demo button says `demo.unreachable`. */
    val demoFailed: StateFlow<Boolean> = _demoFailed.asStateFlow()

    private val _demoBusy = MutableStateFlow(false)

    /** True while "Probeer de demo" runs: the busy spinner belongs to that button, not to Inloggen (ADR 0044 D11). */
    val demoBusy: StateFlow<Boolean> = _demoBusy.asStateFlow()

    private val _demoUsername = MutableStateFlow<String?>(null)

    /** The demo account's username while "Probeer de demo" logs in (the login fields show it); null otherwise. Never the password. */
    val demoUsername: StateFlow<String?> = _demoUsername.asStateFlow()

    /** Ends the session on the server (the answer does not matter), deletes the token and shows the login screen. */
    fun logout(): Job = scope.launch {
        // ADR 0050 A4: first this phone's notification row is deleted at this server with this login (a few seconds at most, a failure does not hold the way out up).
        push.leave(settings.serverUrl.value, tokens.get())
        try {
            api().logout()
        } catch (_: ApiException) {
            // The token goes anyway: a failed request must not leave the user logged in on this device.
        }
        tokens.clear()
        dev.opencoach.mobile.settings.FoodDraftStore.clearAll(settings.keyValues)
        dev.opencoach.mobile.settings.TodayPrefs.forgetMode(settings.keyValues)
        dev.opencoach.mobile.export.clearExportFiles()
        loginRequired()
    }

    private val _accountDeleted = MutableStateFlow(false)

    /** The account was deleted from this device in this run: the login screen says `delete.done` once, until the first edit or tap. */
    val accountDeleted: StateFlow<Boolean> = _accountDeleted.asStateFlow()

    /**
     * `POST /api/account/delete` answered 204 (ADR 0049 section 1.4): everything a logout clears, then the login screen with [accountDeleted].
     * The token goes, so does the person's unsent food draft and the Vandaag mode and any export file; the generation changes, so the app
     * builds new stores and none of the person's data stays in memory. Nothing is asked of the server: the session is gone there.
     */
    fun deleted() {
        // ADR 0050 A4: the account and its notification rows are gone on the server; this phone's keys and "on" go at once.
        push.leaveInBackground(settings.serverUrl.value, null, delete = false)
        tokens.clear()
        dev.opencoach.mobile.settings.FoodDraftStore.clearAll(settings.keyValues)
        dev.opencoach.mobile.settings.TodayPrefs.forgetMode(settings.keyValues)
        dev.opencoach.mobile.export.clearExportFiles()
        loginRequired()
        _accountDeleted.value = true
    }

    /** The user started editing after an error: the old message goes, the retry stays (canRetry is its own flag). */
    fun clearError() {
        _accountDeleted.value = false
        val s = _state.value
        if (s is AuthState.LoginRequired && !s.busy) _demoFailed.value = false
        if (s is AuthState.LoginRequired && s.error != null && !s.busy) _state.value = s.copy(error = null)
    }

    /** From the API client after a `401 UNAUTHENTICATED` (the token is already deleted). */
    fun onUnauthenticated() {
        if (_state.value is AuthState.LoginRequired) return
        // ADR 0050 A4: the token is already deleted, so there is no login to ask the server with; the local part ends.
        push.leaveInBackground(settings.serverUrl.value, null, delete = false)
        loginRequired()
    }

    /**
     * From the API client after a `403 PASSWORD_CHANGE_REQUIRED` (ADR 0019 U9). Only a running app moves to the
     * blocking screen: a late answer after logout must not undo the login screen. The token stays (logout needs it).
     */
    fun onPasswordChangeRequired() {
        if (_state.value is AuthState.Ready || _state.value is AuthState.Checking) mustChange(_username.value)
    }

    /**
     * Whose data the app holds right now, for state that belongs to one user on one server (the phone's calendars, ADR 0023): the logged-in
     * user's name, `open` on a server without logins, null when nobody is known (login screen, first-login password, session not read yet).
     */
    fun identity(): String? = when {
        _state.value != AuthState.Ready -> null
        !_canLogOut.value -> "open"
        else -> _username.value?.let { "user:$it" }
    }

    private fun mustChange(username: String?) {
        _canLogOut.value = true
        _username.value = username
        _state.value = AuthState.PasswordChangeRequired
    }

    private fun ready(canLogOut: Boolean, username: String? = null, role: String? = null) {
        _canLogOut.value = canLogOut
        _username.value = username
        _role.value = role
        _state.value = AuthState.Ready
    }

    private fun loginRequired() {
        // ADR 0033 E65: the kept tabs are the person's whose login ends here; gone before the new generation builds new stores.
        dev.opencoach.mobile.settings.ShellMemory.forget(settings.keyValues)
        // ADR 0051 H9: so is the Friday kept for the question about help with planning.
        dev.opencoach.mobile.settings.PlanningKept.forget(settings.keyValues)
        _canLogOut.value = false
        _username.value = null
        _role.value = null
        _passwordChanged.value = false
        _logoutAllFailed.value = false
        _logoutAllRefused.value = false
        _serverField.value = null
        _usernameField.value = null
        _demoFailed.value = false
        _accountDeleted.value = false
        _generation.value += 1
        _state.value = AuthState.LoginRequired()
    }

    private fun failure(e: ApiException): LoginError = when {
        e.kind == ApiException.Kind.NETWORK -> LoginError(LoginError.Kind.NETWORK)
        e.status == 401 && e.code == "INVALID_CREDENTIALS" -> LoginError(LoginError.Kind.INVALID_CREDENTIALS)
        e.status == 401 && e.code == "SECOND_FACTOR_REQUIRED" -> LoginError(LoginError.Kind.SECOND_REQUIRED)
        e.status == 401 && e.code == "SECOND_FACTOR_INVALID" -> LoginError(LoginError.Kind.SECOND_INVALID)
        e.status == 503 && e.code == "SECRETS_KEY_MISSING" -> LoginError(LoginError.Kind.SECOND_KEY_MISSING)
        e.status == 429 -> LoginError(LoginError.Kind.TOO_MANY_ATTEMPTS, minutes = minutes(e.retryAfterSeconds))
        else -> LoginError(LoginError.Kind.FAILED)
    }

    /** Whole minutes, rounded up, at least 1 ("Retry-After: 540" -> 9); 0 = the server gave no time. */
    private fun minutes(seconds: Long?): Int = if (seconds == null) 0 else if (seconds <= 60) 1 else ((seconds + 59) / 60).toInt()
}
