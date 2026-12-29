package dev.opencoach.mobile

import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.settings.PlanningKept
import dev.opencoach.mobile.state.AuthStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * ADR 0051 H9: the Friday the question was on a screen of this device is the account's local data: kept before it is sent, and gone with the other
 * local data when the login ends (log-out, everywhere, account deleted, a rejected login, another server) or is replaced by another account's.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlanningKeptTest {
    private val url = "https://garmin.example.com"

    @Test
    fun `a Friday is kept and read back and a value that is no date is none`() {
        val store = InMemoryStore()
        val kept = PlanningKept(store)
        assertNull(kept.friday())
        kept.keep("2026-12-04")
        assertEquals("2026-12-04", kept.friday())
        store.set(PlanningKept.KEY, "soon")
        assertNull(kept.friday())
    }

    private inner class Rig(scope: CoroutineScope) {
        val prefs = InMemoryStore(mapOf(AppSettings.SERVER_URL to url, PlanningKept.KEY to "2026-12-04"))
        val tokens = InMemoryTokenStore().also { it.useServer(url); it.set("tok") }
        val settings = AppSettings(prefs, tokens)
        val auth: AuthStore
        init {
            val ok = headersOf(HttpHeaders.ContentType, "application/json")
            val apiFor = { u: String ->
                OpenCoachApi(u, HttpClient(MockEngine { req ->
                    when (req.url.encodedPath) {
                        "/api/auth/session" -> respond("""{"authEnabled":true,"authenticated":true,"user":{"username":"alex","role":"ADMIN"}}""", HttpStatusCode.OK, ok)
                        "/api/auth/login" -> respond("""{"token":"tok-new"}""", HttpStatusCode.OK, ok)
                        else -> respond("", HttpStatusCode.NoContent, ok)
                    }
                }), tokens)
            }
            auth = AuthStore(scope, settings, tokens, apiFor, label = { "iPhone" }, sessionTimeoutMs = null)
        }
        fun kept() = PlanningKept(prefs).friday()
    }

    private fun run(block: suspend Rig.() -> Unit) = runTest { block(Rig(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))) }

    @Test
    fun `log-out forgets the kept Friday`() = run {
        assertEquals("2026-12-04", kept())
        auth.logout().join()
        assertNull(kept())
    }

    @Test
    fun `log-out everywhere forgets it`() = run {
        auth.logoutAll().join()
        assertNull(kept())
    }

    @Test
    fun `a deleted account forgets it`() = run {
        auth.deleted()
        assertNull(kept())
    }

    @Test
    fun `a 401 in the app forgets it`() = run {
        auth.start().join()
        auth.onUnauthenticated()
        assertNull(kept())
    }

    @Test
    fun `another server address saved in the settings forgets it`() = run {
        auth.start().join()
        auth.serverChanged().join()
        assertNull(kept(), "that path goes to the session check without a login screen, so a Friday of the old server must not travel to the new one")
    }

    @Test
    fun `another address from the unreachable frame forgets it and an invalid one does not`() = run {
        auth.start().join()
        auth.useServer("not a url").join()
        assertEquals("2026-12-04", kept(), "nothing changed")
        auth.useServer("https://other.example.com").join()
        assertNull(kept())
    }

    @Test
    fun `another account's login that replaces this one starts without it`() = run {
        auth.login(url, "sam", "a-password").join()
        assertEquals("tok-new", tokens.get())
        assertNull(kept(), "the account switch never went through the login screen, so the login itself clears it")
    }
}
