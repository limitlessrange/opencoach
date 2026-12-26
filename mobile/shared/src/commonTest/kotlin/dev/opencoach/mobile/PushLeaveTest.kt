package dev.opencoach.mobile

import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.auth.InMemoryTokenStore
import dev.opencoach.mobile.push.PushLeaver
import dev.opencoach.mobile.push.PushLeaving
import dev.opencoach.mobile.push.PushMemory
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0050 A4: leaving is one function and every way out runs it. The leaver itself (the old login in the DELETE, what is local, the limit of
 * a few seconds) and the five ways out of [AuthStore] and [AppSettings] that call it, each with what it hands over.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PushLeaveTest {
    private val URL = "https://garmin.example.com"

    private class Leaves : PushLeaving {
        val calls = ConcurrentLog<String>()
        /** How often the auth store said "a login": turning on is allowed again (ADR 0050 A4). */
        var logins = 0
        override fun loggedIn() { logins++ }
        override suspend fun leave(server: String, token: String?, delete: Boolean) { calls += "leave $server $token $delete" }
        override fun leaveInBackground(server: String, token: String?, delete: Boolean): Job {
            calls += "background $server $token $delete"
            return Job().also { it.complete() }
        }
    }

    // ---- the leaver ----

    private class Rig(scope: kotlinx.coroutines.test.TestScope) {
        val server = FakeNotifyServer()
        val phone = FakePush().also { it.keys = dev.opencoach.mobile.push.PushKeys("pub-1", "sec-1") }
        val memory = PushMemory(InMemoryStore()).also { it.on = true; it.deviceId = "13"; it.token = "aa11"; it.markWasOn() }
        val leaver = PushLeaver(scope, phone, memory, { _, token -> server.api(scope, token) })
    }

    @Test
    fun `leaving deletes this phone's row at the old server with the old login`() = runTest {
        val r = Rig(this)
        r.leaver.leave(URL, "tok-old")
        assertEquals(listOf("DELETE /api/notifications/devices/13"), r.server.writes("DELETE", "/api/notifications/devices/"))
        assertEquals("Bearer tok-old", r.server.auth.last())
        assertEquals(1, r.phone.forgets)
    }

    @Test
    fun `leaving clears what the next person would inherit but keeps that it was on once`() = runTest {
        val r = Rig(this)
        r.leaver.leave(URL, "tok-old")
        assertFalse(r.memory.on)
        assertNull(r.memory.deviceId)
        assertNull(r.memory.token)
        assertTrue(r.memory.wasOn)
    }

    @Test
    fun `leaving without a session asks the server nothing`() = runTest {
        val r = Rig(this)
        r.leaver.leave(URL, null, delete = false)
        assertTrue(r.server.log.isEmpty())
        assertFalse(r.memory.on)
        assertEquals(1, r.phone.forgets)
    }

    @Test
    fun `leaving offline is not held up and still forgets`() = runTest {
        val r = Rig(this)
        r.server.network = true
        r.leaver.leave(URL, "tok-old")
        assertEquals(1, r.phone.forgets)
        assertFalse(r.memory.on)
    }

    @Test
    fun `leaving is held up for three seconds at most when the server hangs`() = runTest {
        val r = Rig(this)
        r.server.hold("/api/notifications/devices/13")
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)).let { s -> s.launch { r.leaver.leave(URL, "tok-old") } }
        runCurrent()
        advanceTimeBy(2_900)
        assertTrue(job.isActive, "still waiting inside the limit")
        advanceTimeBy(300)
        assertTrue(job.isCompleted, "the way out went on after 3 s")
        assertEquals(1, r.phone.forgets)
        r.server.release()
        advanceUntilIdle()
    }

    // The old test here ("an attempt that began while a way out waited keeps its keys") pinned the first order of ADR 0050 A4: the DELETE, then the
    // keys, unless an attempt began meanwhile (an epoch). The keys now go first and nothing can begin meanwhile, so it is this one instead.
    @Test
    fun `leaving forgets the keys and the memory before the DELETE is answered`() = runTest {
        val r = Rig(this)
        r.server.hold("/api/notifications/devices/13")
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)).let { s -> s.launch { r.leaver.leave(URL, "tok-old") } }
        runCurrent()
        assertTrue(job.isActive, "the DELETE hangs")
        assertEquals(listOf("DELETE /api/notifications/devices/13"), r.server.writes("DELETE", "/api/notifications/devices/"), "it was asked")
        assertEquals(1, r.phone.forgets, "the keys are already gone while it hangs")
        assertNull(r.phone.keys)
        assertFalse(r.memory.on)
        assertNull(r.memory.deviceId)
        r.server.release()
        advanceUntilIdle()
        assertEquals(1, r.phone.forgets, "and not deleted a second time")
    }

    @Test
    fun `leaving stands from its start until the next login`() = runTest {
        val r = Rig(this)
        assertFalse(r.leaver.leaving)
        r.leaver.leave(URL, "tok-old")
        assertTrue(r.leaver.leaving)
        r.leaver.loggedIn()
        assertFalse(r.leaver.leaving)
        r.leaver.leaveInBackground(URL, "tok-old", delete = false)
        assertTrue(r.leaver.leaving, "also the background way out")
    }

    @Test
    fun `leaving with nothing on this phone touches nothing`() = runTest {
        val r = Rig(this)
        r.memory.forget()
        r.phone.keys = null
        r.leaver.leave(URL, "tok")
        assertTrue(r.server.log.isEmpty())
        assertEquals(0, r.phone.forgets)
    }

    // ---- the ways out ----

    private fun runAuth(block: suspend Ways.() -> Unit) = runTest {
        block(Ways(CoroutineScope(UnconfinedTestDispatcher(testScheduler))))
    }

    private inner class Ways(val scope: CoroutineScope) {
        val leaves = Leaves()
        val tokens = InMemoryTokenStore().also { it.useServer(URL); it.set("tok") }
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to URL)), tokens)
        var session = """{"authEnabled":true,"authenticated":true,"user":{"username":"alex","role":"ADMIN"}}"""
        var logoutAllStatus = HttpStatusCode.NoContent
        var sessionStatus = HttpStatusCode.OK
        val auth: AuthStore
        init {
            val ok = headersOf(HttpHeaders.ContentType, "application/json")
            val apiFor = { url: String ->
                OpenCoachApi(url, HttpClient(MockEngine { req ->
                    when (req.url.encodedPath) {
                        "/api/auth/session" -> respond(session, sessionStatus, ok)
                        "/api/auth/login" -> respond("""{"token":"tok-new"}""", HttpStatusCode.OK, ok)
                        "/api/auth/logout-all" -> respond("", logoutAllStatus, ok)
                        else -> respond("", HttpStatusCode.NoContent, ok)
                    }
                }), tokens)
            }
            auth = AuthStore(scope, settings, tokens, apiFor, label = { "iPhone" }, sessionTimeoutMs = null, push = leaves)
            settings.onLeavingServer = { url, token -> leaves.leaveInBackground(url, token) }
        }
    }

    @Test
    fun `logout leaves first with the login it has`() = runAuth {
        auth.logout().join()
        assertEquals(listOf("leave $URL tok true"), leaves.calls.toList())
    }

    @Test
    fun `logout everywhere leaves once the server ended all sessions and asks nothing`() = runAuth {
        auth.logoutAll().join()
        assertEquals(listOf("leave $URL null false"), leaves.calls.toList())
    }

    @Test
    fun `logout everywhere that the server refuses leaves nothing`() = runAuth {
        logoutAllStatus = HttpStatusCode.InternalServerError
        auth.logoutAll().join()
        assertTrue(leaves.calls.isEmpty(), "still logged in: ${leaves.calls.toList()}")
    }

    @Test
    fun `a deleted account leaves in the background without a request`() = runAuth {
        auth.deleted()
        assertEquals(listOf("background $URL null false"), leaves.calls.toList())
    }

    @Test
    fun `a login the server no longer accepts leaves`() = runAuth {
        session = """{"authEnabled":true,"authenticated":false,"user":null}"""
        auth.start().join()
        assertEquals(listOf("background $URL null false"), leaves.calls.toList())
    }

    @Test
    fun `a 401 while in the app leaves once`() = runAuth {
        auth.start().join()
        auth.onUnauthenticated()
        assertEquals(listOf("background $URL null false"), leaves.calls.toList())
    }

    @Test
    fun `another server leaves the old one with the old login`() = runAuth {
        assertTrue(settings.setServerUrl("https://other.example.com"))
        assertEquals(listOf("background $URL tok true"), leaves.calls.toList())
    }

    @Test
    fun `the same server address leaves nothing`() = runAuth {
        settings.setServerUrl("https://garmin.example.com/")
        assertTrue(leaves.calls.isEmpty())
    }

    @Test
    fun `a demo session answer is kept after the login`() = runAuth {
        session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN"},"demo":{"username":"demo","password":"Vr1jdag-Demo-2026"}}"""
        auth.start().join()
        assertTrue(auth.demoServer.value)
    }

    @Test
    fun `a session answer without demo is no demo`() = runAuth {
        auth.start().join()
        assertFalse(auth.demoServer.value)
    }

    // ---- S4: a login that replaces a stored one ----

    @Test
    fun `a login that replaces a stored one leaves for the old one first with the old login`() = runAuth {
        auth.login(URL, "alex", "a-password").join()
        assertEquals(listOf("background $URL tok true"), leaves.calls.toList())
        assertEquals("tok-new", tokens.get())
        assertEquals(1, leaves.logins, "and turning on is allowed again")
    }

    @Test
    fun `a normal login after a logout makes no DELETE`() = runAuth {
        auth.logout().join()
        auth.login(URL, "alex", "a-password").join()
        assertEquals(listOf("leave $URL tok true"), leaves.calls.toList(), "only the logout left")
        assertEquals(1, leaves.logins)
    }

    @Test
    fun `a session that opens the app without a login lets turning on again`() = runAuth {
        auth.start().join()
        assertEquals(1, leaves.logins)
    }

    @Test
    fun `an app that opens because its server without logins is down lets turning on again`() = runAuth {
        session = """{"authEnabled":false,"authenticated":false,"user":null}"""
        auth.start().join()
        sessionStatus = HttpStatusCode.InternalServerError
        auth.serverChanged().join()
        assertEquals(dev.opencoach.mobile.state.AuthState.Ready, auth.state.value)
        assertEquals(2, leaves.logins)
    }

    @Test
    fun `a session that wants a login does not`() = runAuth {
        session = """{"authEnabled":true,"authenticated":false,"user":null}"""
        auth.start().join()
        assertEquals(0, leaves.logins)
    }

    // ---- N3: the demo flag belongs to one server ----

    @Test
    fun `the demo flag of a server goes when the server changes`() = runAuth {
        session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN"},"demo":{"username":"demo","password":"Vr1jdag-Demo-2026"}}"""
        auth.start().join()
        assertTrue(auth.demoServer.value)
        assertTrue(auth.demoKnown.value)
        assertTrue(settings.setServerUrl("https://other.example.com"))
        sessionStatus = HttpStatusCode.InternalServerError
        auth.serverChanged().join()
        assertFalse(auth.demoServer.value, "the other server has not said so")
        assertFalse(auth.demoKnown.value)
    }

    @Test
    fun `the demo flag of a server goes when another address is used from the unreachable frame`() = runAuth {
        session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN"},"demo":{"username":"demo","password":"Vr1jdag-Demo-2026"}}"""
        auth.start().join()
        assertTrue(auth.demoKnown.value)
        sessionStatus = HttpStatusCode.InternalServerError
        auth.useServer("https://other.example.com").join()
        assertFalse(auth.demoServer.value, "the other server has not said so")
        assertFalse(auth.demoKnown.value)
    }

    @Test
    fun `a demo flag not read yet is read on demand and then known`() = runAuth {
        session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN"},"demo":{"username":"demo","password":"Vr1jdag-Demo-2026"}}"""
        assertFalse(auth.demoKnown.value)
        assertEquals(true, auth.readDemo())
        assertTrue(auth.demoKnown.value)
        assertTrue(auth.demoServer.value)
        sessionStatus = HttpStatusCode.InternalServerError
        assertEquals(true, auth.readDemo(), "known: no second read")
    }

    @Test
    fun `a demo flag that cannot be read is null`() = runAuth {
        sessionStatus = HttpStatusCode.InternalServerError
        assertNull(auth.readDemo())
        assertFalse(auth.demoKnown.value)
    }
}
