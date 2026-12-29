package dev.opencoach.mobile

import dev.opencoach.mobile.api.APP_ORIGIN
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.AuthSession
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.ServerInfo
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.auth.TokenVault
import dev.opencoach.mobile.auth.VaultRead
import dev.opencoach.mobile.auth.VaultTokenStore
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.auth
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.state.LoginError
import dev.opencoach.mobile.state.MIN_SERVER
import dev.opencoach.mobile.state.ServerNeed
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0018 section 3 and 7 on the app: the contract examples, the startup branches, the token rules. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AuthTest {
    private val URL = "https://garmin.example.com"
    private val json = headersOf(HttpHeaders.ContentType, "application/problem+json")
    private val ok = headersOf(HttpHeaders.ContentType, "application/json")

    private val sessionOff = """{"authEnabled":false,"authenticated":true,"user":null}"""
    private val sessionOnAnonymous = """{"authEnabled":true,"authenticated":false,"user":null}"""
    private val sessionOnUser = """{"authEnabled":true,"authenticated":true,"user":{"username":"alex","role":"ADMIN"}}"""
    private val unauthenticated = """{"type":"about:blank","title":"Unauthorized","status":401,"code":"UNAUTHENTICATED"}"""
    private val invalidCredentials = """{"type":"about:blank","title":"Unauthorized","status":401,"code":"INVALID_CREDENTIALS"}"""
    private val tooMany = """{"type":"about:blank","title":"Too Many Requests","status":429,"code":"TOO_MANY_ATTEMPTS"}"""

    private class Server(val respond: (HttpRequestData) -> Triple<HttpStatusCode, String, io.ktor.http.Headers>) {
        val requests = ConcurrentLog<HttpRequestData>()
        val bodies = ConcurrentLog<String>()
        var hang = false
        /** Holds a request until the lambda returns (a test's gate). */
        var hold: (suspend (HttpRequestData) -> Unit)? = null
    }

    private fun tokenStore(initial: String?, server: String = URL): InMemoryTokenStore =
        InMemoryTokenStore().also { it.useServer(server); if (initial != null) it.set(initial) }

    private fun server(respond: (HttpRequestData) -> Triple<HttpStatusCode, String, io.ktor.http.Headers>) = Server(respond)

    private fun Server.client() = HttpClient(MockEngine { req ->
        requests += req
        bodies += req.body.toByteArray().decodeToString()
        if (hang) awaitCancellation()
        hold?.invoke(req)
        val (status, body, headers) = respond(req)
        respond(body, status, headers)
    })

    private class Fixture(val server: Server, val tokens: InMemoryTokenStore, val settings: AppSettings, val auth: AuthStore, val api: () -> OpenCoachApi)

    private fun TestScopeHolder.fixture(
        initialToken: String?,
        server: Server,
        lastAuthEnabled: Boolean? = null,
        tokens: InMemoryTokenStore = tokenStore(initialToken),
        /** The stored server address; null = a fresh install with none (ADR 0044 D10). */
        storedUrl: String? = URL,
        initialState: AuthState = AuthState.Checking,
        minServer: ServerNeed = MIN_SERVER,
    ): Fixture {
        val initial = mutableMapOf<String, String>()
        if (storedUrl != null) initial[AppSettings.SERVER_URL] = storedUrl
        if (lastAuthEnabled != null) initial["${AppSettings.AUTH_ENABLED}:$URL"] = lastAuthEnabled.toString()
        val settings = AppSettings(InMemoryStore(initial), tokens)
        lateinit var store: AuthStore
        val apiFor = { url: String -> OpenCoachApi(url, server.client(), tokens, onUnauthenticated = { store.onUnauthenticated() }, onPasswordChangeRequired = { store.onPasswordChangeRequired() }) }
        store = AuthStore(scope, settings, tokens, apiFor, label = { "iPhone" }, initial = initialState,
            // Virtual time jumps ahead while the mock engine works on a real thread, so a limit would fire at once: only the hanging server gets the 8 s limit.
            sessionTimeoutMs = if (server.hang) 8_000 else null, minServer = minServer)
        return Fixture(server, tokens, settings, store) { apiFor(URL) }
    }

    private class TestScopeHolder(val scope: CoroutineScope)

    private fun runAuth(block: suspend TestScopeHolder.() -> Unit) = runTest {
        block(TestScopeHolder(CoroutineScope(UnconfinedTestDispatcher(testScheduler))))
    }

    private fun sessionServer(body: String) = server { Triple(HttpStatusCode.OK, body, ok) }

    // ---- startup branches

    @Test
    fun `auth off goes straight to the app and ignores a stored token`() = runAuth {
        val f = fixture("stale", sessionServer(sessionOff))
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals("stale", f.tokens.get())
        assertEquals(false, f.auth.canLogOut.value)
        assertEquals("https://garmin.example.com/api/auth/session", f.server.requests.single().url.toString())
    }

    @Test
    fun `auth on without a token shows the login screen`() = runAuth {
        val f = fixture(null, sessionServer(sessionOnAnonymous))
        f.auth.start().join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
    }

    @Test
    fun `auth on with a valid token goes to the app and offers logout`() = runAuth {
        val f = fixture("tok", sessionServer(sessionOnUser))
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals("Bearer tok", f.server.requests.single().headers[HttpHeaders.Authorization])
        assertTrue(f.auth.canLogOut.value)
    }

    @Test
    fun `the identity names the logged in user and is nobody on the login screen`() = runAuth {
        // ADR 0023: what belongs to one user on one server (the phone's calendars) is keyed by this.
        val anon = fixture(null, sessionServer(sessionOnAnonymous))
        assertNull(anon.auth.identity(), "before the session is read nobody is known")
        anon.auth.start().join()
        assertNull(anon.auth.identity(), "the login screen: nobody")
        val user = fixture("tok", sessionServer(sessionOnUser))
        user.auth.start().join()
        assertEquals("user:alex", user.auth.identity())
        user.auth.logout().join()
        assertNull(user.auth.identity(), "after logout nobody")
        val off = fixture("x", sessionServer(sessionOff))
        off.auth.start().join()
        assertEquals("open", off.auth.identity(), "a server without logins has one anonymous scope")
    }

    @Test
    fun `auth on with a rejected token deletes it and shows the login screen`() = runAuth {
        val f = fixture("old", sessionServer(sessionOnAnonymous))
        f.auth.start().join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        assertNull(f.tokens.get())
    }

    @Test
    fun `an unreachable server keeps a stored token and the app open`() = runAuth {
        val f = fixture("tok", server { throw IllegalStateException("offline") })
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals("tok", f.tokens.get())
    }

    @Test
    fun `an unreachable server without a token shows the unreachable frame`() = runAuth {
        val f = fixture(null, server { throw IllegalStateException("offline") })
        f.auth.start().join()
        assertEquals(AuthState.Unreachable(), f.auth.state.value)
    }

    @Test
    fun `the first session check carries a 4 s connect and an 8 s total timeout and other calls none`() = runAuth {
        val f = fixture(null, sessionServer(sessionOnAnonymous))
        f.auth.start().join()
        assertFailsWith<ApiException> { f.api().home() } // the answer is a session body: only the request matters here
        val timeouts = f.server.requests.toList().associate { it.url.encodedPath to it.getCapabilityOrNull(HttpTimeoutCapability) }
        val session = timeouts.getValue("/api/auth/session")
        assertEquals(4_000L, session?.connectTimeoutMillis)
        assertEquals(8_000L, session?.requestTimeoutMillis)
        assertEquals(8_000L, session?.socketTimeoutMillis)
        assertNull(timeouts["/api/home"])
    }

    @Test
    fun `a recheck asks the session again and leaves the unreachable frame when the server answers`() = runAuth {
        var online = false
        val f = fixture(null, server { if (!online) throw IllegalStateException("offline"); Triple(HttpStatusCode.OK, sessionOff, ok) })
        f.auth.start().join()
        assertEquals(AuthState.Unreachable(), f.auth.state.value)
        assertEquals(1, f.server.requests.size)
        online = true
        f.auth.recheck().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals(2, f.server.requests.size)
    }

    @Test
    fun `another address from the unreachable frame is saved and checked at once`() = runAuth {
        val f = fixture(null, server { req ->
            if (req.url.host == "other.example.com") Triple(HttpStatusCode.OK, sessionOnAnonymous, ok) else throw IllegalStateException("offline")
        })
        f.auth.start().join()
        assertEquals(AuthState.Unreachable(), f.auth.state.value)
        f.auth.useServer("https://other.example.com").join()
        assertEquals("https://other.example.com", f.settings.serverUrl.value)
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        assertEquals("other.example.com", f.server.requests.last().url.host)
    }

    @Test
    fun `another address that is no address stays on the unreachable frame and asks nothing`() = runAuth {
        val f = fixture(null, server { throw IllegalStateException("offline") })
        f.auth.start().join()
        f.auth.useServer("not a url").join()
        assertEquals(AuthState.Unreachable(invalidUrl = true), f.auth.state.value)
        assertEquals(1, f.server.requests.size)
        assertEquals(URL, f.settings.serverUrl.value)
    }

    @Test
    fun `another address without logins opens the app straight away`() = runAuth {
        val f = fixture(null, server { req ->
            if (req.url.host == "other.example.com") Triple(HttpStatusCode.OK, sessionOff, ok) else throw IllegalStateException("offline")
        })
        f.auth.start().join()
        f.auth.useServer("https://other.example.com").join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals(false, f.auth.canLogOut.value)
    }

    @Test
    fun `a new address typed on the login screen asks the session before any password is sent`() = runAuth {
        val f = fixture(null, server { req ->
            if (req.url.host == "other.example.com") Triple(HttpStatusCode.OK, sessionOff, ok) else Triple(HttpStatusCode.OK, sessionOnAnonymous, ok)
        })
        f.auth.start().join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        f.auth.login("https://other.example.com", "alex", "pw").join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals("https://other.example.com", f.settings.serverUrl.value)
        assertTrue(f.server.requests.none { it.url.encodedPath == "/api/auth/login" })
    }

    @Test
    fun `a login answered with a bare 404 re-checks the session and opens the app`() = runAuth {
        val f = fixture(null, server { req ->
            if (req.url.encodedPath == "/api/auth/login") Triple(HttpStatusCode.NotFound, "", ok) else Triple(HttpStatusCode.OK, sessionOff, ok)
        })
        f.auth.login(URL, "alex", "pw").join()
        assertEquals(AuthState.Ready, f.auth.state.value)
    }

    // ---- login

    private fun loginServer(status: HttpStatusCode, body: String, headers: io.ktor.http.Headers = ok) = server { req ->
        if (req.url.encodedPath == "/api/auth/login") Triple(status, body, headers) else Triple(HttpStatusCode.OK, "{}", ok)
    }

    @Test
    fun `login posts the contract body with the app Origin and stores the token`() = runAuth {
        val f = fixture(null, loginServer(HttpStatusCode.OK, """{"token":"q3Ftoken"}"""))
        f.auth.login("https://garmin.example.com", " alex ", "correct horse battery").join()
        // The login, then one session read for the ADR 0019 password flag.
        assertEquals(2, f.server.requests.size)
        val (req, sessionReq) = f.server.requests
        assertEquals("https://garmin.example.com/api/auth/session", sessionReq.url.toString())
        assertEquals(HttpMethod.Post, req.method)
        assertEquals("https://garmin.example.com/api/auth/login", req.url.toString())
        assertEquals(APP_ORIGIN, req.headers[HttpHeaders.Origin])
        assertNull(req.headers[HttpHeaders.Authorization])
        assertEquals("""{"username":"alex","password":"correct horse battery","client":"APP","label":"iPhone"}""", f.server.bodies.first())
        assertEquals("q3Ftoken", f.tokens.get())
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertTrue(f.auth.canLogOut.value)
    }

    @Test
    fun `the device label is cut to 60 characters`() = runTest {
        val s = loginServer(HttpStatusCode.OK, """{"token":"t"}""")
        OpenCoachApi("https://x", s.client()).login("a", "b", "n".repeat(80))
        assertEquals("n".repeat(60), Regex("\"label\":\"(n+)\"").find(s.bodies.single())?.groupValues?.get(1))
    }

    @Test
    fun `later requests carry the bearer token on reads and writes but Origin only on writes`() = runAuth {
        val s = server { Triple(HttpStatusCode.OK, """{"result":"STARTED"}""", ok) }
        val f = fixture(null, loginServer(HttpStatusCode.OK, """{"token":"tok1"}"""))
        f.auth.login("https://garmin.example.com", "alex", "pw").join()
        val api = OpenCoachApi("https://garmin.example.com", s.client(), f.tokens)
        api.requestSync()
        runCatching { api.syncStatus() }
        val (post, get) = s.requests
        assertEquals("Bearer tok1", post.headers[HttpHeaders.Authorization])
        assertEquals(APP_ORIGIN, post.headers[HttpHeaders.Origin])
        assertEquals("Bearer tok1", get.headers[HttpHeaders.Authorization])
        assertNull(get.headers[HttpHeaders.Origin])
    }

    @Test
    fun `no token means no Authorization header`() = runTest {
        val s = server { Triple(HttpStatusCode.OK, "{}", ok) }
        runCatching { OpenCoachApi("https://x", s.client(), tokenStore(null, "https://x")).syncStatus() }
        assertNull(s.requests.single().headers[HttpHeaders.Authorization])
    }

    @Test
    fun `wrong credentials show one message and store nothing`() = runAuth {
        val f = fixture(null, loginServer(HttpStatusCode.Unauthorized, invalidCredentials, json))
        f.auth.login("https://garmin.example.com", "alex", "wrong").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.INVALID_CREDENTIALS)), f.auth.state.value)
        assertNull(f.tokens.get())
    }

    @Test
    fun `too many attempts reads the minutes from Retry-After`() = runAuth {
        val retry = headersOf(HttpHeaders.ContentType to listOf("application/problem+json"), HttpHeaders.RetryAfter to listOf("540"))
        val f = fixture(null, loginServer(HttpStatusCode.TooManyRequests, tooMany, retry))
        f.auth.login("https://garmin.example.com", "alex", "wrong").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.TOO_MANY_ATTEMPTS, minutes = 9)), f.auth.state.value)
    }

    @Test
    fun `a network failure on login is its own message`() = runAuth {
        val f = fixture(null, server { throw IllegalStateException("offline") })
        f.auth.login("https://garmin.example.com", "alex", "pw").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.NETWORK), canRetry = true), f.auth.state.value)
    }

    @Test
    fun `an invalid address and empty fields are caught before any request`() = runAuth {
        val f = fixture(null, sessionServer(sessionOnAnonymous))
        f.auth.login("not a url", "alex", "pw").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.INVALID_URL)), f.auth.state.value)
        f.auth.login("https://garmin.example.com", "  ", "").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.EMPTY)), f.auth.state.value)
        assertTrue(f.server.requests.isEmpty())
    }

    @Test
    fun `an unexpected login error is a generic message`() = runAuth {
        val f = fixture(null, loginServer(HttpStatusCode.InternalServerError, "{}", json))
        f.auth.login("https://garmin.example.com", "alex", "pw").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.FAILED)), f.auth.state.value)
    }

    // ---- 401, logout, server address

    @Test
    fun `a 401 UNAUTHENTICATED deletes the token and returns to login`() = runAuth {
        val f = fixture("tok", server { req ->
            if (req.url.encodedPath == "/api/auth/session") Triple(HttpStatusCode.OK, sessionOnUser, ok) else Triple(HttpStatusCode.Unauthorized, unauthenticated, json)
        })
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        val before = f.auth.generation.value
        val e = assertFailsWith<ApiException> { f.api().home() }
        assertEquals("UNAUTHENTICATED", e.code)
        assertNull(f.tokens.get())
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        assertTrue(f.auth.generation.value > before)
        assertEquals(false, f.auth.canLogOut.value)
    }

    @Test
    fun `a 401 with another code is a normal error`() = runAuth {
        val f = fixture("tok", server { req ->
            if (req.url.encodedPath == "/api/auth/session") Triple(HttpStatusCode.OK, sessionOnUser, ok) else Triple(HttpStatusCode.Unauthorized, invalidCredentials, json)
        })
        f.auth.start().join()
        assertFailsWith<ApiException> { f.api().home() }
        assertEquals("tok", f.tokens.get())
        assertEquals(AuthState.Ready, f.auth.state.value)
    }

    @Test
    fun `a late 401 for an old token does not end a newer session`() = runTest {
        val tokens = tokenStore("old", "https://x")
        var ended = false
        val s = server { tokens.set("new"); Triple(HttpStatusCode.Unauthorized, unauthenticated, json) }
        val api = OpenCoachApi("https://x", s.client(), tokens, onUnauthenticated = { ended = true })
        assertFailsWith<ApiException> { api.home() }
        assertEquals("new", tokens.get())
        assertEquals(false, ended)
    }

    // ---- ADR 0019 U9: password change required

    private val sessionMustChange =
        """{"authEnabled":true,"authenticated":true,"user":{"username":"sanne","role":"USER","mustChangePassword":true}}"""
    private val passwordChangeRequired =
        """{"type":"about:blank","title":"Forbidden","status":403,"code":"PASSWORD_CHANGE_REQUIRED"}"""

    @Test
    fun `the session flag mustChangePassword shows the blocking state and keeps the token`() = runAuth {
        val f = fixture("tok", sessionServer(sessionMustChange))
        f.auth.start().join()
        assertEquals(AuthState.PasswordChangeRequired, f.auth.state.value)
        assertEquals("tok", f.tokens.get())
        assertTrue(f.auth.canLogOut.value)
        assertEquals("sanne", f.auth.username.value)
    }

    @Test
    fun `a session without the mustChangePassword field means false`() = runAuth {
        val f = fixture("tok", sessionServer(sessionOnUser))
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals(false, ApiJson.decodeFromString(AuthSession.serializer(), sessionOnUser).user?.mustChangePassword)
    }

    @Test
    fun `a 403 PASSWORD_CHANGE_REQUIRED on a data call shows the blocking state and is not retried`() = runAuth {
        val f = fixture("tok", server { req ->
            if (req.url.encodedPath == "/api/auth/session") Triple(HttpStatusCode.OK, sessionOnUser, ok) else Triple(HttpStatusCode.Forbidden, passwordChangeRequired, json)
        })
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        val e = assertFailsWith<ApiException> { f.api().home() }
        assertEquals(403, e.status)
        assertEquals(AuthState.PasswordChangeRequired, f.auth.state.value)
        assertEquals("tok", f.tokens.get())
        // One session check and exactly one data call: nothing was retried.
        assertEquals(listOf("/api/auth/session", "/api/home"), f.server.requests.map { it.url.encodedPath })
    }

    @Test
    fun `a login whose session has the flag opens the blocking state`() = runAuth {
        val f = fixture(null, server { req ->
            when (req.url.encodedPath) {
                "/api/auth/login" -> Triple(HttpStatusCode.OK, """{"token":"t1"}""", ok)
                else -> Triple(HttpStatusCode.OK, sessionMustChange, ok)
            }
        })
        f.auth.login("https://garmin.example.com", "sanne", "initial").join()
        assertEquals(AuthState.PasswordChangeRequired, f.auth.state.value)
        assertEquals("t1", f.tokens.get())
    }

    @Test
    fun `logout from the blocking state ends the server session and returns to login`() = runAuth {
        val f = fixture("tok", server { req ->
            if (req.url.encodedPath == "/api/auth/logout") Triple(HttpStatusCode.NoContent, "", ok) else Triple(HttpStatusCode.OK, sessionMustChange, ok)
        })
        f.auth.start().join()
        assertEquals(AuthState.PasswordChangeRequired, f.auth.state.value)
        f.auth.logout().join()
        val logout = f.server.requests.last()
        assertEquals("https://garmin.example.com/api/auth/logout", logout.url.toString())
        assertEquals("Bearer tok", logout.headers[HttpHeaders.Authorization])
        assertNull(f.tokens.get())
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
    }

    @Test
    fun `a login whose session read answers 401 UNAUTHENTICATED goes to login and keeps no token`() = runAuth {
        val f = fixture(null, server { req ->
            if (req.url.encodedPath == "/api/auth/login") Triple(HttpStatusCode.OK, """{"token":"t1"}""", ok) else Triple(HttpStatusCode.Unauthorized, unauthenticated, json)
        })
        f.auth.login("https://garmin.example.com", "sanne", "pw").join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        assertNull(f.tokens.get())
        assertEquals(false, f.auth.canLogOut.value)
    }

    @Test
    fun `a login whose session read fails on the network still opens the app`() = runAuth {
        val f = fixture(null, server { req ->
            if (req.url.encodedPath == "/api/auth/login") Triple(HttpStatusCode.OK, """{"token":"t1"}""", ok) else throw IllegalStateException("offline")
        })
        f.auth.login("https://garmin.example.com", "sanne", "pw").join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals("t1", f.tokens.get())
    }

    @Test
    fun `a 403 PASSWORD_CHANGE_REQUIRED while the first check is running shows the blocking state`() = runAuth {
        val f = fixture("tok", sessionServer(sessionOnUser))
        assertEquals(AuthState.Checking, f.auth.state.value)
        f.auth.onPasswordChangeRequired()
        assertEquals(AuthState.PasswordChangeRequired, f.auth.state.value)
    }

    @Test
    fun `a 403 PASSWORD_CHANGE_REQUIRED on the session check itself shows the blocking state`() = runAuth {
        val f = fixture("tok", server { Triple(HttpStatusCode.Forbidden, passwordChangeRequired, json) })
        f.auth.start().join()
        assertEquals(AuthState.PasswordChangeRequired, f.auth.state.value)
        assertEquals("tok", f.tokens.get())
        assertEquals(1, f.server.requests.size)
    }

    @Test
    fun `a changed server address while blocked asks the session again and stays blocked when it still says so`() = runAuth {
        val f = fixture("tok", sessionServer(sessionMustChange))
        f.auth.start().join()
        val before = f.auth.generation.value
        f.auth.serverChanged().join()
        assertEquals(AuthState.PasswordChangeRequired, f.auth.state.value)
        assertTrue(f.auth.generation.value > before)
        assertEquals(2, f.server.requests.size)
    }

    @Test
    fun `a retry while blocked asks the session again and stays blocked when it still says so`() = runAuth {
        val f = fixture("tok", sessionServer(sessionMustChange))
        f.auth.start().join()
        f.auth.retry(URL).join()
        assertEquals(AuthState.PasswordChangeRequired, f.auth.state.value)
        assertEquals(2, f.server.requests.size)
    }

    @Test
    fun `a late 403 on a real api call after logout does not undo the login screen`() = runAuth {
        val f = fixture("tok", server { req ->
            when (req.url.encodedPath) {
                "/api/auth/session" -> Triple(HttpStatusCode.OK, sessionOnUser, ok)
                "/api/auth/logout" -> Triple(HttpStatusCode.NoContent, "", ok)
                else -> Triple(HttpStatusCode.Forbidden, passwordChangeRequired, json)
            }
        })
        f.auth.start().join()
        f.auth.logout().join()
        assertFailsWith<ApiException> { f.api().home() }
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
    }

    @Test
    fun `a late 403 PASSWORD_CHANGE_REQUIRED after logout does not undo the login screen`() = runAuth {
        val f = fixture("tok", sessionServer(sessionOnUser))
        f.auth.start().join()
        f.auth.logout().join()
        f.auth.onPasswordChangeRequired()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
    }

    @Test
    fun `logout posts with the token and Origin then deletes the token`() = runAuth {
        val f = fixture("tok", server { Triple(HttpStatusCode.NoContent, "", ok) })
        f.auth.logout().join()
        val req = f.server.requests.single()
        assertEquals(HttpMethod.Post, req.method)
        assertEquals("https://garmin.example.com/api/auth/logout", req.url.toString())
        assertEquals("Bearer tok", req.headers[HttpHeaders.Authorization])
        assertEquals(APP_ORIGIN, req.headers[HttpHeaders.Origin])
        assertNull(f.tokens.get())
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
    }

    @Test
    fun `logout deletes the token even when the request fails`() = runAuth {
        val f = fixture("tok", server { throw IllegalStateException("offline") })
        f.auth.logout().join()
        assertNull(f.tokens.get())
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
    }

    @Test
    fun `logout removes the kept describe text`() = runAuth {
        val f = fixture("tok", server { Triple(HttpStatusCode.NoContent, "", ok) })
        f.settings.keyValues.set(dev.opencoach.mobile.settings.FoodDraftStore.KEY, """{"v":1,"owner":"o","date":"2026-12-01","at":1,"text":"kaas"}""")
        f.auth.logout().join()
        assertEquals("", f.settings.keyValues.get(dev.opencoach.mobile.settings.FoodDraftStore.KEY))
    }

    @Test
    fun `logout and logout everywhere forget the Garmin mode Vandaag last saw`() = runAuth {
        // o3-fixes-2 A10: the next person on this device must not get the previous one's "CONNECTED" (Vandaag would draw a Garmin verdict at once).
        val f = fixture("tok", server { req -> if (req.url.encodedPath.startsWith("/api/auth/logout")) Triple(HttpStatusCode.NoContent, "", ok) else Triple(HttpStatusCode.OK, sessionOnUser, ok) })
        f.settings.today.lastSawConnected = true
        f.auth.logout().join()
        assertEquals(false, f.settings.today.lastSawConnected)
        f.settings.today.lastSawConnected = true
        f.auth.logoutAll().join()
        assertEquals(false, f.settings.today.lastSawConnected)
    }

    @Test
    fun `logout everywhere removes the kept describe text and a refused one keeps it`() = runAuth {
        var status = HttpStatusCode.InternalServerError
        val f = fixture("tok", server { req -> if (req.url.encodedPath == "/api/auth/logout-all") Triple(status, "", ok) else Triple(HttpStatusCode.OK, sessionOnUser, ok) })
        f.auth.start().join()
        val key = dev.opencoach.mobile.settings.FoodDraftStore.KEY
        f.settings.keyValues.set(key, """{"v":1,"owner":"o","date":"2026-12-01","at":1,"text":"kaas"}""")
        f.auth.logoutAll().join()
        assertTrue(f.settings.keyValues.get(key).orEmpty().isNotEmpty())
        status = HttpStatusCode.NoContent
        f.auth.logoutAll().join()
        assertEquals("", f.settings.keyValues.get(key))
    }

    @Test
    fun `a new server address deletes the token and the same address keeps it`() {
        val tokens = tokenStore("tok")
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to URL)), tokens)
        assertTrue(settings.setServerUrl("https://garmin.example.com/"))
        assertEquals("tok", tokens.get())
        assertTrue(settings.setServerUrl("https://other.example.com"))
        assertNull(tokens.get())
    }

    @Test
    fun `a new login changes the generation so the app builds fresh stores`() = runAuth {
        val f = fixture(null, loginServer(HttpStatusCode.OK, """{"token":"t"}"""))
        val before = f.auth.generation.value
        f.auth.login("https://garmin.example.com", "alex", "pw").join()
        assertTrue(f.auth.generation.value > before)
    }

    // ---- review fixes: dead ends, no-auth servers, scoping, timeout

    @Test
    fun `a session 401 without the UNAUTHENTICATED code ends on login with a visible retry`() = runAuth {
        val proxy = server { Triple(HttpStatusCode.Unauthorized, "<html>Basic auth</html>", headersOf(HttpHeaders.ContentType, "text/html")) }
        val f = fixture(null, proxy)
        f.auth.start().join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.FAILED), canRetry = true), f.auth.state.value)
    }

    @Test
    fun `a retry whose session check gets 401 UNAUTHENTICATED clears busy`() = runAuth {
        var first = true
        val f = fixture(null, server {
            if (first) { first = false; throw IllegalStateException("offline") }
            Triple(HttpStatusCode.Unauthorized, unauthenticated, json)
        })
        f.auth.start().join()
        assertEquals(AuthState.Unreachable(), f.auth.state.value)
        f.auth.recheck().join()
        assertEquals(AuthState.LoginRequired(busy = false), f.auth.state.value)
    }

    @Test
    fun `an unreachable server that last had no login opens the app`() = runAuth {
        val f = fixture(null, server { throw IllegalStateException("offline") }, lastAuthEnabled = false)
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals(false, f.auth.canLogOut.value)
    }

    @Test
    fun `an answered session is remembered per server address`() = runAuth {
        val f = fixture(null, sessionServer(sessionOff))
        f.auth.start().join()
        assertEquals(false, f.settings.lastAuthEnabled(URL))
        assertNull(f.settings.lastAuthEnabled("https://other.example.com"))
    }

    @Test
    fun `the retry stays visible while the user types and taps Login`() = runAuth {
        val f = fixture(null, server { throw IllegalStateException("offline") })
        f.auth.login(URL, "alex", "pw").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.NETWORK), canRetry = true), f.auth.state.value)
        f.auth.login(URL, "alex", "").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.EMPTY), canRetry = true), f.auth.state.value)
        f.auth.login(URL, "alex", "pw").join()
        assertEquals(true, (f.auth.state.value as AuthState.LoginRequired).canRetry)
    }

    @Test
    fun `a login answered with 404 AUTH_DISABLED re-checks the session and opens the app`() = runAuth {
        val disabled = """{"type":"about:blank","title":"Not Found","status":404,"code":"AUTH_DISABLED"}"""
        val f = fixture(null, server { req ->
            if (req.url.encodedPath == "/api/auth/login") Triple(HttpStatusCode.NotFound, disabled, json) else Triple(HttpStatusCode.OK, sessionOff, ok)
        })
        f.auth.login(URL, "alex", "pw").join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals(false, f.auth.canLogOut.value)
    }

    @Test
    fun `a session 404 from an older backend means no login`() = runAuth {
        val f = fixture(null, server { Triple(HttpStatusCode.NotFound, "", ok) })
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertNull(f.settings.lastAuthEnabled(URL), "the stand-in of a 404 is not an answer to remember")
    }

    @Test
    fun `a synthetic session 404 does not make a later outage open the app`() = runAuth {
        var online = true
        val f = fixture(null, server { if (online) Triple(HttpStatusCode.NotFound, "", ok) else throw IllegalStateException("offline") })
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        online = false
        f.auth.recheck().join()
        assertEquals(AuthState.Unreachable(), f.auth.state.value)
    }

    @Test
    fun `a stale check result is dropped when another address was checked meanwhile`() = runAuth {
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val s = server { req ->
            if (req.url.host == "other.example.com") Triple(HttpStatusCode.OK, sessionOnAnonymous, ok) else throw IllegalStateException("offline")
        }
        s.hold = { req -> if (req.url.host == "garmin.example.com") release.await() }
        val f = fixture(null, s)
        val old = f.auth.start()
        f.auth.useServer("https://other.example.com").join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        release.complete(Unit)
        old.join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value, "the old address' network failure must not set Unreachable")
    }

    @Test
    fun `a login 404 whose session wants a login does not open the app and shows an error`() = runAuth {
        val f = fixture(null, server { req ->
            if (req.url.encodedPath == "/api/auth/login") Triple(HttpStatusCode.NotFound, "", ok) else Triple(HttpStatusCode.OK, sessionOnAnonymous, ok)
        })
        f.auth.login(URL, "alex", "pw").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.FAILED), canRetry = true), f.auth.state.value)
    }

    @Test
    fun `a login 404 whose session is also a 404 is no proof of a server without logins`() = runAuth {
        val f = fixture(null, server { Triple(HttpStatusCode.NotFound, "", ok) })
        f.auth.login(URL, "alex", "pw").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.FAILED), canRetry = true), f.auth.state.value)
    }

    @Test
    fun `a new address whose session wants a login gets the password and the old host gets none`() = runAuth {
        val f = fixture(null, server { req ->
            when (req.url.encodedPath) {
                "/api/auth/login" -> Triple(HttpStatusCode.OK, """{"token":"t"}""", ok)
                "/api/auth/session" -> Triple(HttpStatusCode.OK, if (req.headers[HttpHeaders.Authorization] == null) sessionOnAnonymous else sessionOnUser, ok)
                else -> Triple(HttpStatusCode.OK, "{}", ok)
            }
        })
        f.auth.login("https://other.example.com", "alex", "pw").join()
        val logins = f.server.requests.filter { it.url.encodedPath == "/api/auth/login" }
        assertEquals(listOf("other.example.com"), logins.map { it.url.host })
        assertEquals(listOf("/api/auth/session", "/api/auth/login"), f.server.requests.take(2).map { it.url.encodedPath })
        assertEquals("other.example.com", f.server.requests.first().url.host)
        assertEquals(AuthState.Ready, f.auth.state.value)
    }

    @Test
    fun `an unreachable new address on the login screen sends no login at all`() = runAuth {
        val f = fixture(null, server { throw IllegalStateException("offline") })
        f.auth.login("https://other.example.com", "alex", "pw").join()
        assertEquals(AuthState.Unreachable(), f.auth.state.value)
        assertTrue(f.server.requests.none { it.url.encodedPath == "/api/auth/login" })
    }

    @Test
    fun `a session check that hangs times out and counts as unreachable`() = runAuth {
        val s = server { Triple(HttpStatusCode.OK, sessionOff, ok) }
        s.hang = true
        val f = fixture(null, s)
        f.auth.start().join()
        assertEquals(AuthState.Unreachable(), f.auth.state.value)
    }

    @Test
    fun `a token is never read for or sent to another server`() = runTest {
        val tokens = tokenStore("secret", "https://a.example.com")
        tokens.useServer("https://b.example.com")
        assertNull(tokens.get())
        val s = server { Triple(HttpStatusCode.OK, "{}", ok) }
        runCatching { OpenCoachApi("https://b.example.com", s.client(), tokens).syncStatus() }
        assertNull(s.requests.single().headers[HttpHeaders.Authorization])
        tokens.useServer("https://a.example.com/")
        assertEquals("secret", tokens.get())
    }

    private class FlakyVault(var read: VaultRead, var writes: Boolean) : TokenVault {
        var deleted = 0
        var reads = 0
        override fun read(account: String): VaultRead { reads += 1; return read }
        override fun write(account: String, token: String) = writes
        override fun delete(account: String) { deleted += 1 }
    }

    @Test
    fun `the token cache reads the vault once and an unreadable vault is not an answer`() {
        val vault = FlakyVault(VaultRead.Found("t"), true)
        val store = VaultTokenStore(vault).also { it.useServer(URL) }
        repeat(3) { assertEquals("t", store.get()) }
        assertEquals(1, vault.reads)
        val unknown = FlakyVault(VaultRead.Unknown, true)
        val other = VaultTokenStore(unknown).also { it.useServer(URL) }
        assertNull(other.get())
        unknown.read = VaultRead.Found("late")
        assertEquals("late", other.get())
        assertEquals(0, unknown.deleted)
    }

    @Test
    fun `a token the keychain refuses to store is a failed login and not a silent 401 loop`() = runAuth {
        val tokens = VaultTokenStore(FlakyVault(VaultRead.NotFound, writes = false))
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to URL)), tokens)
        val s = loginServer(HttpStatusCode.OK, """{"token":"t"}""")
        val store = AuthStore(scope, settings, tokens, { OpenCoachApi(it, s.client()) }, label = { "iPhone" })
        store.login(URL, "alex", "pw").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.FAILED)), store.state.value)
        assertNull(tokens.get())
    }

    @Test
    fun `saving another server address re-checks the session of the new server`() = runAuth {
        val f = fixture("tok", server { req ->
            if (req.url.host == "other.example.com") Triple(HttpStatusCode.OK, sessionOff, ok) else Triple(HttpStatusCode.OK, sessionOnUser, ok)
        })
        f.auth.start().join()
        assertTrue(f.auth.canLogOut.value)
        val before = f.auth.generation.value
        f.settings.setServerUrl("https://other.example.com")
        f.auth.serverChanged().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals(false, f.auth.canLogOut.value)
        assertTrue(f.auth.generation.value > before)
        assertNull(f.tokens.get())
    }

    @Test
    fun `the photo request sends the bearer and a photo 401 clears the token`() = runAuth {
        val f = fixture("tok", server { Triple(HttpStatusCode.Unauthorized, unauthenticated, json) })
        val api = f.api()
        assertFailsWith<ApiException> { api.photo("/api/photos/1") }
        assertEquals("Bearer tok", f.server.requests.last().headers[HttpHeaders.Authorization])
        assertNull(f.tokens.get())
    }

    @Test
    fun `the login secrets stay out of toString`() {
        val text = dev.opencoach.mobile.api.LoginInput("alex", "hunter2", "APP", "iPhone").toString() +
            dev.opencoach.mobile.api.LoginResponse("tokentokentoken").toString()
        assertTrue(!text.contains("hunter2") && !text.contains("tokentoken"))
    }

    @Test
    fun `a label cut at 60 characters never splits a surrogate pair`() {
        val label = "n".repeat(59) + "\uD83D\uDE00"
        assertEquals("n".repeat(59), dev.opencoach.mobile.auth.truncateLabel(label))
    }

    // ---- ADR 0021 R33: the first-login password form

    /** The mock engine answers on its own thread, so waiting for it is real time. */
    private suspend fun awaitReal(what: String, cond: () -> Boolean) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(5_000) { while (!cond()) kotlinx.coroutines.delay(10) }
        }
    }

    private fun firstLoginServer(sessionAfterPut: String, changed: BooleanArray) = server { req ->
        when {
            req.method == HttpMethod.Put && req.url.encodedPath == "/api/auth/password" -> { changed[0] = true; Triple(HttpStatusCode.NoContent, "", ok) }
            else -> Triple(HttpStatusCode.OK, if (changed[0]) sessionAfterPut else sessionMustChange, ok)
        }
    }

    private fun dev.opencoach.mobile.state.PasswordForm.fill() {
        setCurrent("old-password-1"); setNew("a-long-new-password"); setRepeat("a-long-new-password")
    }

    @Test
    fun `a saved first login password sends the app Origin asks the session again and opens the app`() = runAuth {
        val changed = booleanArrayOf(false)
        val f = fixture("tok", firstLoginServer(sessionOnUser, changed))
        f.auth.start().join()
        assertEquals(AuthState.PasswordChangeRequired, f.auth.state.value)
        val generation = f.auth.generation.value
        val form = dev.opencoach.mobile.state.PasswordForm(scope, f.api(), initial = true) { f.auth.passwordChosen() }
        form.fill()
        var popped = 0
        form.save { popped += 1 }
        awaitReal("the app opens") { f.auth.state.value == AuthState.Ready }
        val put = f.server.requests.single { it.method == HttpMethod.Put }
        assertEquals(APP_ORIGIN, put.headers[HttpHeaders.Origin])
        assertEquals("Bearer tok", put.headers[HttpHeaders.Authorization])
        assertEquals(1, popped)
        assertTrue(f.auth.generation.value > generation, "fresh stores for the app that opens")
        assertEquals("", form.current.value + form.new.value + form.repeat.value)
    }

    @Test
    fun `a session that still wants a new password keeps the first login form`() = runAuth {
        val changed = booleanArrayOf(false)
        val f = fixture("tok", firstLoginServer(sessionMustChange, changed))
        f.auth.start().join()
        val form = dev.opencoach.mobile.state.PasswordForm(scope, f.api(), initial = true) { f.auth.passwordChosen() }
        form.fill()
        form.save {}
        awaitReal("the session is asked again") { f.server.requests.count { it.method == HttpMethod.Get && it.url.encodedPath == "/api/auth/session" } >= 2 }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { kotlinx.coroutines.delay(100) }
        assertEquals(AuthState.PasswordChangeRequired, f.auth.state.value)
    }

    @Test
    fun `a wrong initial password keeps the first login form and never asks the session again`() = runAuth {
        val f = fixture("tok", server { req ->
            if (req.method == HttpMethod.Put) Triple(HttpStatusCode.Unauthorized, invalidCredentials, json) else Triple(HttpStatusCode.OK, sessionMustChange, ok)
        })
        f.auth.start().join()
        var chosen = 0
        val form = dev.opencoach.mobile.state.PasswordForm(scope, f.api(), initial = true) { chosen += 1; f.auth.passwordChosen() }
        form.fill()
        form.save {}
        awaitReal("the answer") { f.server.requests.any { it.method == HttpMethod.Put } && !form.saving.value }
        assertEquals(0, chosen)
        assertEquals(AuthState.PasswordChangeRequired, f.auth.state.value)
        assertEquals(1, f.server.requests.count { it.url.encodedPath == "/api/auth/session" })
        assertEquals(dev.opencoach.mobile.state.Msg.WRONG_INITIAL, form.errorAt(dev.opencoach.mobile.state.Slot.CURRENT)?.msg)
    }

    @Test
    fun `logout everywhere ends the session and a refused one keeps it`() = runAuth {
        var status = HttpStatusCode.NoContent
        val f = fixture("tok", server { req -> if (req.url.encodedPath == "/api/auth/logout-all") Triple(status, "", ok) else Triple(HttpStatusCode.OK, sessionOnUser, ok) })
        f.auth.start().join()
        status = HttpStatusCode.InternalServerError
        f.auth.logoutAll().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertTrue(f.auth.logoutAllFailed.value)
        assertEquals("tok", f.tokens.get())
        status = HttpStatusCode.NoContent
        f.auth.logoutAll().join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        assertNull(f.tokens.get())
        assertEquals(APP_ORIGIN, f.server.requests.last { it.url.encodedPath == "/api/auth/logout-all" }.headers[HttpHeaders.Origin])
    }

    // ---- ADR 0044: no default server, "Probeer de demo"

    private val demoUrl = "https://demo.opencoach.nl"
    private val sessionDemo = """{"authEnabled":true,"authenticated":false,"user":null,"demo":{"username":"demo","password":"Vr1jdag-Demo-2026"}}"""
    private val sessionDemoUser = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN"},"demo":{"username":"demo","password":"Vr1jdag-Demo-2026"}}"""

    /** A demo server: anonymous session with the demo block, a login that answers a token, then the session of that user. */
    private fun demoServer(block: String = sessionDemo) = server { req ->
        when {
            req.url.encodedPath == "/api/auth/login" -> Triple(HttpStatusCode.OK, """{"token":"demo-token"}""", ok)
            req.headers[HttpHeaders.Authorization] != null -> Triple(HttpStatusCode.OK, sessionDemoUser, ok)
            else -> Triple(HttpStatusCode.OK, block, ok)
        }
    }

    @Test
    fun `an empty default server goes straight to the login screen without a request`() = runAuth {
        val f = fixture(null, sessionServer(sessionOnAnonymous), storedUrl = null)
        assertEquals("", f.settings.serverUrl.value)
        f.auth.start().join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        assertEquals(0, f.server.requests.size, "no network call without a server")
    }

    @Test
    fun `a stored server address is still checked at start`() = runAuth {
        val f = fixture(null, sessionServer(sessionOnAnonymous))
        f.auth.start().join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        assertEquals(listOf("https://garmin.example.com/api/auth/session"), f.server.requests.map { it.url.toString() })
    }

    @Test
    fun `a login with an empty server field says server empty and sends nothing`() = runAuth {
        val f = fixture(null, sessionServer(sessionOnAnonymous), storedUrl = null)
        f.auth.start().join()
        f.auth.login("", "sanne", "pw").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.SERVER_EMPTY)), f.auth.state.value)
        assertEquals("Vul het adres van je server in.", Lang.NL.auth.error(LoginError(LoginError.Kind.SERVER_EMPTY)))
        assertEquals("Enter your server's address.", Lang.EN.auth.error(LoginError(LoginError.Kind.SERVER_EMPTY)))
        assertEquals(0, f.server.requests.size)
    }

    @Test
    fun `the demo button logs in with the block of the session and keeps the demo address`() = runAuth {
        val f = fixture(null, demoServer(), storedUrl = null)
        f.auth.start().join()
        f.auth.tryDemo("", "").join()
        val login = f.server.requests.single { it.url.encodedPath == "/api/auth/login" }
        assertEquals("https://demo.opencoach.nl/api/auth/login", login.url.toString())
        val body = f.server.bodies[f.server.requests.indexOf(login)]
        assertTrue(body.contains("\"username\":\"demo\"") && body.contains("\"password\":\"Vr1jdag-Demo-2026\""), "the login carries the block's account")
        assertEquals(demoUrl, f.settings.serverUrl.value)
        assertEquals(demoUrl, f.settings.keyValues.get(AppSettings.SERVER_URL), "the demo address is the stored server")
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals("demo-token", f.tokens.get())
        assertNull(f.auth.demoUsername.value, "the username is shown only while the login runs")
    }

    @Test
    fun `a demo server below the minimum ends as a demo failure before any login`() = runAuth {
        val old = demoServer(sessionDemo.removeSuffix("}") + ",\"server\":{\"version\":\"0.2.0\",\"api\":1}}")
        val f = fixture(null, old, storedUrl = null, minServer = need2)
        f.auth.start().join()
        f.auth.tryDemo("typed.example.nl", "sanne").join()
        // The same flow with no demo block at all: the reference for "ends as the demo failure does" (state, field, generation).
        val g = fixture(null, sessionServer(sessionOnAnonymous), storedUrl = null, minServer = need2)
        g.auth.start().join()
        g.auth.tryDemo("typed.example.nl", "sanne").join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        assertTrue(f.auth.demoFailed.value)
        assertEquals("typed.example.nl", f.auth.serverField.value?.address)
        assertEquals(0, f.server.requests.count { it.url.encodedPath == "/api/auth/login" }, "no login is posted")
        assertNull(f.tokens.get(), "no token for the demo server")
        assertEquals("", f.settings.serverUrl.value, "the server is what it was")
        assertEquals(g.auth.generation.value, f.auth.generation.value, "no generation bump beyond the ordinary demo failure")
    }

    @Test
    fun `an invalid address typed on the update screen keeps the update form and flags the field`() = runAuth {
        val f = fixture("tok", sessionServer(sessionWith("""{"version":"0.2.0","api":1}""")), minServer = need2)
        f.auth.start().join()
        f.auth.useServer("not a url").join()
        assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0", invalidUrl = true), f.auth.state.value)
        assertEquals(1, f.server.requests.size, "nothing was asked")
        assertEquals(URL, f.settings.serverUrl.value)
        f.auth.recheck().join()
        assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0"), f.auth.state.value, "the flag ends with the next check")
    }

    @Test
    fun `the demo password is stored nowhere`() = runAuth {
        val f = fixture(null, demoServer(), storedUrl = null)
        f.auth.start().join()
        f.auth.tryDemo("", "").join()
        assertTrue(f.settings.keyValues.keys().none { f.settings.keyValues.get(it)?.contains("Vr1jdag") == true }, "no setting holds the password")
        assertEquals("DemoAccount(username=demo, password=***)", decodeSession(sessionDemo).demo.toString())
    }

    @Test
    fun `the demo button without a demo block shows demo unreachable and restores the empty address`() = runAuth {
        val f = fixture(null, sessionServer(sessionOnAnonymous), storedUrl = null)
        f.auth.start().join()
        f.auth.tryDemo("", "").join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        assertTrue(f.auth.demoFailed.value, "the line under the demo button says so")
        assertEquals("", f.settings.serverUrl.value, "the server is what it was before the tap")
        assertTrue(f.settings.keyValues.get(AppSettings.SERVER_URL).isNullOrEmpty(), "nothing is stored as the server")
        assertEquals(0, f.server.requests.count { it.url.encodedPath == "/api/auth/login" })
        assertEquals("De demo is nu niet bereikbaar. Probeer het later opnieuw.", Lang.NL.auth.demoUnreachable)
    }

    @Test
    fun `the demo button on a network error shows demo unreachable and restores a stored address`() = runAuth {
        var online = true
        val f = fixture(null, server { if (online) Triple(HttpStatusCode.OK, sessionOnAnonymous, ok) else throw IllegalStateException("offline") })
        f.auth.start().join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        online = false
        f.auth.tryDemo(URL, "").join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value, "busy has ended")
        assertTrue(f.auth.demoFailed.value)
        assertEquals(URL, f.settings.serverUrl.value)
        assertEquals(URL, f.settings.keyValues.get(AppSettings.SERVER_URL))
    }

    @Test
    fun `a second tap on the demo button while it runs sends one session request and one login`() = runAuth {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val server = demoServer()
        server.hold = { req -> if (req.url.encodedPath == "/api/auth/session" && req.headers[HttpHeaders.Authorization] == null) gate.await() }
        val f = fixture(null, server, storedUrl = null)
        f.auth.start().join()
        val first = f.auth.tryDemo("", "")
        awaitReal("the first session read") { f.server.requests.size == 1 }
        f.auth.tryDemo("", "").join()
        assertEquals(AuthState.LoginRequired(busy = true), f.auth.state.value, "still the first tap's busy state")
        gate.complete(Unit)
        first.join()
        assertEquals(1, f.server.requests.count { it.url.encodedPath == "/api/auth/login" }, "one login")
        assertEquals(1, f.server.requests.count { it.url.encodedPath == "/api/auth/session" && it.headers[HttpHeaders.Authorization] == null }, "one demo session read")
        assertEquals(AuthState.Ready, f.auth.state.value)
    }

    /** One server for both hosts: the demo host announces the block, every other host wants a login; a login answers a token. */
    private fun twoHosts(loginAnswer: (HttpRequestData) -> Triple<HttpStatusCode, String, io.ktor.http.Headers> = { Triple(HttpStatusCode.OK, """{"token":"t"}""", ok) }) = server { req ->
        when {
            req.url.encodedPath == "/api/auth/login" -> loginAnswer(req)
            req.headers[HttpHeaders.Authorization] != null -> Triple(HttpStatusCode.OK, sessionOnUser, ok)
            req.url.host == "demo.opencoach.nl" -> Triple(HttpStatusCode.OK, sessionDemo, ok)
            else -> Triple(HttpStatusCode.OK, sessionOnAnonymous, ok)
        }
    }

    private fun Server.logins() = requests.filter { it.url.encodedPath == "/api/auth/login" }

    @Test
    fun `login then the demo button in one frame sends one login and none to the demo host`() = runAuth {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val srv = twoHosts()
        srv.hold = { req -> if (req.url.encodedPath == "/api/auth/login") gate.await() }
        val f = fixture(null, srv)
        f.auth.start().join()
        val a = f.auth.login(URL, "sanne", "pw")
        val b = f.auth.tryDemo(URL, "sanne")
        gate.complete(Unit)
        a.join()
        b.join()
        assertEquals(listOf("garmin.example.com"), srv.logins().map { it.url.host }, "one login, to the typed server")
        assertTrue(srv.requests.none { it.url.host == "demo.opencoach.nl" }, "nothing went to the demo host")
        assertEquals(URL, f.settings.serverUrl.value)
        assertNull(f.auth.serverField.value, "the field was never told to change")
    }

    @Test
    fun `the demo button then login in one frame sends one login and not the typed credentials`() = runAuth {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val srv = twoHosts()
        srv.hold = { req -> if (req.url.host == "demo.opencoach.nl" && req.url.encodedPath == "/api/auth/session" && req.headers[HttpHeaders.Authorization] == null) gate.await() }
        val f = fixture(null, srv)
        f.auth.start().join()
        val a = f.auth.tryDemo(URL, "sanne")
        val b = f.auth.login(URL, "sanne", "pw")
        gate.complete(Unit)
        a.join()
        b.join()
        val logins = srv.logins()
        assertEquals(1, logins.size, "one login in total")
        assertEquals("demo.opencoach.nl", logins.single().url.host)
        val body = srv.bodies[srv.requests.indexOf(logins.single())]
        assertTrue(body.contains("\"username\":\"demo\"") && !body.contains("sanne") && !body.contains("\"pw\""), "the demo's account, not the typed one")
    }

    @Test
    fun `two demo taps in one frame and two failures in a row leave the typed address in the field`() = runAuth {
        val f = fixture(null, sessionServer(sessionOnAnonymous))
        f.auth.start().join()
        val a = f.auth.tryDemo("typed.example.nl", "")
        val b = f.auth.tryDemo(AppSettings.DEMO_SERVER_URL, "")
        a.join()
        b.join()
        assertEquals("typed.example.nl", f.auth.serverField.value?.address, "the second tap did not become the address to restore")
        assertEquals(URL, f.settings.serverUrl.value)
        val firstSeq = f.auth.serverField.value?.seq ?: -1
        f.auth.tryDemo("typed.example.nl", "").join()
        val again = f.auth.serverField.value
        assertEquals("typed.example.nl", again?.address)
        assertTrue((again?.seq ?: -1) > firstSeq, "an equal answer is a new event for the field")
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        assertTrue(f.auth.demoFailed.value)
    }

    @Test
    fun `a demo login that fails restores the previous server and says demo unreachable`() = runAuth {
        val failures = listOf<Pair<String, (HttpRequestData) -> Triple<HttpStatusCode, String, io.ktor.http.Headers>>>(
            "429" to { Triple(HttpStatusCode.TooManyRequests, tooMany, json) },
            "500" to { Triple(HttpStatusCode.InternalServerError, "", ok) },
            "401" to { Triple(HttpStatusCode.Unauthorized, invalidCredentials, json) },
            "network" to { throw IllegalStateException("offline") },
        )
        for ((name, answer) in failures) {
            val srv = twoHosts(answer)
            val f = fixture(null, srv)
            f.auth.start().join()
            f.auth.tryDemo(URL, "sanne").join()
            assertEquals(AuthState.LoginRequired(), f.auth.state.value, "login failing with $name")
            assertTrue(f.auth.demoFailed.value, name)
            assertEquals("sanne", f.auth.usernameField.value?.username, "the typed name is put back: $name")
            assertEquals(1, srv.logins().size, name)
            assertEquals(URL, f.settings.serverUrl.value, name)
            assertEquals(URL, f.settings.keyValues.get(AppSettings.SERVER_URL), name)
            assertEquals(URL, f.auth.serverField.value?.address, name)
            assertNull(f.tokens.get(), name)
        }
    }

    private val demoFails: (HttpRequestData) -> Triple<HttpStatusCode, String, io.ktor.http.Headers> = { req ->
        if (req.url.host == "demo.opencoach.nl") Triple(HttpStatusCode.InternalServerError, "", ok) else Triple(HttpStatusCode.OK, """{"token":"t"}""", ok)
    }

    @Test
    fun `the demo button then retry in one frame checks once and the typed credentials never reach the demo host`() = runAuth {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val srv = twoHosts(demoFails)
        val f = fixture(null, srv)
        f.auth.start().join()
        srv.hold = { req -> if (req.url.host == "demo.opencoach.nl" && req.url.encodedPath == "/api/auth/session") gate.await() }
        val before = srv.requests.size
        val a = f.auth.tryDemo(URL, "sanne")
        val b = f.auth.retry(URL)
        gate.complete(Unit)
        a.join()
        b.join()
        assertEquals(1, srv.requests.drop(before).count { it.url.encodedPath == "/api/auth/session" }, "exactly one session check")
        assertNotEquals(AppSettings.DEMO_SERVER_URL, f.auth.serverField.value?.address)
        assertNotEquals(AppSettings.DEMO_SERVER_URL, f.settings.serverUrl.value)
        f.auth.login(f.auth.serverField.value?.address ?: URL, "sanne", "pw").join()
        assertEquals(listOf("demo.opencoach.nl", "garmin.example.com"), srv.logins().map { it.url.host }, "the typed login went to the typed host")
    }

    @Test
    fun `retry then the demo button in one frame checks once and the demo never starts`() = runAuth {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val srv = twoHosts(demoFails)
        val f = fixture(null, srv)
        f.auth.start().join()
        srv.hold = { req -> if (req.url.host == "garmin.example.com" && req.url.encodedPath == "/api/auth/session") gate.await() }
        val before = srv.requests.size
        val a = f.auth.retry(URL)
        val b = f.auth.tryDemo(URL, "sanne")
        gate.complete(Unit)
        a.join()
        b.join()
        assertEquals(1, srv.requests.drop(before).count { it.url.encodedPath == "/api/auth/session" }, "exactly one session check")
        assertTrue(srv.requests.none { it.url.host == "demo.opencoach.nl" }, "nothing went to the demo host")
        assertNotEquals(AppSettings.DEMO_SERVER_URL, f.auth.serverField.value?.address)
        assertEquals(URL, f.settings.serverUrl.value)
        f.auth.login(f.auth.serverField.value?.address ?: URL, "sanne", "pw").join()
        assertEquals(listOf("garmin.example.com"), srv.logins().map { it.url.host })
    }

    @Test
    fun `retry while the demo runs is ignored and the error and the retry verb stay`() = runAuth {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val srv = twoHosts(demoFails)
        val f = fixture(null, srv, initialState = AuthState.LoginRequired(LoginError(LoginError.Kind.NETWORK), canRetry = true))
        srv.hold = { req -> if (req.url.host == "demo.opencoach.nl" && req.url.encodedPath == "/api/auth/session") gate.await() }
        val a = f.auth.tryDemo(URL, "")
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.NETWORK), busy = true, canRetry = true), f.auth.state.value, "the line above the Primary stays during the run")
        f.auth.retry(URL).join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.NETWORK), busy = true, canRetry = true), f.auth.state.value, "the verb ignored the tap")
        gate.complete(Unit)
        a.join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.NETWORK), canRetry = true), f.auth.state.value, "the same error and verb after the failure")
        assertTrue(f.auth.demoFailed.value)
    }

    @Test
    fun `a demo that another action supersedes leaves the field and the settings on the same server`() = runAuth {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val srv = twoHosts(demoFails)
        val f = fixture(null, srv)
        f.auth.start().join()
        srv.hold = { req -> if (req.url.host == "demo.opencoach.nl" && req.url.encodedPath == "/api/auth/session") gate.await() }
        val a = f.auth.tryDemo(URL, "sanne")
        assertEquals(AppSettings.DEMO_SERVER_URL, f.auth.serverField.value?.address, "the field shows the demo while it runs")
        f.auth.useServer("https://other.example.nl").join()
        gate.complete(Unit)
        a.join()
        assertEquals("https://other.example.nl", f.settings.serverUrl.value)
        assertEquals(f.settings.serverUrl.value, f.auth.serverField.value?.address, "the field names the server the settings hold")
        assertNull(f.auth.usernameField.value, "the demo never wrote its name, so the field is left alone")
        assertTrue(srv.logins().isEmpty(), "the superseded demo sent no login")
    }

    @Test
    fun `a demo without a block leaves a username typed during the run alone`() = runAuth {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val srv = sessionServer(sessionOnAnonymous)
        val f = fixture(null, srv)
        f.auth.start().join()
        srv.hold = { req -> if (req.url.host == "demo.opencoach.nl" && req.url.encodedPath == "/api/auth/session") gate.await() }
        val a = f.auth.tryDemo(URL, "sa")
        gate.complete(Unit)
        a.join()
        assertTrue(f.auth.demoFailed.value)
        assertNull(f.auth.usernameField.value, "no command: the field keeps what was typed after the tap")
        assertEquals(URL, f.auth.serverField.value?.address)
    }

    private suspend fun TestScopeHolder.failedDemo(): Fixture {
        val f = fixture(null, twoHosts(demoFails))
        f.auth.start().join()
        f.auth.tryDemo(URL, "").join()
        assertTrue(f.auth.demoFailed.value, "the demo failed")
        return f
    }

    @Test
    fun `Inloggen after a failed demo clears the demo failure`() = runAuth {
        val f = failedDemo()
        f.auth.login(URL, "sanne", "pw").join()
        assertFalse(f.auth.demoFailed.value)
    }

    @Test
    fun `retry after a failed demo clears the demo failure`() = runAuth {
        val f = failedDemo()
        f.auth.retry(URL).join()
        assertFalse(f.auth.demoFailed.value)
    }

    @Test
    fun `the first edit after a failed demo clears the demo failure`() = runAuth {
        val f = failedDemo()
        f.auth.clearError()
        assertFalse(f.auth.demoFailed.value)
    }

    @Test
    fun `a new login screen after a failed demo clears the demo failure`() = runAuth {
        val f = fixture(null, twoHosts(demoFails), storedUrl = null, initialState = AuthState.LoginRequired())
        f.auth.tryDemo("", "").join()
        assertTrue(f.auth.demoFailed.value, "the demo failed")
        f.auth.start().join()
        assertFalse(f.auth.demoFailed.value)
    }

    @Test
    fun `a failed demo leaves an invalid credentials error above the Primary`() = runAuth {
        val srv = twoHosts(demoFails)
        val f = fixture(null, srv, initialState = AuthState.LoginRequired(LoginError(LoginError.Kind.INVALID_CREDENTIALS)))
        f.auth.tryDemo(URL, "sanne").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.INVALID_CREDENTIALS)), f.auth.state.value)
        assertTrue(f.auth.demoFailed.value)
    }

    @Test
    fun `a new server without logins opens with empty fields and no login`() = runAuth {
        val f = fixture(null, sessionServer(sessionOff))
        f.auth.login("https://other.example.nl", "", "").join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals("https://other.example.nl", f.settings.serverUrl.value)
        assertEquals(0, f.server.logins().size)
    }

    @Test
    fun `a new server that wants a login gives EMPTY for empty fields after one session read`() = runAuth {
        val f = fixture(null, sessionServer(sessionOnAnonymous))
        f.auth.login("https://other.example.nl", "", "").join()
        assertEquals(AuthState.LoginRequired(LoginError(LoginError.Kind.EMPTY)), f.auth.state.value)
        assertEquals(listOf("https://other.example.nl/api/auth/session"), f.server.requests.map { it.url.toString() })
        assertEquals(0, f.server.logins().size)
    }

    @Test
    fun `the session decodes the demo block when present and treats absent and null alike`() {
        assertEquals("demo", decodeSession(sessionDemo).demo?.username)
        assertNull(decodeSession(sessionOnAnonymous).demo)
        assertNull(decodeSession("""{"authEnabled":true,"authenticated":false,"user":null,"demo":null}""").demo)
    }

    private fun decodeSession(body: String) = ApiJson.decodeFromString(AuthSession.serializer(), body)

    @Test
    fun `a demo refused logout everywhere keeps the session and says so`() = runAuth {
        val f = fixture("tok", server { req ->
            if (req.url.encodedPath == "/api/auth/logout-all") Triple(HttpStatusCode.Forbidden, """{"code":"DEMO_READ_ONLY","title":"Not available in the demo"}""", json) else Triple(HttpStatusCode.OK, sessionOnUser, ok)
        })
        f.auth.start().join()
        f.auth.logoutAll().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertTrue(f.auth.logoutAllFailed.value && f.auth.logoutAllRefused.value)
        assertEquals("Niet beschikbaar in de demo.", dev.opencoach.mobile.text.FormText.logoutAllFailed(f.auth.logoutAllRefused.value, Lang.NL))
    }

    // ---- the server is below the app's minimum (ADR 0044 section 4, BL-005)

    private val need2 = ServerNeed(api = 2, version = "0.3.0")
    private fun sessionWith(server: String, auth: String = "\"authEnabled\":true,\"authenticated\":true,\"user\":{\"username\":\"alex\",\"role\":\"ADMIN\"}") =
        "{$auth,\"server\":$server}"

    @Test
    fun `a server with api 1 below a minimum of 2 shows the update screen and sends no other request`() = runAuth {
        val f = fixture("tok", sessionServer(sessionWith("""{"version":"0.2.0","api":1}""")), minServer = need2)
        f.auth.start().join()
        assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0"), f.auth.state.value)
        assertEquals(1, f.server.requests.size)
        assertEquals("/api/auth/session", f.server.requests.single().url.encodedPath)
        assertFalse(f.auth.canLogOut.value)
        assertNull(f.auth.identity())
        assertNull(f.settings.lastAuthEnabled(URL), "a turned-away server is not remembered as one with or without logins")
    }

    @Test
    fun `an absent server block is api 0 and version unknown`() = runAuth {
        val f = fixture(null, sessionServer(sessionOnAnonymous), minServer = need2)
        f.auth.start().join()
        assertEquals(AuthState.ServerTooOld(null, "0.3.0"), f.auth.state.value)
        assertEquals(1, f.server.requests.size)
    }

    @Test
    fun `a server with api 2 takes the normal path`() = runAuth {
        val f = fixture("tok", sessionServer(sessionWith("""{"version":"0.3.0","api":2}""")), minServer = need2)
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        val g = fixture(null, sessionServer(sessionWith("""{"version":"0.3.0","api":2}""", """"authEnabled":true,"authenticated":false""")), minServer = need2)
        g.auth.start().join()
        assertEquals(AuthState.LoginRequired(), g.auth.state.value)
    }

    @Test
    fun `the 404 stand-in never turns a server away`() = runAuth {
        val f = fixture(null, server { Triple(HttpStatusCode.NotFound, "", ok) }, minServer = need2)
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
    }

    @Test
    fun `with the default minimum an absent server block gives the normal path`() = runAuth {
        assertEquals(0, MIN_SERVER.api)
        val f = fixture("tok", sessionServer(sessionOnUser))
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
    }

    @Test
    fun `a recheck re-runs the test and leaves the update screen when the server was updated`() = runAuth {
        var api = 1
        val f = fixture("tok", server { Triple(HttpStatusCode.OK, sessionWith("""{"version":"0.3.0","api":$api}"""), ok) }, minServer = need2)
        f.auth.start().join()
        assertIs<AuthState.ServerTooOld>(f.auth.state.value)
        f.auth.recheck().join()
        assertIs<AuthState.ServerTooOld>(f.auth.state.value)
        assertEquals(2, f.server.requests.size)
        api = 2
        f.auth.recheck().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        assertEquals(3, f.server.requests.size)
    }

    @Test
    fun `another address from the update screen runs the test on that server`() = runAuth {
        val f = fixture("tok", server { req ->
            val api = if (req.url.host == "other.example.com") 2 else 1
            Triple(HttpStatusCode.OK, sessionWith("""{"version":"0.3.0","api":$api}""", """"authEnabled":true,"authenticated":false"""), ok)
        }, minServer = need2)
        f.auth.start().join()
        assertIs<AuthState.ServerTooOld>(f.auth.state.value)
        f.auth.useServer("https://other.example.com").join()
        assertEquals("other.example.com", f.server.requests.last().url.host)
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        f.auth.useServer("https://third.example.com").join()
        assertEquals(AuthState.ServerTooOld("0.3.0", "0.3.0"), f.auth.state.value)
    }

    @Test
    fun `an address saved in Settings is checked and a server below the minimum is turned away`() = runAuth {
        val f = fixture("tok", server { req ->
            val api = if (req.url.host == "old.example.com") 1 else 2
            Triple(HttpStatusCode.OK, sessionWith("""{"version":"0.2.0","api":$api}"""), ok)
        }, minServer = need2)
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        f.settings.setServerUrl("https://old.example.com")
        f.auth.serverChanged().join()
        assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0"), f.auth.state.value)
    }

    @Test
    fun `a retry from the login screen runs the test`() = runAuth {
        var api = 2
        val f = fixture(null, server { Triple(HttpStatusCode.OK, sessionWith("""{"version":"0.2.0","api":$api}""", """"authEnabled":true,"authenticated":false"""), ok) }, minServer = need2)
        f.auth.start().join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        api = 1
        f.auth.retry(URL).join()
        assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0"), f.auth.state.value)
    }

    @Test
    fun `after the first password change the session is tested again`() = runAuth {
        var api = 2
        val f = fixture("tok", server { Triple(HttpStatusCode.OK, sessionWith("""{"version":"0.2.0","api":$api}"""), ok) }, minServer = need2)
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        api = 1
        f.auth.passwordChosen().join()
        assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0"), f.auth.state.value)
    }

    @Test
    fun `a login whose session read says the server is too old ends on the update screen`() = runAuth {
        var api = 2
        val f = fixture(null, server { req ->
            if (req.url.encodedPath == "/api/auth/login") Triple(HttpStatusCode.OK, """{"token":"t"}""", ok)
            else Triple(HttpStatusCode.OK, sessionWith("""{"version":"0.2.0","api":$api}""", """"authEnabled":true,"authenticated":false"""), ok)
        }, minServer = need2)
        f.auth.start().join()
        assertEquals(AuthState.LoginRequired(), f.auth.state.value)
        api = 1
        f.auth.login(URL, "alex", "pw").join()
        assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0"), f.auth.state.value)
    }

    // ---- "too old" is remembered per address for a start that cannot reach the server (ADR 0044 section 4, BL-314)

    private val oldServer = """{"version":"0.2.0","api":1}"""
    private val newServer = """{"version":"0.3.0","api":2}"""
    private val down = Triple(HttpStatusCode.ServiceUnavailable, "", ok)
    private fun answer(body: String) = Triple(HttpStatusCode.OK, body, ok)

    @Test
    fun `a server last known too old shows the update screen when it cannot be reached and never the app`() = runAuth {
        var up = true
        // A stored token, and in the second run also a "no logins" memory: both would open the app.
        for (lastAuthEnabled in listOf(null, false)) {
            up = true
            val f = fixture("tok", server { if (up) answer(sessionWith(oldServer)) else down }, lastAuthEnabled = lastAuthEnabled, minServer = need2)
            f.auth.start().join()
            up = false
            f.auth.recheck().join()
            assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0"), f.auth.state.value)
            assertFalse(f.auth.canLogOut.value)
            assertEquals("tok", f.tokens.get())
        }
    }

    @Test
    fun `a server that told no version is remembered as too old with an unknown version`() = runAuth {
        var up = true
        val f = fixture("tok", server { if (up) answer(sessionOnUser) else down }, minServer = need2)
        f.auth.start().join()
        up = false
        f.auth.recheck().join()
        assertEquals(AuthState.ServerTooOld(null, "0.3.0"), f.auth.state.value)
    }

    @Test
    fun `a later answer that is new enough clears too old and the app opens when the server is unreachable`() = runAuth {
        var block: String? = oldServer
        val f = fixture("tok", server { block?.let { answer(sessionWith(it)) } ?: down }, minServer = need2)
        f.auth.start().join()
        block = newServer
        f.auth.recheck().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        block = null
        f.auth.recheck().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
    }

    @Test
    fun `too old is remembered for one address only`() = runAuth {
        var up = true
        val f = fixture("tok", server { if (up) answer(sessionWith(oldServer)) else down }, minServer = need2)
        f.auth.start().join()
        up = false
        f.auth.useServer("https://other.example.com").join()
        assertEquals(AuthState.Unreachable(), f.auth.state.value)
        f.auth.useServer(URL).join()
        assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0"), f.auth.state.value)
    }

    @Test
    fun `too old read right after a login is remembered`() = runAuth {
        var block: String? = newServer
        val f = fixture(null, server { req ->
            val server = block
            when {
                server == null -> down
                req.url.encodedPath == "/api/auth/login" -> {
                    block = oldServer
                    answer("""{"token":"t"}""")
                }
                else -> answer(sessionWith(server, """"authEnabled":true,"authenticated":false"""))
            }
        }, minServer = need2)
        f.auth.start().join()
        f.auth.login(URL, "alex", "pw").join()
        block = null
        f.auth.recheck().join()
        assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0"), f.auth.state.value)
    }

    @Test
    fun `too old read for the demo question is remembered`() = runAuth {
        var up = false
        val f = fixture("tok", server { if (up) answer(sessionWith(oldServer)) else down }, minServer = need2)
        f.auth.start().join()
        assertEquals(AuthState.Ready, f.auth.state.value)
        up = true
        f.auth.readDemo()
        up = false
        f.auth.recheck().join()
        assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0"), f.auth.state.value)
    }

    @Test
    fun `too old read by the demo button is remembered for the demo address`() = runAuth {
        var up = true
        val f = fixture(null, server { if (up) answer(sessionWith(oldServer, """"authEnabled":true,"authenticated":false""")) else down }, storedUrl = null, minServer = need2)
        f.auth.start().join()
        f.auth.tryDemo("", "").join()
        up = false
        f.auth.useServer(demoUrl).join()
        assertEquals(AuthState.ServerTooOld("0.2.0", "0.3.0"), f.auth.state.value)
    }

    @Test
    fun `the update screen words equal the minimum and say unknown when the server told no version`() {
        assertEquals("Je server draait OpenCoach 0.2.0. Deze app heeft 0.3.0 of nieuwer nodig.", Lang.NL.auth.serverOld("0.2.0", "0.3.0"))
        assertEquals("Your server runs an older version of OpenCoach. This app needs 0.3.0 or newer.", Lang.EN.auth.serverOld(null, "0.3.0"))
        assertEquals(Lang.NL.auth.serverOld(null, "0.3.0"), Lang.NL.auth.serverOld("  ", "0.3.0"))
    }

    @Test
    fun `the server block decodes with and without a version and an unknown field`() {
        assertEquals(ServerInfo("0.4.1", 3), decodeSession("""{"authEnabled":true,"authenticated":false,"server":{"version":"0.4.1","api":3,"extra":1}}""").server)
        assertEquals(ServerInfo(null, 0), decodeSession("""{"authEnabled":true,"authenticated":false,"server":{}}""").server)
        assertNull(decodeSession(sessionOnAnonymous).server)
    }

    // ---- words

    @Test
    fun `every login error has Dutch and English words and the wrong password wording matches the web`() {
        assertEquals("Gebruikersnaam of wachtwoord klopt niet.", Lang.NL.auth.error(LoginError(LoginError.Kind.INVALID_CREDENTIALS)))
        assertEquals("Username or password is wrong.", Lang.EN.auth.error(LoginError(LoginError.Kind.INVALID_CREDENTIALS)))
        Lang.entries.forEach { lang ->
            LoginError.Kind.entries.forEach { kind ->
                assertTrue(lang.auth.error(LoginError(kind, 9)).isNotBlank(), "$lang $kind")
            }
        }
        assertTrue(Lang.NL.auth.error(LoginError(LoginError.Kind.TOO_MANY_ATTEMPTS, 9)).contains("9 minuten"))
        assertTrue(Lang.EN.auth.error(LoginError(LoginError.Kind.TOO_MANY_ATTEMPTS, 1)).contains("1 minute."))
    }
}
