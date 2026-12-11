package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.PASSWORD_CHANGE_REQUIRED
import dev.garmincoach.mobile.api.UNAUTHENTICATED
import dev.garmincoach.mobile.auth.TokenStore
import dev.garmincoach.mobile.auth.deviceLabel
import dev.garmincoach.mobile.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Why a login did not work, as the login screen words it. Unknown user and wrong password are the same on purpose. */
data class LoginError(val kind: Kind, val minutes: Int = 0) {
    enum class Kind { INVALID_CREDENTIALS, TOO_MANY_ATTEMPTS, NETWORK, INVALID_URL, FAILED, EMPTY }
}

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
    private val apiFor: (String) -> GarminCoachApi,
    private val label: () -> String = ::deviceLabel,
    initial: AuthState = AuthState.Checking,
    /** The session check counts as "unreachable" after this long (R12); null = no limit (tests with virtual time). */
    private val sessionTimeoutMs: Long? = 8_000,
) {
    private val _state = MutableStateFlow(initial)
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

    fun notePasswordChanged() {
        _passwordChanged.value = true
    }

    /** ADR 0018: ends all sessions of this user, this one included; then the login screen (as "Uitloggen"). */
    fun logoutAll(): Job = scope.launch {
        _logoutAllFailed.value = false
        try {
            api().logoutAll()
        } catch (e: ApiException) {
            // A 401 already ended the session through the client; anything else leaves the user logged in, and says so.
            if (!(e.status == 401 && e.code == UNAUTHENTICATED)) {
                _logoutAllFailed.value = true
                return@launch
            }
        }
        tokens.clear()
        // ADR 0022 F26.4: the kept describe text goes with the session ("Overal uitloggen" too).
        dev.garmincoach.mobile.settings.FoodDraftStore.clearAll(settings.keyValues)
        // o3-fixes-2 A10: and so does the Garmin mode Vandaag last saw.
        dev.garmincoach.mobile.settings.TodayPrefs.forgetMode(settings.keyValues)
        loginRequired()
    }

    /** The first-login password was chosen: ask the session again (the gate is lifted), with fresh stores. */
    fun passwordChosen(): Job = scope.launch {
        _generation.value += 1
        check()
    }

    private var started = false
    private var cached: Pair<String, GarminCoachApi>? = null

    /** One client per server address, closed when the address changes. */
    private fun api(): GarminCoachApi {
        val url = settings.serverUrl.value
        cached?.let { (u, api) -> if (u == url) return api else api.close() }
        return apiFor(url).also { cached = url to it }
    }

    /** The startup check; a second call does nothing. */
    fun start(): Job {
        if (started) return scope.launch { }
        started = true
        return scope.launch { check() }
    }

    /** "Opnieuw proberen" on the login screen (the address may have changed). */
    fun retry(serverUrl: String): Job = scope.launch {
        checkSeq++
        val keep = canRetryNow()
        if (!settings.setServerUrl(serverUrl)) {
            _state.value = AuthState.LoginRequired(LoginError(LoginError.Kind.INVALID_URL), canRetry = keep)
            return@launch
        }
        _state.value = AuthState.LoginRequired(busy = true, canRetry = keep)
        check()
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
        if (!settings.setServerUrl(serverUrl)) {
            _state.value = AuthState.Unreachable(invalidUrl = true)
            return@launch
        }
        _generation.value += 1
        _canLogOut.value = false
        _state.value = AuthState.Checking
        check()
    }

    /** Settings saved another server address: new stores, and the session of the new server decides what shows. */
    fun serverChanged(): Job = scope.launch {
        checkSeq++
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
        try {
            val answer = (if (sessionTimeoutMs == null) api().sessionAnswer(quick = true) else withTimeoutOrNull(sessionTimeoutMs) { api().sessionAnswer(quick = true) })
                ?: throw ApiException(ApiException.Kind.NETWORK)
            if (mine != checkSeq) return
            val session = answer.session
            // Only a real body is remembered per address: the stand-in of a 404 must never make a later outage open the app.
            if (answer.real) settings.rememberAuthEnabled(session.authEnabled, url)
            when {
                !answer.real && requireReal -> _state.value = AuthState.LoginRequired()
                !session.authEnabled -> ready(canLogOut = false)
                session.authenticated && session.user?.mustChangePassword == true ->
                    mustChange(session.user.username)
                session.authenticated -> ready(canLogOut = true, username = session.user?.username, role = session.user?.role)
                else -> {
                    tokens.clear()
                    loginRequired()
                }
            }
        } catch (e: ApiException) {
            if (mine != checkSeq) return
            fail(e)
        }
    }

    private fun fail(e: ApiException) {
        val unreachable = e.kind == ApiException.Kind.NETWORK || (e.status ?: 0) >= 500
        when {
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

    fun login(serverUrl: String, username: String, password: String): Job = scope.launch {
        checkSeq++
        val keep = canRetryNow()
        if (username.isBlank() || password.isEmpty()) {
            _state.value = AuthState.LoginRequired(LoginError(LoginError.Kind.EMPTY), canRetry = keep)
            return@launch
        }
        val before = settings.serverUrl.value
        if (!settings.setServerUrl(serverUrl)) {
            _state.value = AuthState.LoginRequired(LoginError(LoginError.Kind.INVALID_URL), canRetry = keep)
            return@launch
        }
        _state.value = AuthState.LoginRequired(busy = true, canRetry = keep)
        if (settings.serverUrl.value != before) {
            // Another server: ask its session first. No logins there (or no answer) ends the login; only "login wanted" goes on to the password.
            _generation.value += 1
            check()
            val s = _state.value
            if (!(s is AuthState.LoginRequired && s.error == null)) return@launch
            _state.value = AuthState.LoginRequired(busy = true, canRetry = keep)
        }
        try {
            val token = api().login(username.trim(), password, label())
            if (!tokens.set(token)) {
                _state.value = AuthState.LoginRequired(LoginError(LoginError.Kind.FAILED), canRetry = keep)
                return@launch
            }
            _generation.value += 1
            val name = username.trim().lowercase()
            // The login answer has no flag: ask the session once (exempt from the gate). A rejected token (401
            // UNAUTHENTICATED, the client already deleted it) is the login screen, never the app. Network or server
            // trouble opens the app; a 403 PASSWORD_CHANGE_REQUIRED on the first data call still ends up on the
            // blocking screen. (The generation was bumped above, so the app builds fresh stores either way.)
            val user = try {
                api().session().user
            } catch (e: ApiException) {
                if (e.status == 401 && e.code == UNAUTHENTICATED) {
                    tokens.clear()
                    loginRequired()
                    return@launch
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

    /** Ends the session on the server (the answer does not matter), deletes the token and shows the login screen. */
    fun logout(): Job = scope.launch {
        try {
            api().logout()
        } catch (_: ApiException) {
            // The token goes anyway: a failed request must not leave the user logged in on this device.
        }
        tokens.clear()
        dev.garmincoach.mobile.settings.FoodDraftStore.clearAll(settings.keyValues)
        dev.garmincoach.mobile.settings.TodayPrefs.forgetMode(settings.keyValues)
        loginRequired()
    }

    /** The user started editing after an error: the old message goes, the retry stays (canRetry is its own flag). */
    fun clearError() {
        val s = _state.value
        if (s is AuthState.LoginRequired && s.error != null && !s.busy) _state.value = s.copy(error = null)
    }

    /** From the API client after a `401 UNAUTHENTICATED` (the token is already deleted). */
    fun onUnauthenticated() {
        if (_state.value is AuthState.LoginRequired) return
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
        _canLogOut.value = false
        _username.value = null
        _role.value = null
        _passwordChanged.value = false
        _logoutAllFailed.value = false
        _generation.value += 1
        _state.value = AuthState.LoginRequired()
    }

    private fun failure(e: ApiException): LoginError = when {
        e.kind == ApiException.Kind.NETWORK -> LoginError(LoginError.Kind.NETWORK)
        e.status == 401 && e.code == "INVALID_CREDENTIALS" -> LoginError(LoginError.Kind.INVALID_CREDENTIALS)
        e.status == 429 -> LoginError(LoginError.Kind.TOO_MANY_ATTEMPTS, minutes = minutes(e.retryAfterSeconds))
        else -> LoginError(LoginError.Kind.FAILED)
    }

    /** Whole minutes, rounded up, at least 1 ("Retry-After: 540" -> 9); 0 = the server gave no time. */
    private fun minutes(seconds: Long?): Int = if (seconds == null) 0 else if (seconds <= 60) 1 else ((seconds + 59) / 60).toInt()
}
