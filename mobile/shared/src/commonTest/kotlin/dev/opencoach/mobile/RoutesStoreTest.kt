package dev.opencoach.mobile

import dev.opencoach.mobile.state.RoutesStore
import dev.opencoach.mobile.text.AccountProblem
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0046 section 2.3 (#41): the table of the switch "Routes bewaren", cell by cell, against a server that behaves like the contract (a PUT with
 * `{"on":false}` and no `confirmed` is a 409 ROUTES_CONFIRM_REQUIRED; the demo refuses every PUT with 403 DEMO_READ_ONLY).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RoutesStoreTest {
    private val json = headersOf("Content-Type", "application/json")
    private val problem = headersOf("Content-Type", "application/problem+json")

    private class Server(var on: Boolean = true) {
        val puts = ConcurrentLog<String>()
        val gets = ConcurrentLog<String>()

        /** ok | 404 | 500 | broken (a 200 without `on`). */
        var getMode = "ok"

        /** ok | demo | 500 | offline | 502 (the server did it, the answer did not arrive) | 502-undone | broken (a 200 without `on`, done). */
        var putMode = "ok"
        var putGate: CompletableDeferred<Unit>? = null

        /** Holds the next read back AFTER it took what the server holds (a read sent before a write, answered after it). */
        var getGate: CompletableDeferred<Unit>? = null
    }

    private suspend fun MockRequestHandleScope.answer(s: Server, req: HttpRequestData): HttpResponseData {
        if (req.method == HttpMethod.Get) {
            s.gets += req.url.encodedPath
            val held = s.on
            s.getGate?.await()
            return when (s.getMode) {
                "404" -> respond("""{"status":404}""", HttpStatusCode.NotFound, problem)
                "500" -> respond("{}", HttpStatusCode.InternalServerError, problem)
                "broken" -> respond("{}", HttpStatusCode.OK, json)
                else -> respond("""{"on":$held}""", HttpStatusCode.OK, json)
            }
        }
        s.putGate?.await()
        val body = req.body.toByteArray().decodeToString()
        s.puts += body
        val wantsOff = body.contains(""""on":false""")
        val confirmed = body.contains(""""confirmed":true""")
        fun apply() { s.on = !wantsOff }
        return when (s.putMode) {
            "demo" -> respond("""{"status":403,"code":"DEMO_READ_ONLY"}""", HttpStatusCode.Forbidden, problem)
            "500" -> respond("{}", HttpStatusCode.InternalServerError, problem)
            "offline" -> throw RuntimeException("offline")
            "502" -> { apply(); respond("{}", HttpStatusCode.BadGateway, problem) }
            "502-undone" -> respond("{}", HttpStatusCode.BadGateway, problem)
            "broken" -> { apply(); respond("{}", HttpStatusCode.OK, json) }
            else -> {
                if (wantsOff && !confirmed) return respond("""{"status":409,"code":"ROUTES_CONFIRM_REQUIRED"}""", HttpStatusCode.Conflict, problem)
                apply()
                respond("""{"on":${s.on}}""", HttpStatusCode.OK, json)
            }
        }
    }

    private class Rig(val store: RoutesStore, val server: Server)

    private fun run(server: Server = Server(), block: suspend Rig.() -> Unit) = runTest {
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val h = OwnDataHarness(scope) { answer(server, it) }
        Rig(RoutesStore(scope, h.api), server).block()
    }

    private suspend fun RoutesStore.settled() = busy.first { !it }
    private suspend fun RoutesStore.loaded(): Boolean = on.first { it != null } ?: false

    private suspend fun Rig.opened(): Rig { store.read(); store.loaded(); return this }

    /** A fixed pause on the real clock, so an answer that must NOT change anything has had the time to arrive. */
    private suspend fun quiet() = withContext(Dispatchers.Default) { delay(150) }

    // ---- the read ----

    @Test
    fun `a read of on gives the switch on and no line`() = run {
        store.read()
        assertEquals(true, store.loaded())
        assertNull(store.readError.value)
        assertEquals(listOf("/api/account/routes"), server.gets.toList())
    }

    @Test
    fun `a read of off gives the switch off`() = run(Server(on = false)) {
        store.read()
        store.on.first { it == false }
        assertNull(store.readError.value)
    }

    @Test
    fun `a 404 without a code is an older server and gives no row and no line`() = run(Server().also { it.getMode = "404" }) {
        store.read()
        quiet()
        assertEquals(1, server.gets.size)
        assertNull(store.on.value)
        assertNull(store.readError.value)
    }

    @Test
    fun `a failed read that is not an older server gives one line and no switch`() = run(Server().also { it.getMode = "500" }) {
        store.read()
        val err = store.readError.first { it != null }
        assertEquals(AccountProblem.FAILED, err?.problem)
        assertNull(store.on.value)
    }

    @Test
    fun `a read that answers 200 without on is a failed read with a line`() = run(Server().also { it.getMode = "broken" }) {
        store.read()
        assertEquals(AccountProblem.FAILED, store.readError.first { it != null }?.problem)
        assertNull(store.on.value)
    }

    @Test
    fun `Opnieuw after a failed read reads again and draws the switch`() = run(Server().also { it.getMode = "500" }) {
        store.read()
        store.readError.first { it != null }
        server.getMode = "ok"
        store.retry()
        assertEquals(true, store.loaded())
        assertNull(store.readError.value)
        assertEquals(2, server.gets.size)
    }

    // ---- turning on ----

    @Test
    fun `turning on sends on true at once with no question`() = run(Server(on = false)) {
        opened()
        store.change(true)
        store.settled()
        assertEquals(listOf("""{"on":true}"""), server.puts.toList())
        assertEquals(true, store.on.value)
        assertEquals(false, store.asking.value)
        assertNull(store.line.value)
    }

    // ---- turning off ----

    @Test
    fun `turning off opens the question and sends nothing`() = run {
        opened()
        store.change(false)
        assertTrue(store.asking.value)
        assertTrue(server.puts.isEmpty())
        assertEquals(true, store.on.value, "the switch has not moved")
    }

    @Test
    fun `Annuleren closes the question and sends nothing`() = run {
        opened()
        store.change(false)
        store.cancel()
        assertEquals(false, store.asking.value)
        assertTrue(server.puts.isEmpty())
        assertEquals(true, store.on.value)
    }

    @Test
    fun `the verb sends on false with confirmed true and the switch moves on the 200`() = run {
        opened()
        store.change(false)
        store.confirm()
        store.settled()
        assertEquals(listOf("""{"on":false,"confirmed":true}"""), server.puts.toList())
        assertEquals(false, store.on.value)
        assertEquals(false, store.asking.value)
        assertNull(store.line.value)
    }

    @Test
    fun `the verb without a question sends nothing`() = run {
        opened()
        store.confirm()
        assertTrue(server.puts.isEmpty())
    }

    @Test
    fun `a tap before the read has answered does nothing`() = run {
        store.change(false)
        assertEquals(false, store.asking.value)
        store.change(true)
        assertTrue(server.puts.isEmpty())
    }

    // ---- busy ----

    @Test
    fun `a second tap and the cancel do nothing while a write runs`() = run {
        opened()
        server.putGate = CompletableDeferred()
        store.change(false)
        store.confirm()
        assertTrue(store.busy.value)
        store.confirm()
        store.change(true)
        store.cancel()
        assertTrue(store.asking.value, "the question stays while busy")
        server.putGate?.complete(Unit)
        store.settled()
        assertEquals(1, server.puts.size)
        assertEquals(false, store.on.value)
    }

    // ---- a definite failure: the old value stays, one line, no new read ----

    @Test
    fun `a failed write keeps the old value shows a line and closes the question`() = run(Server().also { it.putMode = "500" }) {
        opened()
        store.change(false)
        store.confirm()
        store.settled()
        assertEquals(true, store.on.value)
        assertEquals(AccountProblem.FAILED, store.line.value?.problem)
        assertEquals(false, store.asking.value)
        assertEquals(1, server.gets.size, "a definite answer does not read again")
    }

    @Test
    fun `the demo refuses the write with its own line and the switch stays`() = run(Server().also { it.putMode = "demo" }) {
        opened()
        store.change(false)
        store.confirm()
        store.settled()
        assertEquals(true, store.on.value)
        assertEquals(AccountProblem.DEMO, store.line.value?.problem)
        assertEquals(1, server.gets.size)
    }

    @Test
    fun `a new tap clears the line`() = run(Server().also { it.putMode = "500" }) {
        opened()
        store.change(false)
        store.confirm()
        store.settled()
        assertTrue(store.line.value != null)
        store.change(false)
        assertNull(store.line.value)
    }

    // ---- an uncertain write: read again, set the switch from it, the line stays ----

    @Test
    fun `a write with no network reads again and the line stays`() = run(Server().also { it.putMode = "offline" }) {
        opened()
        store.change(false)
        store.confirm()
        store.settled()
        assertEquals(AccountProblem.UNREACHABLE, store.line.value?.problem)
        assertEquals(2, server.gets.size, "read again")
        assertEquals(true, store.on.value, "the server never got it: still on")
    }

    @Test
    fun `a 502 after the server did it sets the switch off from the new read and the line stays`() = run(Server().also { it.putMode = "502" }) {
        opened()
        store.change(false)
        store.confirm()
        store.settled()
        assertEquals(false, store.on.value, "the routes are already deleted: the switch says off")
        assertEquals(AccountProblem.UNREACHABLE, store.line.value?.problem)
        assertEquals(2, server.gets.size)
    }

    @Test
    fun `a 200 without on after the server did it sets the switch from the new read`() = run(Server().also { it.putMode = "broken" }) {
        opened()
        store.change(false)
        store.confirm()
        store.settled()
        assertEquals(false, store.on.value)
        assertTrue(store.line.value != null)
    }

    @Test
    fun `an uncertain write whose new read fails keeps the old value and the line`() = run(Server().also { it.putMode = "502-undone" }) {
        opened()
        server.getMode = "500"
        store.change(false)
        store.confirm()
        store.settled()
        assertEquals(true, store.on.value)
        assertEquals(AccountProblem.UNREACHABLE, store.line.value?.problem)
        assertEquals(2, server.gets.size)
        assertNull(store.readError.value, "the shown switch is not replaced by a read line")
    }

    // ---- leaving, and coming back to the front ----

    @Test
    fun `an answer that arrives after the page was left changes nothing`() = run {
        opened()
        server.putGate = CompletableDeferred()
        store.change(false)
        store.confirm()
        store.leave()
        server.putGate?.complete(Unit)
        withContext(Dispatchers.Default) { while (server.puts.size < 1) delay(5); delay(150) }
        assertNull(store.on.value)
        assertEquals(false, store.busy.value)
        assertNull(store.line.value)
    }

    @Test
    fun `leaving closes the question`() = run {
        opened()
        store.change(false)
        store.leave()
        assertEquals(false, store.asking.value)
        assertNull(store.on.value)
    }

    @Test
    fun `the page coming to the front reads again and takes the new value`() = run {
        opened()
        server.on = false
        store.onForeground()
        store.on.first { it == false }
        assertEquals(2, server.gets.size)
    }

    @Test
    fun `coming to the front before the page was opened reads nothing`() = run {
        store.onForeground()
        quiet()
        assertTrue(server.gets.isEmpty())
    }

    @Test
    fun `coming to the front after the page was left reads nothing`() = run {
        opened()
        store.leave()
        store.onForeground()
        quiet()
        assertEquals(1, server.gets.size)
    }

    @Test
    fun `coming to the front while a write runs reads nothing`() = run {
        opened()
        server.putGate = CompletableDeferred()
        store.change(false)
        store.confirm()
        store.onForeground()
        quiet()
        assertEquals(1, server.gets.size)
        server.putGate?.complete(Unit)
        store.settled()
    }

    @Test
    fun `a failed read on coming to the front keeps the switch and shows no line`() = run {
        opened()
        server.getMode = "500"
        store.onForeground()
        withContext(Dispatchers.Default) { while (server.gets.size < 2) delay(5); delay(150) }
        assertEquals(true, store.on.value)
        assertNull(store.readError.value)
    }

    @Test
    fun `a read sent before a whole write and answered after it does not bring the old value back`() = run {
        opened()
        server.getGate = CompletableDeferred()
        store.onForeground()
        withContext(Dispatchers.Default) { while (server.gets.size < 2) delay(5) }
        store.change(false)
        store.confirm()
        store.settled()
        assertEquals(false, store.on.value)
        server.getGate?.complete(Unit)
        quiet()
        assertEquals(false, store.on.value, "the old answer of the read did not land")
    }

    @Test
    fun `a read that says off closes the open question`() = run {
        opened()
        store.change(false)
        assertTrue(store.asking.value)
        server.on = false
        store.onForeground()
        store.asking.first { !it }
        assertEquals(false, store.on.value)
    }

    @Test
    fun `a read that says older server closes the open question`() = run {
        opened()
        store.change(false)
        server.getMode = "404"
        store.onForeground()
        store.asking.first { !it }
        assertNull(store.on.value)
    }

    @Test
    fun `a state set by hand for a snapshot is not replaced by a read`() = run {
        store.debugState(on = false)
        store.read()
        store.onForeground()
        quiet()
        assertTrue(server.gets.isEmpty())
        assertEquals(false, store.on.value)
    }
}
