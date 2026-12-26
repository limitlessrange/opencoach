package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.DeviceSession
import dev.opencoach.mobile.api.DeviceSessions
import dev.opencoach.mobile.api.SessionClient
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.DevicesFlow
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.text.DevicesText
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0049 section 3.2 and 3.6 (#47) "Apparaten": the sessions fixture, the sentences and the page's flow cell by cell. */
@OptIn(ExperimentalCoroutinesApi::class)
class DevicesTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val problem = headersOf(HttpHeaders.ContentType, "application/problem+json")
    private val several = Json.parseToJsonElement(Fixtures.sessions).jsonObject.getValue("several").toString()
    private val onlyThis = Json.parseToJsonElement(Fixtures.sessions).jsonObject.getValue("onlyThis").toString()
    private val list: List<DeviceSession> = ApiJson.decodeFromString<DeviceSessions>(several).sessions
    private val today = "2026-12-22"
    private val utc: (Long) -> Int = { 0 }

    private fun run(block: suspend (CoroutineScope) -> Unit) = runTest { block(CoroutineScope(UnconfinedTestDispatcher(testScheduler))) }

    private fun problemOf(status: HttpStatusCode, code: String) = "{\"status\":${status.value},\"code\":\"$code\"}"

    private fun MockRequestHandleScope.refuse(status: HttpStatusCode, code: String?): HttpResponseData =
        respond(if (code == null) "" else problemOf(status, code), status, problem)

    // ---- the fixture and the sentences

    @Test
    fun `the several fixture decodes in the server order with its labels and clients`() {
        assertEquals(listOf(41L, 38L, 40L, 12L), list.map { it.id })
        assertEquals(listOf(true, false, false, false), list.map { it.current })
        assertEquals(listOf("Safari · Mac", "iPhone", "Chrome · Windows", null), list.map { it.label })
        assertEquals(listOf(SessionClient.WEB, SessionClient.APP, SessionClient.WEB, SessionClient.WEB), list.map { it.client })
    }

    @Test
    fun `a client the app does not know decodes to UNKNOWN and is named like an app`() {
        val s = ApiJson.decodeFromString<DeviceSessions>("""{"sessions":[{"id":3,"client":"WATCH","label":null,"createdAt":"2026-12-20T08:00:00Z","lastUsedAt":"2026-12-22T19:05:00Z","current":false}]}""").sessions.single()
        assertEquals(SessionClient.UNKNOWN, s.client)
        assertEquals("App", DevicesText.deviceName(s, Lang.NL))
    }

    @Test
    fun `a device is named by its label else by the word of its client`() {
        assertEquals("Safari · Mac", DevicesText.deviceName(list[0], Lang.NL))
        assertEquals("Browser", DevicesText.deviceName(list[3], Lang.NL))
        val app = ApiJson.decodeFromString<DeviceSessions>(onlyThis).sessions.single()
        assertEquals("App", DevicesText.deviceName(app, Lang.EN))
    }

    @Test
    fun `this device carries its words behind the name and no other does`() {
        assertEquals("Safari · Mac (dit apparaat)", DevicesText.title(list[0], Lang.NL))
        assertEquals("Safari · Mac (this device)", DevicesText.title(list[0], Lang.EN))
        assertEquals("iPhone", DevicesText.title(list[1], Lang.NL))
    }

    @Test
    fun `last used says today and yesterday in words and else the date and never a clock time`() {
        assertEquals("vandaag", DevicesText.whenText("2026-12-22T19:05:00Z", today, Lang.NL, utc))
        assertEquals("gisteren", DevicesText.whenText("2026-12-21T20:10:00Z", today, Lang.NL, utc))
        assertEquals("3 december 2026", DevicesText.whenText("2026-12-03T07:00:00Z", today, Lang.NL, utc))
        assertEquals("today", DevicesText.whenText("2026-12-22T01:00:00Z", today, Lang.EN, utc))
        assertEquals("yesterday", DevicesText.whenText("2026-12-21T23:59:00Z", today, Lang.EN, utc))
    }

    @Test
    fun `the day of an instant is the day on this device and not the day in UTC`() {
        // 23:30 UTC with the device two hours ahead is 01:30 the next day.
        assertEquals("2026-12-23", DevicesText.localDay("2026-12-22T23:30:00Z") { 2 * 3600 })
        assertEquals("2026-12-22", DevicesText.localDay("2026-12-22T23:30:00Z") { 0 })
    }

    @Test
    fun `the lines of a row read from the fixture`() {
        assertEquals("Laatst gebruikt: vandaag", DevicesText.seenLine(list[0], today, Lang.NL, utc))
        assertEquals("Ingelogd sinds 20 december 2026", DevicesText.sinceLine(list[0], Lang.NL, utc))
        assertEquals("Logged in since 2 November 2026", DevicesText.sinceLine(list[1], Lang.EN, utc))
        assertEquals("iPhone wordt uitgelogd.", DevicesText.endConfirm(list[1], Lang.NL))
        assertEquals("Browser wordt uitgelogd.", DevicesText.endConfirm(list[3], Lang.NL))
    }

    @Test
    fun `the end-all button stands only when there is another device`() {
        assertTrue(DevicesText.hasOthers(list))
        assertFalse(DevicesText.hasOthers(ApiJson.decodeFromString<DeviceSessions>(onlyThis).sessions))
    }

    @Test
    fun `a question may only be asked about another device that is in the list`() {
        assertTrue(DevicesText.mayEnd(list, 38))
        assertFalse(DevicesText.mayEnd(list, 41), "this device")
        assertFalse(DevicesText.mayEnd(list, 99), "a device that is gone")
    }

    @Test
    fun `this device carries dit apparaat as its own part and the others carry none`() {
        val this41 = list.first { it.id == 41L }
        val other = list.first { it.id == 38L }
        assertEquals(DevicesText.deviceName(this41, Lang.NL) to "(dit apparaat)", DevicesText.titleParts(this41, Lang.NL))
        assertEquals(DevicesText.deviceName(this41, Lang.EN) to "(this device)", DevicesText.titleParts(this41, Lang.EN))
        assertEquals(DevicesText.deviceName(other, Lang.NL) to null, DevicesText.titleParts(other, Lang.NL))
        val (name, suffix) = DevicesText.titleParts(this41, Lang.NL)
        assertEquals(DevicesText.title(this41, Lang.NL), "$name $suffix")
    }

    @Test
    fun `the list splits after the row of the question and an unknown or no question keeps it whole`() {
        val (head, tail) = DevicesText.splitForQuestion(list, 38)
        assertEquals(listOf(41L, 38L), head.map { it.id })
        assertEquals(listOf(40L, 12L), tail.map { it.id })
        val (last, none) = DevicesText.splitForQuestion(list, 12)
        assertEquals(listOf(41L, 38L, 40L, 12L), last.map { it.id })
        assertTrue(none.isEmpty())
        for (asked in listOf(null, 99L)) {
            val (all, rest) = DevicesText.splitForQuestion(list, asked)
            assertEquals(list, all)
            assertTrue(rest.isEmpty())
        }
    }

    @Test
    fun `end-all works only while nothing ends and its own question is closed`() {
        assertTrue(DevicesText.endAllEnabled(endingOthers = false, endingIds = emptySet(), ownQuestionOpen = false))
        assertFalse(DevicesText.endAllEnabled(endingOthers = true, endingIds = emptySet(), ownQuestionOpen = false))
        assertFalse(DevicesText.endAllEnabled(endingOthers = false, endingIds = setOf(38L), ownQuestionOpen = false))
        assertFalse(DevicesText.endAllEnabled(endingOthers = false, endingIds = emptySet(), ownQuestionOpen = true))
    }

    // ---- the flow

    private class Server(var sessions: String, var onDelete: (Long) -> Pair<HttpStatusCode, String?> = { HttpStatusCode.NoContent to null })

    /** What reached the server, in order (recorded when the request arrives, before any gate). */
    private val OwnDataHarness.sent: List<String> get() = requests.map { "${it.method.value} ${it.url.encodedPath}" }

    /** The mock engine answers on its own thread: wait (really) until every call of the flow is answered. */
    private suspend fun DevicesFlow.settled() = withContext(Dispatchers.Default) { withTimeout(10_000) { pending.first { it == 0 } } }

    private fun MockRequestHandleScope.answer(s: Server, req: HttpRequestData): HttpResponseData {
        val path = req.url.encodedPath
        return when {
            req.method == HttpMethod.Get && path == "/api/auth/sessions" -> respond(s.sessions, HttpStatusCode.OK, json)
            req.method == HttpMethod.Delete -> s.onDelete(path.substringAfterLast('/').toLong()).let { (st, code) -> if (code == null) respond("", st) else refuse(st, code) }
            req.method == HttpMethod.Post && path == "/api/auth/sessions/end-others" -> respond("", HttpStatusCode.NoContent)
            else -> refuse(HttpStatusCode.NotFound, "AUTH_DISABLED")
        }
    }

    @Test
    fun `the page reads the sessions and shows them in the server order`() = run { scope ->
        val s = Server(several)
        val h = OwnDataHarness(scope) { answer(s, it) }
        val f = DevicesFlow(scope, h.api)
        f.load()
        f.settled()
        val read = assertIs<LoadState.Data<List<DeviceSession>>>(f.list.value)
        assertEquals(listOf(41L, 38L, 40L, 12L), read.value.map { it.id })
    }

    @Test
    fun `ending a device sends its delete and then reads the list again`() = run { scope ->
        val s = Server(several)
        val h = OwnDataHarness(scope) { answer(s, it) }
        val f = DevicesFlow(scope, h.api)
        f.load()
        f.settled()
        s.sessions = """{"sessions":[${list.filter { it.id != 38L }.joinToString(",") { ApiJson.encodeToString(DeviceSession.serializer(), it) }}]}"""
        f.end(38)
        f.settled()
        assertEquals(listOf("GET /api/auth/sessions", "DELETE /api/auth/sessions/38", "GET /api/auth/sessions"), h.sent)
        assertEquals(listOf(41L, 40L, 12L), (f.list.value as LoadState.Data).value.map { it.id })
        assertTrue(f.ending.value.isEmpty())
        assertNull(f.line.value)
    }

    @Test
    fun `a 404 SESSION_NOT_FOUND counts as done and says nothing`() = run { scope ->
        val s = Server(several) { HttpStatusCode.NotFound to "SESSION_NOT_FOUND" }
        val h = OwnDataHarness(scope) { answer(s, it) }
        val f = DevicesFlow(scope, h.api)
        f.load()
        f.settled()
        f.end(40)
        f.settled()
        assertNull(f.line.value)
        assertEquals("GET /api/auth/sessions", h.sent.last(), "the list is read again")
        assertTrue(f.ending.value.isEmpty())
    }

    @Test
    fun `a 409 SESSION_IS_CURRENT says it failed and reads again`() = run { scope ->
        val s = Server(several) { HttpStatusCode.Conflict to "SESSION_IS_CURRENT" }
        val h = OwnDataHarness(scope) { answer(s, it) }
        val f = DevicesFlow(scope, h.api)
        f.load()
        f.settled()
        f.end(38)
        f.settled()
        assertEquals(AccountProblem.FAILED, f.line.value?.problem)
        assertEquals("GET /api/auth/sessions", h.sent.last())
    }

    @Test
    fun `this device is never ended from the page`() = run { scope ->
        val s = Server(several)
        val h = OwnDataHarness(scope) { answer(s, it) }
        val f = DevicesFlow(scope, h.api)
        f.load()
        f.settled()
        f.end(41)
        f.settled()
        assertEquals(listOf("GET /api/auth/sessions"), h.sent)
        assertTrue(f.ending.value.isEmpty())
    }

    @Test
    fun `while one device ends its row is busy and another can end too`() = run { scope ->
        val gate = CompletableDeferred<Unit>()
        val s = Server(several)
        val h = OwnDataHarness(scope) { req ->
            if (req.method == HttpMethod.Delete) gate.await()
            answer(s, req)
        }
        val f = DevicesFlow(scope, h.api)
        f.load()
        f.settled()
        f.end(38)
        f.end(38)
        f.end(40)
        assertEquals(setOf(38L, 40L), f.ending.value)
        gate.complete(Unit)
        f.settled()
        assertEquals(2, h.sent.count { it.startsWith("DELETE") }, "the second tap on the same device sent nothing")
        assertTrue(f.ending.value.isEmpty())
    }

    @Test
    fun `ending all others sends one post and a second tap while it runs does nothing`() = run { scope ->
        val gate = CompletableDeferred<Unit>()
        val s = Server(several)
        val h = OwnDataHarness(scope) { req ->
            if (req.method == HttpMethod.Post) gate.await()
            answer(s, req)
        }
        val f = DevicesFlow(scope, h.api)
        f.load()
        f.settled()
        f.endOthers()
        f.endOthers()
        assertTrue(f.endingOthers.value)
        gate.complete(Unit)
        f.settled()
        assertEquals(1, h.sent.count { it.startsWith("POST") })
        assertFalse(f.endingOthers.value)
        assertEquals("GET /api/auth/sessions", h.sent.last())
    }

    @Test
    fun `an answer that lands after the page was left changes nothing`() = run { scope ->
        val gate = CompletableDeferred<Unit>()
        val s = Server(several)
        val h = OwnDataHarness(scope) { req ->
            if (req.method == HttpMethod.Delete) gate.await()
            answer(s, req)
        }
        val f = DevicesFlow(scope, h.api)
        f.load()
        f.settled()
        val before = f.list.value
        f.end(38)
        f.leave()
        s.sessions = onlyThis
        gate.complete(Unit)
        f.settled()
        assertEquals(before, f.list.value, "no re-read after leaving")
        assertEquals(setOf(38L), f.ending.value, "no state written after leaving")
        assertEquals(1, h.sent.count { it.startsWith("GET") })
    }

    @Test
    fun `a failed first read is an error with a retry that reads again`() = run { scope ->
        var up = false
        val h = OwnDataHarness(scope) { req -> if (up) respond(several, HttpStatusCode.OK, json) else refuse(HttpStatusCode.NotFound, null).also { req.url } }
        val f = DevicesFlow(scope, h.api)
        f.load()
        f.settled()
        val e = assertIs<LoadState.Error>(f.list.value)
        assertEquals(404, e.error.status)
        assertNull(e.error.code, "a 404 without a code is an older server")
        up = true
        f.load()
        f.settled()
        assertIs<LoadState.Data<*>>(f.list.value)
    }

    @Test
    fun `a failed re-read keeps the list and says why`() = run { scope ->
        var fail = false
        val h = OwnDataHarness(scope) { req ->
            if (req.method == HttpMethod.Get && fail) refuse(HttpStatusCode.InternalServerError, null) else answer(Server(several), req)
        }
        val f = DevicesFlow(scope, h.api)
        f.load()
        f.settled()
        fail = true
        f.end(38)
        f.settled()
        assertIs<LoadState.Data<*>>(f.list.value)
        assertEquals(AccountProblem.FAILED, f.line.value?.problem)
    }
}
