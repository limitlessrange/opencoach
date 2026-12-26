package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.RecoveryCodes
import dev.opencoach.mobile.api.SecondFactorSetup
import dev.opencoach.mobile.api.SecondFactorState
import dev.opencoach.mobile.state.CodeProblem
import dev.opencoach.mobile.state.HoldForm
import dev.opencoach.mobile.state.SecondAsk
import dev.opencoach.mobile.state.SecondPhase
import dev.opencoach.mobile.state.SecondStepFlow
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.text.SecondProblem
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0049 section 3.2 and 3.6 (#47) "Tweede stap" as a flow, cell by cell (phase x action), on the answers of `0049-fixtures/second-factor.json`:
 * what is sent, what is cleared, what the page shows next, and that the key and the codes live nowhere but in the flow.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SecondStepFlowTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val problem = headersOf(HttpHeaders.ContentType, "application/problem+json")
    private val fixture = Json.parseToJsonElement(Fixtures.secondFactor).jsonObject
    private val off = fixture.getValue("off").toString()
    private val on = fixture.getValue("on").toString()
    private val onFew = fixture.getValue("onFew").toString()
    private val setup = fixture.getValue("setup").toString()
    private val codesBody = fixture.getValue("recoveryCodes").toString()
    private val secret = ApiJson.decodeFromString<SecondFactorSetup>(setup).secret
    private val uri = ApiJson.decodeFromString<SecondFactorSetup>(setup).otpauthUri
    private val codes = ApiJson.decodeFromString<RecoveryCodes>(codesBody).recoveryCodes

    private fun run(block: suspend (CoroutineScope) -> Unit) = runTest { block(CoroutineScope(UnconfinedTestDispatcher(testScheduler))) }

    private fun refusal(status: HttpStatusCode, code: String) = "{\"status\":${status.value},\"code\":\"$code\"}"

    /** The mock server of the second step: [state] is what GET says, [reply] the answer of each POST (path tail to status and body). */
    private class Server(var state: String, val reply: MutableMap<String, Pair<HttpStatusCode, String>> = mutableMapOf())

    private fun MockRequestHandleScope.answer(s: Server, req: HttpRequestData): HttpResponseData {
        val path = req.url.encodedPath
        if (req.method == HttpMethod.Get && path == "/api/auth/second-factor") return respond(s.state, HttpStatusCode.OK, json)
        val (status, body) = s.reply[path.substringAfterLast('/')] ?: (HttpStatusCode.NotFound to refusal(HttpStatusCode.NotFound, "AUTH_DISABLED"))
        return respond(body, status, if (status.value >= 400) problem else json)
    }

    private val OwnDataHarness.sent: List<String> get() = requests.map { "${it.method.value} ${it.url.encodedPath}" }

    private suspend fun SecondStepFlow.settled() = withContext(Dispatchers.Default) { withTimeout(10_000) { pending.first { it == 0 } } }

    private fun CoroutineScope.flow(s: Server, opened: MutableList<String> = mutableListOf(), took: Boolean = true, changes: MutableList<Int> = mutableListOf()): Pair<SecondStepFlow, OwnDataHarness> {
        val h = OwnDataHarness(this) { answer(s, it) }
        val f = SecondStepFlow(this, h.api, openLink = { url, done -> opened += url; done(took) }, changed = { changes += 1 })
        return f to h
    }

    private suspend fun SecondStepFlow.toKey(h: OwnDataHarness, s: Server) {
        s.reply["setup"] = HttpStatusCode.OK to setup
        load(); settled()
        setPassword("pw"); start(); settled()
        assertIs<SecondPhase.Key>(phase.value)
    }

    // ---- the fixture

    @Test
    fun `the fixture decodes to the three states and ten codes`() {
        assertEquals(SecondFactorState(false, null, 0), ApiJson.decodeFromString<SecondFactorState>(off))
        assertEquals(SecondFactorState(true, "2026-12-22T19:30:00Z", 10), ApiJson.decodeFromString<SecondFactorState>(on))
        assertEquals(2, ApiJson.decodeFromString<SecondFactorState>(onFew).recoveryCodesLeft)
        assertEquals(10, codes.size)
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", secret)
    }

    // ---- Loading

    @Test
    fun `loading an off state shows off and an on state shows on with its day and codes left`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.load(); f.settled()
        assertEquals(SecondPhase.Off, f.phase.value)
        s.state = on
        f.load(); f.settled()
        val p = assertIs<SecondPhase.On>(f.phase.value)
        assertEquals("2026-12-22T19:30:00Z", p.since)
        assertEquals(10, p.left)
        assertEquals(listOf("GET /api/auth/second-factor", "GET /api/auth/second-factor"), h.sent)
    }

    @Test
    fun `a failed first read shows the read error and Opnieuw reads again`() = run { scope ->
        val s = Server(refusal(HttpStatusCode.NotFound, "AUTH_DISABLED"))
        val h = OwnDataHarness(scope) { if (it.url.encodedPath.endsWith("second-factor") && s.state == "up") respond(off, HttpStatusCode.OK, json) else respond("", HttpStatusCode.NotFound, problem) }
        val f = SecondStepFlow(scope, h.api)
        f.load(); f.settled()
        assertIs<SecondPhase.ReadError>(f.phase.value)
        s.state = "up"
        f.load(); f.settled()
        assertEquals(SecondPhase.Off, f.phase.value)
    }

    // ---- Off x start

    @Test
    fun `off with no password typed sends nothing on start`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.load(); f.settled()
        f.start(); f.settled()
        assertEquals(listOf("GET /api/auth/second-factor"), h.sent)
        assertEquals(SecondPhase.Off, f.phase.value)
    }

    @Test
    fun `off with a password sends only the password and shows the key then clears the password`() = run { scope ->
        val s = Server(off, mutableMapOf("setup" to (HttpStatusCode.OK to setup)))
        val (f, h) = scope.flow(s)
        f.load(); f.settled()
        f.setPassword("hunter2"); f.start(); f.settled()
        assertEquals("""{"password":"hunter2"}""", h.bodies.last())
        val key = assertIs<SecondPhase.Key>(f.phase.value)
        assertEquals(secret, key.secret)
        assertEquals(uri, key.uri)
        assertEquals("", f.password.value)
        assertFalse(f.busy.value)
    }

    @Test
    fun `a second tap on start while it runs sends one request`() = run { scope ->
        val gate = CompletableDeferred<Unit>()
        val s = Server(off, mutableMapOf("setup" to (HttpStatusCode.OK to setup)))
        val h = OwnDataHarness(scope) { req -> if (req.method == HttpMethod.Post) gate.await(); answer(s, req) }
        val f = SecondStepFlow(scope, h.api)
        f.load(); f.settled()
        f.setPassword("pw"); f.start(); f.start()
        assertTrue(f.busy.value)
        gate.complete(Unit)
        f.settled()
        assertEquals(1, h.sent.count { it.startsWith("POST") })
    }

    @Test
    fun `start with the wrong password says so keeps off and clears the password`() = run { scope ->
        val s = Server(off, mutableMapOf("setup" to (HttpStatusCode.Unauthorized to refusal(HttpStatusCode.Unauthorized, "INVALID_CREDENTIALS"))))
        val (f, _) = scope.flow(s)
        f.load(); f.settled()
        f.setPassword("nope"); f.start(); f.settled()
        assertEquals(SecondPhase.Off, f.phase.value)
        assertEquals(AccountProblem.WRONG_PASSWORD, f.error.value?.account?.problem)
        assertEquals("", f.password.value)
    }

    @Test
    fun `start on a server without a secrets key says second noKey`() = run { scope ->
        val s = Server(off, mutableMapOf("setup" to (HttpStatusCode.ServiceUnavailable to refusal(HttpStatusCode.ServiceUnavailable, "SECRETS_KEY_MISSING"))))
        val (f, _) = scope.flow(s)
        f.load(); f.settled()
        f.setPassword("pw"); f.start(); f.settled()
        assertEquals(SecondProblem.NO_KEY, f.error.value?.problem)
        assertEquals(SecondPhase.Off, f.phase.value)
    }

    @Test
    fun `start answered second factor on reads the state again and shows on`() = run { scope ->
        val s = Server(off, mutableMapOf("setup" to (HttpStatusCode.Conflict to refusal(HttpStatusCode.Conflict, "SECOND_FACTOR_ON"))))
        val (f, h) = scope.flow(s)
        f.load(); f.settled()
        s.state = on
        f.setPassword("pw"); f.start(); f.settled()
        assertIs<SecondPhase.On>(f.phase.value)
        assertEquals("GET /api/auth/second-factor", h.sent.last())
        assertNull(f.error.value)
    }

    @Test
    fun `a demo server refuses start with its own line`() = run { scope ->
        val s = Server(off, mutableMapOf("setup" to (HttpStatusCode.Forbidden to refusal(HttpStatusCode.Forbidden, "DEMO_READ_ONLY"))))
        val (f, _) = scope.flow(s)
        f.load(); f.settled()
        f.setPassword("pw"); f.start(); f.settled()
        assertEquals(AccountProblem.DEMO, f.error.value?.account?.problem)
        assertEquals(SecondPhase.Off, f.phase.value)
    }

    @Test
    fun `start refused with too many tries says how long to wait`() = run { scope ->
        val h = OwnDataHarness(scope) { req ->
            if (req.method == HttpMethod.Get) respond(off, HttpStatusCode.OK, json)
            else respond(refusal(HttpStatusCode.TooManyRequests, "TOO_MANY_ATTEMPTS"), HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.ContentType to listOf("application/problem+json"), HttpHeaders.RetryAfter to listOf("540")))
        }
        val f = SecondStepFlow(scope, h.api)
        f.load(); f.settled()
        f.setPassword("pw"); f.start(); f.settled()
        assertEquals(AccountProblem.TOO_MANY, f.error.value?.account?.problem)
        assertEquals(9, f.error.value?.account?.minutes)
    }

    // ---- Key x openApp

    @Test
    fun `the key opens its link in another app and says nothing when an app took it`() = run { scope ->
        val s = Server(off)
        val opened = mutableListOf<String>()
        val (f, h) = scope.flow(s, opened, took = true)
        f.toKey(h, s)
        f.openApp()
        assertEquals(listOf(uri), opened)
        assertFalse(f.noApp.value)
    }

    @Test
    fun `when no app takes the link noApp is shown and a new try clears it`() = run { scope ->
        val s = Server(off)
        val opened = mutableListOf<String>()
        val (f, h) = scope.flow(s, opened, took = false)
        f.toKey(h, s)
        f.openApp()
        assertTrue(f.noApp.value)
        f.openApp()
        assertEquals(2, opened.size)
    }

    @Test
    fun `openApp outside the key step opens nothing`() = run { scope ->
        val opened = mutableListOf<String>()
        val (f, _) = scope.flow(Server(off), opened)
        f.load(); f.settled()
        f.openApp()
        assertTrue(opened.isEmpty())
    }

    // ---- Key x confirm

    @Test
    fun `confirm with an empty code says empty and sends nothing`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.toKey(h, s)
        val before = h.sent.size
        f.confirm(); f.settled()
        assertEquals(SecondProblem.EMPTY, f.error.value?.problem)
        assertEquals(before, h.sent.size)
    }

    @Test
    fun `confirm sends the code without spaces and shows the ten codes`() = run { scope ->
        val s = Server(off)
        val changes = mutableListOf<Int>()
        val (f, h) = scope.flow(s, changes = changes)
        f.toKey(h, s)
        s.reply["confirm"] = HttpStatusCode.OK to codesBody
        f.setCode("050 471"); f.confirm(); f.settled()
        assertEquals("""{"code":"050471"}""", h.bodies.last())
        val shown = assertIs<SecondPhase.Codes>(f.phase.value)
        assertEquals(codes, shown.codes)
        assertTrue(f.holding.value)
        assertEquals("", f.code.value)
        assertEquals(1, changes.size)
    }

    @Test
    fun `a wrong code stays on the key empties the field and moves the focus again`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.toKey(h, s)
        s.reply["confirm"] = HttpStatusCode.Unauthorized to refusal(HttpStatusCode.Unauthorized, "SECOND_FACTOR_INVALID")
        val focus = f.focusKey.value
        f.setCode("000000"); f.confirm(); f.settled()
        assertIs<SecondPhase.Key>(f.phase.value)
        assertEquals(SecondProblem.WRONG, f.error.value?.problem)
        assertEquals("", f.code.value)
        assertEquals(focus + 1, f.focusKey.value)
        assertFalse(f.holding.value)
    }

    @Test
    fun `a key that waited too long goes back to off with the expired line and no key`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.toKey(h, s)
        s.reply["confirm"] = HttpStatusCode.Conflict to refusal(HttpStatusCode.Conflict, "SECOND_FACTOR_NOT_STARTED")
        f.setCode("123456"); f.confirm(); f.settled()
        assertEquals(SecondPhase.Off, f.phase.value)
        assertEquals(SecondProblem.EXPIRED, f.error.value?.problem)
    }

    @Test
    fun `confirm answered second factor on reads the state again`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.toKey(h, s)
        s.reply["confirm"] = HttpStatusCode.Conflict to refusal(HttpStatusCode.Conflict, "SECOND_FACTOR_ON")
        s.state = on
        f.setCode("123456"); f.confirm(); f.settled()
        assertIs<SecondPhase.On>(f.phase.value)
    }

    @Test
    fun `an answer without codes is no answer to show and the state is read instead`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.toKey(h, s)
        s.reply["confirm"] = HttpStatusCode.OK to """{"recoveryCodes":[]}"""
        s.state = on
        f.setCode("123456"); f.confirm(); f.settled()
        assertIs<SecondPhase.On>(f.phase.value)
        assertFalse(f.holding.value)
    }

    @Test
    fun `a second tap on turn on while it runs sends one request`() = run { scope ->
        val gate = CompletableDeferred<Unit>()
        val s = Server(off, mutableMapOf("setup" to (HttpStatusCode.OK to setup), "confirm" to (HttpStatusCode.OK to codesBody)))
        val h = OwnDataHarness(scope) { req -> if (req.url.encodedPath.endsWith("confirm")) gate.await(); answer(s, req) }
        val f = SecondStepFlow(scope, h.api)
        f.load(); f.settled()
        f.setPassword("pw"); f.start(); f.settled()
        f.setCode("123456"); f.confirm(); f.confirm()
        gate.complete(Unit)
        f.settled()
        assertEquals(1, h.sent.count { it.endsWith("/confirm") })
    }

    // ---- Codes x done and leave

    @Test
    fun `done drops the codes reads the state and shows on`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.toKey(h, s)
        s.reply["confirm"] = HttpStatusCode.OK to codesBody
        f.setCode("123456"); f.confirm(); f.settled()
        s.state = on
        f.codesDone(); f.settled()
        assertIs<SecondPhase.On>(f.phase.value)
        assertFalse(f.holding.value)
    }

    @Test
    fun `done outside the codes does nothing`() = run { scope ->
        val s = Server(on)
        val (f, h) = scope.flow(s)
        f.load(); f.settled()
        f.codesDone(); f.settled()
        assertEquals(1, h.sent.size)
    }

    // ---- On x asks

    private suspend fun SecondStepFlow.toOn(s: Server) {
        s.state = on
        load(); settled()
        assertIs<SecondPhase.On>(phase.value)
    }

    @Test
    fun `opening an ask clears what was typed and cancelling clears it again`() = run { scope ->
        val s = Server(on)
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.NEW_CODES)
        assertEquals(SecondAsk.NEW_CODES, f.ask.value)
        f.setPassword("pw"); f.setCode("123456")
        f.cancelAsk()
        assertNull(f.ask.value)
        assertEquals("", f.password.value)
        assertEquals("", f.askCode.code.value)
        assertFalse(f.askCode.asked.value, "the code field closes with the ask")
    }

    @Test
    fun `an ask can only be opened from on`() = run { scope ->
        val s = Server(off)
        val (f, _) = scope.flow(s)
        f.load(); f.settled()
        f.openAsk(SecondAsk.TURN_OFF)
        assertNull(f.ask.value)
    }

    @Test
    fun `new codes need a password and a code and send both`() = run { scope ->
        val s = Server(on, mutableMapOf("recovery-codes" to (HttpStatusCode.OK to codesBody)))
        val (f, h) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.NEW_CODES)
        f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals(listOf("GET /api/auth/second-factor"), h.sent, "no password: nothing sent")
        f.setPassword("pw"); f.setCode(""); f.submitAsk(); f.settled()
        assertEquals(CodeProblem.EMPTY, f.askCode.problem.value)
        assertEquals(1, h.sent.size, "an empty code sends nothing")
        f.setCode("123 456"); f.submitAsk(); f.settled()
        assertEquals("""{"password":"pw","code":"123456"}""", h.bodies.last())
        assertEquals(codes, assertIs<SecondPhase.Codes>(f.phase.value).codes)
        assertTrue(f.holding.value)
        assertNull(f.ask.value)
        assertEquals("", f.password.value)
        assertEquals("", f.askCode.code.value)
    }

    @Test
    fun `new codes with a wrong code say wrong and keep the ask`() = run { scope ->
        val s = Server(on, mutableMapOf("recovery-codes" to (HttpStatusCode.Unauthorized to refusal(HttpStatusCode.Unauthorized, "SECOND_FACTOR_INVALID"))))
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.NEW_CODES)
        f.setPassword("pw"); f.setCode("000000"); f.submitAsk(); f.settled()
        assertEquals(CodeProblem.WRONG, f.askCode.problem.value)
        assertNull(f.error.value, "the line is the field's own")
        assertEquals(SecondAsk.NEW_CODES, f.ask.value)
        assertTrue(f.askCode.asked.value)
        assertIs<SecondPhase.On>(f.phase.value)
        assertEquals("", f.password.value)
    }

    @Test
    fun `new codes with a wrong password say the password is wrong`() = run { scope ->
        val s = Server(on, mutableMapOf("recovery-codes" to (HttpStatusCode.Unauthorized to refusal(HttpStatusCode.Unauthorized, "INVALID_CREDENTIALS"))))
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.NEW_CODES)
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals(AccountProblem.WRONG_PASSWORD, f.error.value?.account?.problem)
    }

    @Test
    fun `new codes answered second factor off reads the state and shows off`() = run { scope ->
        val s = Server(on, mutableMapOf("recovery-codes" to (HttpStatusCode.Conflict to refusal(HttpStatusCode.Conflict, "SECOND_FACTOR_OFF"))))
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.NEW_CODES)
        s.state = off
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals(SecondPhase.Off, f.phase.value)
        assertNull(f.ask.value)
    }

    @Test
    fun `turn off sends the password and the code and shows off and tells the account row`() = run { scope ->
        val s = Server(on, mutableMapOf("off" to (HttpStatusCode.NoContent to "")))
        val changes = mutableListOf<Int>()
        val (f, h) = scope.flow(s, changes = changes)
        f.toOn(s)
        f.openAsk(SecondAsk.TURN_OFF)
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals("POST /api/auth/second-factor/off", h.sent.last())
        assertEquals("""{"password":"pw","code":"123456"}""", h.bodies.last())
        assertEquals(SecondPhase.Off, f.phase.value)
        assertNull(f.ask.value)
        assertEquals(1, changes.size)
    }

    @Test
    fun `turn off answered second factor off reads the state again`() = run { scope ->
        val s = Server(on, mutableMapOf("off" to (HttpStatusCode.Conflict to refusal(HttpStatusCode.Conflict, "SECOND_FACTOR_OFF"))))
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.TURN_OFF)
        s.state = off
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals(SecondPhase.Off, f.phase.value)
    }

    @Test
    fun `a demo server refuses turn off with its own line and keeps on`() = run { scope ->
        val s = Server(on, mutableMapOf("off" to (HttpStatusCode.Forbidden to refusal(HttpStatusCode.Forbidden, "DEMO_READ_ONLY"))))
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.TURN_OFF)
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals(AccountProblem.DEMO, f.error.value?.account?.problem)
        assertIs<SecondPhase.On>(f.phase.value)
    }

    @Test
    fun `an edit clears the line`() = run { scope ->
        val s = Server(on, mutableMapOf("off" to (HttpStatusCode.Unauthorized to refusal(HttpStatusCode.Unauthorized, "SECOND_FACTOR_INVALID"))))
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.TURN_OFF)
        f.setPassword("pw"); f.setCode("1"); f.submitAsk(); f.settled()
        assertEquals(CodeProblem.WRONG, f.askCode.problem.value)
        f.setCode("2")
        assertNull(f.askCode.problem.value)
    }

    // ---- leave, late answers and secrets

    @Test
    fun `an answer that lands after leave changes nothing and nothing stays typed`() = run { scope ->
        val gate = CompletableDeferred<Unit>()
        val s = Server(off, mutableMapOf("setup" to (HttpStatusCode.OK to setup)))
        val h = OwnDataHarness(scope) { req -> if (req.method == HttpMethod.Post) gate.await(); answer(s, req) }
        val f = SecondStepFlow(scope, h.api)
        f.load(); f.settled()
        f.setPassword("pw"); f.start()
        f.leave()
        gate.complete(Unit)
        f.settled()
        assertEquals(SecondPhase.Loading, f.phase.value)
        assertEquals("", f.password.value)
        assertFalse(f.phase.value is SecondPhase.Key, "the key of a page that was left is never shown")
    }

    @Test
    fun `leaving with the codes on screen drops them and releases the hold`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.toKey(h, s)
        s.reply["confirm"] = HttpStatusCode.OK to codesBody
        f.setCode("123456"); f.confirm(); f.settled()
        assertTrue(f.holding.value)
        f.leave()
        assertFalse(f.holding.value)
        assertEquals(SecondPhase.Loading, f.phase.value)
    }

    @Test
    fun `the hold form is dirty exactly while the codes are held`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        val hold = HoldForm(f.holding)
        assertFalse(hold.dirty.value)
        f.toKey(h, s)
        assertFalse(hold.dirty.value)
        s.reply["confirm"] = HttpStatusCode.OK to codesBody
        f.setCode("123456"); f.confirm(); f.settled()
        assertTrue(hold.dirty.value)
        assertFalse(hold.canSave.value)
        f.codesDone(); f.settled()
        assertFalse(hold.dirty.value)
    }

    // ---- review musts of #47: recovery codes in the asks, leaving while a call runs, the link

    private val pasted = "7K2M-9XQ4-T0VB-3HNP"

    @Test
    fun `new codes take a pasted recovery code as sixteen characters`() = run { scope ->
        val s = Server(on, mutableMapOf("recovery-codes" to (HttpStatusCode.OK to codesBody)))
        val (f, h) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.NEW_CODES)
        f.askCode.toggleRecovery()
        f.setPassword("pw"); f.setCode(pasted); f.submitAsk(); f.settled()
        assertEquals("""{"password":"pw","code":"7K2M9XQ4T0VB3HNP"}""", h.bodies.last())
    }

    @Test
    fun `turn off takes a pasted recovery code as sixteen characters`() = run { scope ->
        val s = Server(on, mutableMapOf("off" to (HttpStatusCode.NoContent to "")))
        val (f, h) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.TURN_OFF)
        f.askCode.toggleRecovery()
        f.setPassword("pw"); f.setCode(pasted); f.submitAsk(); f.settled()
        assertEquals("""{"password":"pw","code":"7K2M9XQ4T0VB3HNP"}""", h.bodies.last())
        assertEquals(SecondPhase.Off, f.phase.value)
    }

    @Test
    fun `new codes with the server key missing say so and open the recovery field`() = run { scope ->
        val s = Server(on, mutableMapOf("recovery-codes" to (HttpStatusCode.ServiceUnavailable to refusal(HttpStatusCode.ServiceUnavailable, "SECRETS_KEY_MISSING"))))
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.NEW_CODES)
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals(CodeProblem.KEY_MISSING, f.askCode.problem.value)
        assertTrue(f.askCode.recovery.value)
        assertNull(f.error.value)
        assertIs<SecondPhase.On>(f.phase.value, "no re-read for a refusal")
    }

    @Test
    fun `turn off with the server key missing says so and opens the recovery field`() = run { scope ->
        val s = Server(on, mutableMapOf("off" to (HttpStatusCode.ServiceUnavailable to refusal(HttpStatusCode.ServiceUnavailable, "SECRETS_KEY_MISSING"))))
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.TURN_OFF)
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals(CodeProblem.KEY_MISSING, f.askCode.problem.value)
        assertTrue(f.askCode.recovery.value)
        assertEquals(SecondAsk.TURN_OFF, f.ask.value)
    }

    @Test
    fun `a wrong recovery code stays a recovery code with its own problem`() = run { scope ->
        val s = Server(on, mutableMapOf("off" to (HttpStatusCode.Unauthorized to refusal(HttpStatusCode.Unauthorized, "SECOND_FACTOR_INVALID"))))
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.TURN_OFF)
        f.askCode.toggleRecovery()
        f.setPassword("pw"); f.setCode(pasted); f.submitAsk(); f.settled()
        assertEquals(CodeProblem.WRONG, f.askCode.problem.value)
        assertTrue(f.askCode.recovery.value, "still on the recovery code, so the page says wrongRecovery")
    }

    @Test
    fun `while confirm runs leaving is blocked and the hold says saving`() = run { scope ->
        val gate = CompletableDeferred<Unit>()
        val s = Server(off, mutableMapOf("setup" to (HttpStatusCode.OK to setup), "confirm" to (HttpStatusCode.OK to codesBody)))
        val h = OwnDataHarness(scope) { req -> if (req.url.encodedPath.endsWith("/confirm")) gate.await(); answer(s, req) }
        val f = SecondStepFlow(scope, h.api)
        val hold = HoldForm(f.held, f.blocking)
        f.load(); f.settled()
        f.setPassword("pw"); f.start(); f.settled()
        assertFalse(f.blocking.value, "start lets people leave")
        assertFalse(hold.dirty.value)
        f.setCode("123456"); f.confirm()
        assertTrue(f.blocking.value)
        assertTrue(f.held.value)
        assertTrue(hold.dirty.value)
        assertTrue(hold.saving.value)
        assertFalse(f.holding.value, "no question: the codes are not on screen")
        gate.complete(Unit); f.settled()
        assertFalse(f.blocking.value)
        assertTrue(hold.dirty.value, "the codes are up now: still held")
        assertFalse(hold.saving.value)
    }

    @Test
    fun `while new codes runs leaving is blocked but turn off lets people leave`() = run { scope ->
        val gate = CompletableDeferred<Unit>()
        val s = Server(on, mutableMapOf("recovery-codes" to (HttpStatusCode.OK to codesBody), "off" to (HttpStatusCode.NoContent to "")))
        val h = OwnDataHarness(scope) { req -> if (req.method == HttpMethod.Post) gate.await(); answer(s, req) }
        val f = SecondStepFlow(scope, h.api)
        s.state = on; f.load(); f.settled()
        f.openAsk(SecondAsk.TURN_OFF)
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk()
        assertFalse(f.blocking.value, "turn off keeps letting people leave")
        gate.complete(Unit); f.settled()
        assertEquals(SecondPhase.Off, f.phase.value)
        val gate2 = CompletableDeferred<Unit>()
        val s2 = Server(on, mutableMapOf("recovery-codes" to (HttpStatusCode.OK to codesBody)))
        val h2 = OwnDataHarness(scope) { req -> if (req.method == HttpMethod.Post) gate2.await(); answer(s2, req) }
        val g = SecondStepFlow(scope, h2.api)
        g.load(); g.settled()
        g.openAsk(SecondAsk.NEW_CODES)
        g.setPassword("pw"); g.setCode("123456"); g.submitAsk()
        assertTrue(g.blocking.value)
        gate2.complete(Unit); g.settled()
        assertFalse(g.blocking.value)
    }

    @Test
    fun `a failed confirm reads the state again and tells the account row`() = run { scope ->
        val s = Server(off)
        val changes = mutableListOf<Int>()
        val (f, h) = scope.flow(s, changes = changes)
        f.toKey(h, s)
        s.reply["confirm"] = HttpStatusCode.InternalServerError to refusal(HttpStatusCode.InternalServerError, "INTERNAL")
        s.state = on
        val before = h.sent.count { it == "GET /api/auth/second-factor" }
        f.setCode("123456"); f.confirm(); f.settled()
        assertEquals(before + 1, h.sent.count { it == "GET /api/auth/second-factor" })
        assertIs<SecondPhase.On>(f.phase.value, "the step is on: the page says so instead of a key that is dead")
        assertEquals(1, changes.size)
        assertFalse(f.blocking.value)
    }

    @Test
    fun `a refused confirm is not a lost answer and reads nothing`() = run { scope ->
        val s = Server(off)
        val changes = mutableListOf<Int>()
        val (f, h) = scope.flow(s, changes = changes)
        f.toKey(h, s)
        s.reply["confirm"] = HttpStatusCode.Unauthorized to refusal(HttpStatusCode.Unauthorized, "SECOND_FACTOR_INVALID")
        val before = h.sent.count { it == "GET /api/auth/second-factor" }
        f.setCode("123456"); f.confirm(); f.settled()
        assertEquals(before, h.sent.count { it == "GET /api/auth/second-factor" })
        assertTrue(changes.isEmpty())
        assertIs<SecondPhase.Key>(f.phase.value)
    }

    @Test
    fun `a failed new codes reads the codes left again and tells the account row`() = run { scope ->
        val s = Server(on, mutableMapOf("recovery-codes" to (HttpStatusCode.InternalServerError to refusal(HttpStatusCode.InternalServerError, "INTERNAL"))))
        val changes = mutableListOf<Int>()
        val (f, _) = scope.flow(s, changes = changes)
        f.toOn(s)
        s.state = onFew
        f.openAsk(SecondAsk.NEW_CODES)
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals(2, assertIs<SecondPhase.On>(f.phase.value).left, "the old codes may be gone: the count is read again")
        assertEquals(1, changes.size)
        assertEquals(SecondAsk.NEW_CODES, f.ask.value, "the ask stays with its line")
    }

    // ---- codes never seen (ADR 0049 section 3.6, `second.codesUnseen`)

    private val empty = """{"recoveryCodes":[]}"""

    @Test
    fun `a lost confirm leaves the page on with the unseen line`() = run { scope ->
        listOf(
            HttpStatusCode.InternalServerError to refusal(HttpStatusCode.InternalServerError, "INTERNAL"),
            HttpStatusCode.OK to "not json at all",
            HttpStatusCode.OK to empty,
            HttpStatusCode.Conflict to refusal(HttpStatusCode.Conflict, "SECOND_FACTOR_ON"),
        ).forEach { reply ->
            val s = Server(off)
            val (f, h) = scope.flow(s)
            f.toKey(h, s)
            s.reply["confirm"] = reply
            s.state = on
            f.setCode("123456"); f.confirm(); f.settled()
            assertIs<SecondPhase.On>(f.phase.value, reply.second)
            assertTrue(f.codesUnseen.value, "the codes were made and never seen: ${reply.second}")
            f.leave()
            assertFalse(f.codesUnseen.value, "leaving the page ends it")
        }
    }

    @Test
    fun `a confirm whose reread fails too still says the codes may be unseen once the state is read`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.toKey(h, s)
        s.reply["confirm"] = HttpStatusCode.InternalServerError to refusal(HttpStatusCode.InternalServerError, "INTERNAL")
        s.state = refusal(HttpStatusCode.InternalServerError, "INTERNAL")
        f.setCode("123456"); f.confirm(); f.settled()
        assertIs<SecondPhase.Key>(f.phase.value)
        s.reply["confirm"] = HttpStatusCode.Conflict to refusal(HttpStatusCode.Conflict, "SECOND_FACTOR_ON")
        s.state = on
        f.setCode("123456"); f.confirm(); f.settled()
        assertIs<SecondPhase.On>(f.phase.value)
        assertTrue(f.codesUnseen.value)
    }

    @Test
    fun `lost new codes say the codes are unseen also after the form is closed`() = run { scope ->
        listOf(
            HttpStatusCode.InternalServerError to refusal(HttpStatusCode.InternalServerError, "INTERNAL"),
            HttpStatusCode.OK to empty,
        ).forEach { reply ->
            val s = Server(on, mutableMapOf("recovery-codes" to reply))
            val (f, _) = scope.flow(s)
            f.toOn(s)
            f.openAsk(SecondAsk.NEW_CODES)
            f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
            assertTrue(f.codesUnseen.value, reply.second)
            f.cancelAsk()
            assertTrue(f.codesUnseen.value, "Annuleren does not make the old codes work again")
            assertIs<SecondPhase.On>(f.phase.value)
        }
    }

    @Test
    fun `a refusal or a normal read makes no unseen line`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.toKey(h, s)
        listOf(HttpStatusCode.Unauthorized to "SECOND_FACTOR_INVALID", HttpStatusCode.TooManyRequests to "RATE_LIMITED").forEach { (status, code) ->
            s.reply["confirm"] = status to refusal(status, code)
            f.setCode("123456"); f.confirm(); f.settled()
            assertFalse(f.codesUnseen.value, code)
            assertIs<SecondPhase.Key>(f.phase.value)
        }
        val t = Server(on, mutableMapOf("recovery-codes" to (HttpStatusCode.TooManyRequests to refusal(HttpStatusCode.TooManyRequests, "RATE_LIMITED"))))
        val (g, _) = scope.flow(t)
        g.toOn(t)
        assertFalse(g.codesUnseen.value, "a normal load of on")
        g.openAsk(SecondAsk.NEW_CODES)
        g.setPassword("pw"); g.setCode("123456"); g.submitAsk(); g.settled()
        assertFalse(g.codesUnseen.value, "a refusal of new codes")
    }

    @Test
    fun `new codes shown or the step turned off end the unseen line`() = run { scope ->
        val s = Server(on, mutableMapOf("recovery-codes" to (HttpStatusCode.InternalServerError to refusal(HttpStatusCode.InternalServerError, "INTERNAL")), "off" to (HttpStatusCode.NoContent to "")))
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.NEW_CODES)
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertTrue(f.codesUnseen.value)
        s.reply["recovery-codes"] = HttpStatusCode.OK to codesBody
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertIs<SecondPhase.Codes>(f.phase.value)
        assertFalse(f.codesUnseen.value, "the new codes are shown")
        f.codesDone(); f.settled()
        assertFalse(f.codesUnseen.value, "and after Ik heb ze bewaard")
        s.reply["recovery-codes"] = HttpStatusCode.InternalServerError to refusal(HttpStatusCode.InternalServerError, "INTERNAL")
        f.openAsk(SecondAsk.NEW_CODES)
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertTrue(f.codesUnseen.value)
        f.cancelAsk(); f.openAsk(SecondAsk.TURN_OFF)
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals(SecondPhase.Off, f.phase.value)
        assertFalse(f.codesUnseen.value, "off ends it")
    }

    @Test
    fun `leaving while turn off runs tells the account row and leaving idle does not`() = run { scope ->
        val gate = CompletableDeferred<Unit>()
        val s = Server(on, mutableMapOf("off" to (HttpStatusCode.NoContent to "")))
        val changes = mutableListOf<Int>()
        val h = OwnDataHarness(scope) { req -> if (req.url.encodedPath.endsWith("/off")) gate.await(); answer(s, req) }
        val f = SecondStepFlow(scope, h.api, changed = { changes += 1 })
        f.load(); f.settled()
        f.leave()
        assertTrue(changes.isEmpty(), "nothing was running")
        val g = SecondStepFlow(scope, h.api, changed = { changes += 1 })
        g.load(); g.settled()
        g.openAsk(SecondAsk.TURN_OFF)
        g.setPassword("pw"); g.setCode("123456"); g.submitAsk()
        assertFalse(g.blocking.value, "turn off lets people leave")
        g.leave()
        assertEquals(1, changes.size, "the server may have done it")
        gate.complete(Unit); g.settled()
        assertEquals(1, changes.size)
    }

    @Test
    fun `an unclear turn off answer tells the account row and a refusal does not`() = run { scope ->
        val s = Server(on, mutableMapOf("off" to (HttpStatusCode.InternalServerError to refusal(HttpStatusCode.InternalServerError, "INTERNAL"))))
        val changes = mutableListOf<Int>()
        val (f, _) = scope.flow(s, changes = changes)
        f.toOn(s)
        f.openAsk(SecondAsk.TURN_OFF)
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals(1, changes.size)
        s.reply["off"] = HttpStatusCode.Unauthorized to refusal(HttpStatusCode.Unauthorized, "INVALID_CREDENTIALS")
        f.setPassword("pw"); f.setCode("123456"); f.submitAsk(); f.settled()
        assertEquals(1, changes.size, "a refusal changed nothing")
    }

    @Test
    fun `opening an ask moves no focus into the code field`() = run { scope ->
        val s = Server(on)
        val (f, _) = scope.flow(s)
        f.toOn(s)
        f.openAsk(SecondAsk.NEW_CODES)
        assertEquals(0, f.askCode.focus.value)
        f.cancelAsk(); f.openAsk(SecondAsk.TURN_OFF)
        assertEquals(0, f.askCode.focus.value, "also the second time")
        f.setPassword("pw"); f.submitAsk()
        assertTrue(f.askCode.focus.value > 0, "an empty code takes the focus")
    }

    @Test
    fun `leaving while confirm runs tells the account row once`() = run { scope ->
        val gate = CompletableDeferred<Unit>()
        val s = Server(off, mutableMapOf("setup" to (HttpStatusCode.OK to setup), "confirm" to (HttpStatusCode.OK to codesBody)))
        val changes = mutableListOf<Int>()
        val h = OwnDataHarness(scope) { req -> if (req.url.encodedPath.endsWith("/confirm")) gate.await(); answer(s, req) }
        val f = SecondStepFlow(scope, h.api, changed = { changes += 1 })
        f.load(); f.settled()
        f.setPassword("pw"); f.start(); f.settled()
        f.leave()
        assertTrue(changes.isEmpty(), "start is not a call whose answer is lost")
        val g = SecondStepFlow(scope, h.api, changed = { changes += 1 })
        g.load(); g.settled()
        g.setPassword("pw"); g.start(); g.settled()
        g.setCode("123456"); g.confirm()
        g.leave()
        gate.complete(Unit); g.settled()
        assertEquals(1, changes.size)
        assertFalse(g.blocking.value)
    }

    @Test
    fun `a link that is not otpauth is never handed to the system`() = run { scope ->
        val s = Server(off, mutableMapOf("setup" to (HttpStatusCode.OK to setup.replace(uri, "https://evil.example/x?secret=$secret"))))
        val opened = mutableListOf<String>()
        val (f, _) = scope.flow(s, opened = opened)
        f.load(); f.settled()
        f.setPassword("pw"); f.start(); f.settled()
        f.openApp()
        assertTrue(opened.isEmpty())
        assertTrue(f.noApp.value, "the page says there is no app and the person types the key")
    }

    @Test
    fun `the key and the codes are in no string of the flow and no store`() = run { scope ->
        val s = Server(off)
        val (f, h) = scope.flow(s)
        f.toKey(h, s)
        val keyPhase = f.phase.value
        s.reply["confirm"] = HttpStatusCode.OK to codesBody
        f.setCode("123456"); f.confirm(); f.settled()
        val shown = listOf(keyPhase.toString(), f.phase.value.toString(), ApiJson.decodeFromString<SecondFactorSetup>(setup).toString(), ApiJson.decodeFromString<RecoveryCodes>(codesBody).toString())
        shown.forEach { text ->
            assertFalse(text.contains(secret), text)
            codes.forEach { assertFalse(text.contains(it), text) }
        }
        val typed = listOf(f.password.value, f.code.value, f.error.value.toString(), f.ask.value.toString())
        typed.forEach { assertFalse(it.contains(secret)) }
        assertEquals("tok", h.tokens.get(), "the flow wrote nothing into the token store")
        f.leave()
    }
}
