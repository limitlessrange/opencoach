package dev.opencoach.mobile

import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.AuthStore
import dev.opencoach.mobile.state.LoginError
import dev.opencoach.mobile.state.LoginStep
import dev.opencoach.mobile.state.LoginStepTable
import dev.opencoach.mobile.state.LoginTap
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0049 section 3.3 and 3.6 (#47): the login's code step. The store maps the three answers; the table says what each cell of the step table does. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LoginSecondStepTest {
    private val url = "https://garmin.example.com"
    private val problem = headersOf(HttpHeaders.ContentType, "application/problem+json")
    private val ok = headersOf(HttpHeaders.ContentType, "application/json")
    private fun refusal(status: Int, code: String) = """{"status":$status,"code":"$code"}"""

    private class Run(val auth: AuthStore, val bodies: ConcurrentLog<String>, val tokens: InMemoryTokenStore)

    /** [answer] gets the login body and gives status and text; a session read after a login says Alex is in. */
    private fun run(scope: CoroutineScope, answer: (String) -> Pair<HttpStatusCode, String>): Run {
        val bodies = ConcurrentLog<String>()
        val tokens = InMemoryTokenStore().also { it.useServer(url) }
        val settings = AppSettings(InMemoryStore(mutableMapOf(AppSettings.SERVER_URL to url)), tokens)
        val client = HttpClient(MockEngine { req ->
            if (req.url.encodedPath == "/api/auth/login") {
                val body = req.body.toByteArray().decodeToString()
                bodies += body
                val (status, text) = answer(body)
                respond(text, status, if (status.value >= 400) problem else ok)
            } else {
                respond("""{"authEnabled":true,"authenticated":true,"user":{"username":"alex","role":"USER"}}""", HttpStatusCode.OK, ok)
            }
        })
        val api = OpenCoachApi(url, client, tokens)
        return Run(AuthStore(scope, settings, tokens, { api }, label = { "iPhone" }, initial = AuthState.LoginRequired(), sessionTimeoutMs = null), bodies, tokens)
    }

    private fun runIt(block: suspend (CoroutineScope) -> Unit) = runTest { block(CoroutineScope(UnconfinedTestDispatcher(testScheduler))) }

    // ---- the store

    @Test
    fun `a first login sends no code field at all`() = runIt { scope ->
        val r = run(scope) { HttpStatusCode.Unauthorized to refusal(401, "SECOND_FACTOR_REQUIRED") }
        r.auth.login(url, "alex", "pw").join()
        assertFalse(r.bodies.single().contains("code"), r.bodies.single().replace("pw", "***"))
    }

    @Test
    fun `SECOND_FACTOR_REQUIRED SECOND_FACTOR_INVALID and SECRETS_KEY_MISSING become their own kinds`() = runIt { scope ->
        val cases = listOf(
            Triple(401, "SECOND_FACTOR_REQUIRED", LoginError.Kind.SECOND_REQUIRED),
            Triple(401, "SECOND_FACTOR_INVALID", LoginError.Kind.SECOND_INVALID),
            Triple(503, "SECRETS_KEY_MISSING", LoginError.Kind.SECOND_KEY_MISSING),
        )
        for ((status, code, kind) in cases) {
            val r = run(scope) { HttpStatusCode.fromValue(status) to refusal(status, code) }
            r.auth.login(url, "alex", "pw").join()
            assertEquals(kind, assertIs<AuthState.LoginRequired>(r.auth.state.value).error?.kind, code)
            assertNull(r.tokens.get(), "no token after $code")
        }
    }

    @Test
    fun `a login with a code sends it normalized and a good answer opens the app`() = runIt { scope ->
        val r = run(scope) { body -> if (body.contains("\"code\":\"123456\"")) HttpStatusCode.OK to """{"token":"t1"}""" else HttpStatusCode.Unauthorized to refusal(401, "SECOND_FACTOR_INVALID") }
        r.auth.login(url, "alex", "pw", " 123 456 ").join()
        assertTrue(r.bodies.single().contains("\"code\":\"123456\""))
        assertIs<AuthState.Ready>(r.auth.state.value)
    }

    @Test
    fun `a wrong code keeps the login screen and stores no token`() = runIt { scope ->
        val r = run(scope) { HttpStatusCode.Unauthorized to refusal(401, "SECOND_FACTOR_INVALID") }
        r.auth.login(url, "alex", "pw", "000000").join()
        assertEquals(LoginError.Kind.SECOND_INVALID, assertIs<AuthState.LoginRequired>(r.auth.state.value).error?.kind)
        assertNull(r.tokens.get())
    }

    // ---- the step table, cell by cell

    private val open = LoginStep(second = true)

    @Test
    fun `waiting and an empty code says second-empty and sends nothing`() {
        val tap = assertIs<LoginTap.Empty>(LoginStepTable.tap(open, "  - ", busy = false))
        assertTrue(tap.step.empty)
        assertTrue(tap.step.second)
    }

    @Test
    fun `waiting and a code sends it`() {
        assertEquals(LoginTap.Send("123 456"), LoginStepTable.tap(open, "123 456", busy = false))
    }

    @Test
    fun `busy sends nothing and says nothing`() {
        assertEquals(LoginTap.Ignore, LoginStepTable.tap(open, "123456", busy = true))
        assertEquals(LoginTap.Ignore, LoginStepTable.tap(open, "", busy = true))
    }

    @Test
    fun `the server asking for the code opens the step with an empty field`() {
        val s = LoginStepTable.answered(LoginStep(), LoginError.Kind.SECOND_REQUIRED)
        assertTrue(s.second && s.clearCode && !s.clearPassword && !s.wrong)
    }

    @Test
    fun `a wrong code empties the field and keeps name and password`() {
        val s = LoginStepTable.answered(open, LoginError.Kind.SECOND_INVALID)
        assertTrue(s.second && s.wrong && s.clearCode)
        assertFalse(s.clearPassword)
    }

    @Test
    fun `changed credentials go back to the first step with the password emptied`() {
        val s = LoginStepTable.answered(open, LoginError.Kind.INVALID_CREDENTIALS)
        assertFalse(s.second)
        assertTrue(s.clearPassword)
    }

    @Test
    fun `too many attempts and no network keep the step and empty the code`() {
        for (kind in listOf(LoginError.Kind.TOO_MANY_ATTEMPTS, LoginError.Kind.NETWORK)) {
            val s = LoginStepTable.answered(open.copy(wrong = true), kind)
            assertTrue(s.second, "$kind keeps the step")
            assertFalse(s.wrong, "$kind has today's words, not the wrong sentence")
            assertTrue(s.clearCode)
            assertFalse(s.clearPassword)
        }
    }

    @Test
    fun `a missing server key opens the recovery field with its own sentence`() {
        val s = LoginStepTable.answered(open, LoginError.Kind.SECOND_KEY_MISSING)
        assertTrue(s.second && s.recovery && s.keyMissing)
    }

    @Test
    fun `a wrong code behind the password with no code step open stays on the first step and empties the password`() {
        val first = LoginStep()
        val wrong = LoginStepTable.answered(first, LoginError.Kind.SECOND_INVALID)
        assertFalse(wrong.second, "no code step was asked for")
        assertTrue(wrong.clearPassword && wrong.wrong && !wrong.keyMissing)
        assertEquals("second.wrong", LoginStepTable.firstStepLine(wrong))
        val key = LoginStepTable.answered(first, LoginError.Kind.SECOND_KEY_MISSING)
        assertFalse(key.second)
        assertTrue(key.clearPassword && key.keyMissing && !key.wrong)
        assertEquals("second.serverKey", LoginStepTable.firstStepLine(key))
    }

    @Test
    fun `the same two answers inside the code step still keep name and password`() {
        val wrong = LoginStepTable.answered(open, LoginError.Kind.SECOND_INVALID)
        assertTrue(wrong.second && wrong.wrong && !wrong.clearPassword)
        val key = LoginStepTable.answered(open, LoginError.Kind.SECOND_KEY_MISSING)
        assertTrue(key.second && key.recovery && key.keyMissing && !key.clearPassword)
        assertNull(LoginStepTable.firstStepLine(wrong), "inside the step the field says it")
        assertNull(LoginStepTable.firstStepLine(key))
        assertNull(LoginStepTable.firstStepLine(LoginStep()))
    }

    @Test
    fun `second-back and the idle timer empty the password and only when nothing runs`() {
        val b = LoginStepTable.back()
        assertFalse(b.second)
        assertTrue(b.clearPassword && b.clearCode)
        assertEquals(LoginStepTable.back(), LoginStepTable.idle(open, busy = false))
        assertNull(LoginStepTable.idle(open, busy = true))
        assertNull(LoginStepTable.idle(LoginStep(), busy = false), "the first step has no timer")
        assertEquals(300_000L, LoginStepTable.IDLE_MS)
    }

    @Test
    fun `swapping to the recovery code empties the field and toggles back`() {
        val r = LoginStepTable.toggleRecovery(open.copy(wrong = true))
        assertTrue(r.recovery && r.clearCode && !r.wrong)
        assertFalse(LoginStepTable.toggleRecovery(r).recovery)
    }

    @Test
    fun `the second step kinds never reach the result line and the others do`() {
        for (k in listOf(LoginError.Kind.SECOND_REQUIRED, LoginError.Kind.SECOND_INVALID, LoginError.Kind.SECOND_KEY_MISSING)) assertFalse(LoginStepTable.showsInResultLine(k), "$k")
        for (k in listOf(LoginError.Kind.TOO_MANY_ATTEMPTS, LoginError.Kind.NETWORK, LoginError.Kind.INVALID_CREDENTIALS)) assertTrue(LoginStepTable.showsInResultLine(k), "$k")
        assertFalse(LoginStepTable.showsInResultLine(null))
    }
}
