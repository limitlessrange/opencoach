package dev.opencoach.mobile

import dev.opencoach.mobile.export.ExportFile
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.DeleteFlow
import dev.opencoach.mobile.state.ExportFlow
import dev.opencoach.mobile.state.ExportPhase
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.AccountProblem
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0049 section 1.4 (#45): the download and the delete as a page drives them; the password, the file and the session. */
@OptIn(ExperimentalCoroutinesApi::class)
class OwnDataFlowsTest {
    private val zipHeaders = headersOf(
        HttpHeaders.ContentType to listOf("application/zip"),
        HttpHeaders.ContentDisposition to listOf("attachment; filename=\"opencoach-2026-12-22.zip\""),
    )
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val problem = headersOf(HttpHeaders.ContentType, "application/problem+json")
    private val ticket = """{"ticket":"q0Zt3m9Yk1p7uVbX2sQeR5wLhN8cJdGfA4iToBzKx6E","expiresAt":"2026-12-22T19:31:00Z"}"""

    private fun zip(n: Int): ByteArray = ByteArray(n) { 1 } + ByteArray(22).also { it[0] = 0x50; it[1] = 0x4B; it[2] = 0x05; it[3] = 0x06 }

    private fun run(block: suspend (CoroutineScope) -> Unit) = runTest { block(CoroutineScope(UnconfinedTestDispatcher(testScheduler))) }

    private fun problemOf(status: HttpStatusCode, code: String) = "{\"status\":${status.value},\"code\":\"$code\"}"

    private fun MockRequestHandleScope.exportServer(req: HttpRequestData, body: ByteArray): HttpResponseData =
        if (req.method == HttpMethod.Post) respond(ticket, HttpStatusCode.OK, json) else respond(body, HttpStatusCode.OK, zipHeaders)

    private fun flowOf(h: OwnDataHarness, scope: CoroutineScope, file: ExportFile, lang: Lang = Lang.NL) = ExportFlow(scope, h.api, { lang }) { file }

    private suspend fun ExportFlow.settled() = phase.first { it !is ExportPhase.Fetching }

    // ---- the download

    @Test
    fun `a download ends ready with the whole file and the password gone`() = run { scope ->
        val body = zip(3000)
        val h = OwnDataHarness(scope) { exportServer(it, body) }
        val file = MemoryExportFile()
        val flow = flowOf(h, scope, file)
        flow.setPassword("a-long-password")
        flow.submit()
        val done = flow.settled()
        assertIs<ExportPhase.Ready>(done)
        assertEquals(file, done.file)
        assertContentEquals(body, file.bytes.toByteArray())
        assertTrue(file.closed)
        assertTrue(flow.ready.value)
        assertNull(flow.error.value)
        assertEquals("", flow.password.value)
    }

    @Test
    fun `the ticket request carries the language of the app`() = run { scope ->
        val h = OwnDataHarness(scope) { exportServer(it, zip(10)) }
        val nl = flowOf(h, scope, MemoryExportFile(), Lang.NL)
        nl.setPassword("a-long-password"); nl.submit(); nl.settled()
        val en = flowOf(h, scope, MemoryExportFile(), Lang.EN)
        en.setPassword("a-long-password"); en.submit(); en.settled()
        assertEquals("""{"password":"a-long-password","lang":"nl"}""", h.bodies[0])
        assertEquals("""{"password":"a-long-password","lang":"en"}""", h.bodies[2])
    }

    @Test
    fun `a wrong password says so and clears the field and leaves the session alone`() = run { scope ->
        val h = OwnDataHarness(scope) { respond(problemOf(HttpStatusCode.Unauthorized, "INVALID_CREDENTIALS"), HttpStatusCode.Unauthorized, problem) }
        val file = MemoryExportFile()
        val flow = flowOf(h, scope, file)
        flow.setPassword("nope")
        flow.submit()
        assertEquals(ExportPhase.Idle, flow.settled())
        assertEquals(AccountProblem.WRONG_PASSWORD, flow.error.value?.problem)
        assertEquals("", flow.password.value)
        assertEquals(1, h.requests.size, "no download without a ticket")
        assertEquals("tok", h.tokens.get())
        assertEquals(AuthState.Ready, h.auth.state.value)
        assertFalse(flow.ready.value)
    }

    @Test
    fun `a button without a password or while running starts nothing`() = run { scope ->
        val channel = ByteChannel()
        val h = OwnDataHarness(scope) { if (it.method == HttpMethod.Post) respond(ticket, HttpStatusCode.OK, json) else respond(channel, HttpStatusCode.OK, zipHeaders) }
        val flow = flowOf(h, scope, MemoryExportFile())
        flow.submit()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { kotlinx.coroutines.delay(200) }
        assertEquals(0, h.requests.size, "no password: nothing is asked")
        assertEquals(ExportPhase.Idle, flow.phase.value)
        flow.setPassword("a-long-password")
        flow.submit()
        flow.setPassword("a-second-password")
        flow.submit()
        assertEquals(ExportPhase.Fetching, flow.phase.value)
        // The mock server answers on its own thread: wait for the first request, then give a wrongly started second one real time to arrive.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(5_000) { while (h.requests.isEmpty()) kotlinx.coroutines.delay(5) }
            kotlinx.coroutines.delay(300)
        }
        assertEquals(1, h.requests.count { it.method == HttpMethod.Post }, "the second tap does nothing while one runs")
        flow.leave()
    }

    @Test
    fun `leaving the page cancels a running download and deletes its file`() = run { scope ->
        val channel = ByteChannel()
        val opened = CompletableDeferred<Unit>()
        val h = OwnDataHarness(scope) { if (it.method == HttpMethod.Post) respond(ticket, HttpStatusCode.OK, json) else respond(channel, HttpStatusCode.OK, zipHeaders) }
        val file = MemoryExportFile()
        val flow = ExportFlow(scope, h.api, { Lang.NL }) { opened.complete(Unit); file }
        flow.setPassword("a-long-password")
        flow.submit()
        opened.await()
        channel.writeFully(ByteArray(1000) { 5 })
        channel.flush()
        flow.leave()
        assertEquals(ExportPhase.Idle, flow.phase.value)
        // the cancelled call deletes the half file once the engine lets go of it
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(5_000) { while (!file.deleted) kotlinx.coroutines.delay(5) }
        }
        assertTrue(file.deleted)
        assertEquals("", flow.password.value)
        assertFalse(flow.ready.value)
    }

    @Test
    fun `a body that ends early shows the failed line and no file is left`() = run { scope ->
        val h = OwnDataHarness(scope) { exportServer(it, ByteArray(4000) { 2 }) }
        val file = MemoryExportFile()
        val flow = flowOf(h, scope, file)
        flow.setPassword("a-long-password")
        flow.submit()
        assertEquals(ExportPhase.Idle, flow.settled())
        assertEquals(AccountProblem.DOWNLOAD_FAILED, flow.error.value?.problem)
        assertTrue(file.deleted)
        assertFalse(flow.ready.value)
    }

    @Test
    fun `the next tap after a failure starts again with the new password`() = run { scope ->
        var gone = true
        val h = OwnDataHarness(scope) {
            if (it.method == HttpMethod.Post) respond(ticket, HttpStatusCode.OK, json)
            else if (gone) { gone = false; respond(problemOf(HttpStatusCode.NotFound, "EXPORT_TICKET_GONE"), HttpStatusCode.NotFound, problem) }
            else respond(zip(50), HttpStatusCode.OK, zipHeaders)
        }
        val flow = flowOf(h, scope, MemoryExportFile())
        flow.setPassword("a-long-password")
        flow.submit()
        assertEquals(ExportPhase.Idle, flow.settled())
        assertEquals(AccountProblem.DOWNLOAD_FAILED, flow.error.value?.problem)
        assertEquals("", flow.password.value)
        flow.setPassword("a-long-password")
        flow.submit()
        assertNull(flow.error.value, "a new attempt starts without the old line")
        assertIs<ExportPhase.Ready>(flow.settled())
    }

    @Test
    fun `the share sheet closing deletes the file and keeps the ready line`() = run { scope ->
        val h = OwnDataHarness(scope) { exportServer(it, zip(100)) }
        val file = MemoryExportFile()
        val flow = flowOf(h, scope, file)
        flow.setPassword("a-long-password")
        flow.submit()
        flow.settled()
        flow.sheetClosed(completed = false)
        assertTrue(file.deleted)
        assertEquals(ExportPhase.Idle, flow.phase.value)
        assertTrue(flow.ready.value)
    }

    @Test
    fun `a share that completed keeps the file until the page is left`() = run { scope ->
        val h = OwnDataHarness(scope) { exportServer(it, zip(100)) }
        val file = MemoryExportFile()
        val flow = flowOf(h, scope, file)
        flow.setPassword("a-long-password")
        flow.submit()
        flow.settled()
        flow.sheetClosed(completed = true)
        assertFalse(file.deleted, "a transfer may still read it")
        assertEquals(ExportPhase.Idle, flow.phase.value)
        flow.leave()
        assertTrue(file.deleted)
    }

    @Test
    fun `a share that completed is deleted when the next download starts`() = run { scope ->
        val h = OwnDataHarness(scope) { exportServer(it, zip(100)) }
        val first = MemoryExportFile()
        val files = ArrayDeque(listOf(first, MemoryExportFile("/tmp/second.zip")))
        val flow = ExportFlow(scope, h.api, { Lang.NL }, { files.removeFirst() })
        flow.setPassword("a-long-password")
        flow.submit()
        flow.settled()
        flow.sheetClosed(completed = true)
        flow.setPassword("a-long-password")
        flow.submit()
        assertTrue(first.deleted, "the earlier file goes when a new download starts")
    }

    @Test
    fun `leaving the page after the file is ready deletes it`() = run { scope ->
        val h = OwnDataHarness(scope) { exportServer(it, zip(100)) }
        val file = MemoryExportFile()
        val flow = flowOf(h, scope, file)
        flow.setPassword("a-long-password")
        flow.submit()
        flow.settled()
        flow.leave()
        assertTrue(file.deleted)
        assertEquals(ExportPhase.Idle, flow.phase.value)
    }

    @Test
    fun `leaving the page clears a typed password`() = run { scope ->
        val h = OwnDataHarness(scope) { exportServer(it, zip(100)) }
        val flow = flowOf(h, scope, MemoryExportFile())
        flow.setPassword("a-long-password")
        flow.leave()
        assertEquals("", flow.password.value)
    }

    @Test
    fun `the limit of five downloads says its sentence and downloads nothing`() = run { scope ->
        val h = OwnDataHarness(scope) { respond(problemOf(HttpStatusCode.TooManyRequests, "EXPORT_LIMIT"), HttpStatusCode.TooManyRequests, problem) }
        val flow = flowOf(h, scope, MemoryExportFile())
        flow.setPassword("a-long-password")
        flow.submit()
        flow.settled()
        assertEquals(AccountProblem.EXPORT_LIMIT, flow.error.value?.problem)
        assertEquals(1, h.requests.size)
    }

    // ---- the delete

    @Test
    fun `a 204 clears the session and every store and asks the login page to say so`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("", HttpStatusCode.NoContent) }
        h.settings.keyValues.set(dev.opencoach.mobile.settings.FoodDraftStore.KEY, "an unsent meal")
        h.settings.keyValues.set(dev.opencoach.mobile.settings.TodayPrefs.LAST_MODE, "CONNECTED")
        val before = h.auth.generation.value
        val flow = DeleteFlow(scope, h.api, h.auth)
        flow.setPassword("a-long-password")
        flow.confirm().join()
        assertNull(h.tokens.get(), "the token goes")
        assertEquals("", h.settings.keyValues.get(dev.opencoach.mobile.settings.FoodDraftStore.KEY), "the unsent draft goes")
        assertEquals("NONE", h.settings.keyValues.get(dev.opencoach.mobile.settings.TodayPrefs.LAST_MODE), "the last Vandaag mode goes")
        assertEquals(AuthState.LoginRequired(), h.auth.state.value)
        assertTrue(h.auth.accountDeleted.value)
        assertTrue(h.auth.generation.value > before, "the app builds fresh stores")
        assertEquals("", flow.password.value)
        assertFalse(flow.busy.value)
    }

    @Test
    fun `no answer clears nothing and says the server is unreachable`() = run { scope ->
        val h = OwnDataHarness(scope) { throw IllegalStateException("offline") }
        val flow = DeleteFlow(scope, h.api, h.auth)
        flow.setPassword("a-long-password")
        flow.confirm().join()
        assertEquals("tok", h.tokens.get())
        assertEquals(AuthState.Ready, h.auth.state.value)
        assertFalse(h.auth.accountDeleted.value)
        assertEquals(AccountProblem.UNREACHABLE, flow.error.value?.problem)
        assertEquals("", flow.password.value)
        assertFalse(flow.busy.value)
    }

    @Test
    fun `a wrong password on delete leaves the token and the stores`() = run { scope ->
        val h = OwnDataHarness(scope) { respond(problemOf(HttpStatusCode.Unauthorized, "INVALID_CREDENTIALS"), HttpStatusCode.Unauthorized, problem) }
        val flow = DeleteFlow(scope, h.api, h.auth)
        flow.setPassword("nope")
        flow.confirm().join()
        assertEquals("tok", h.tokens.get())
        assertEquals(AuthState.Ready, h.auth.state.value)
        assertFalse(h.auth.accountDeleted.value)
        assertEquals(AccountProblem.WRONG_PASSWORD, flow.error.value?.problem)
        assertEquals("", flow.password.value)
    }

    @Test
    fun `a protected account is refused by its code and nothing is cleared`() = run { scope ->
        val h = OwnDataHarness(scope) { respond(problemOf(HttpStatusCode.Conflict, "OWNER_PROTECTED"), HttpStatusCode.Conflict, problem) }
        val flow = DeleteFlow(scope, h.api, h.auth)
        flow.setPassword("a-long-password")
        flow.confirm().join()
        assertEquals(AccountProblem.OWNER, flow.error.value?.problem)
        assertEquals("tok", h.tokens.get())
    }

    @Test
    fun `the delete button needs a password and is off while a delete runs`() = run { scope ->
        val gate = CompletableDeferred<Unit>()
        val h = OwnDataHarness(scope) { gate.await(); respond("", HttpStatusCode.NoContent) }
        val flow = DeleteFlow(scope, h.api, h.auth)
        assertFalse(flow.canAsk)
        flow.setPassword("a-long-password")
        assertTrue(flow.canAsk)
        val first = flow.confirm()
        assertTrue(flow.busy.value)
        assertFalse(flow.canAsk, "both buttons are off while it runs")
        flow.confirm()
        gate.complete(Unit)
        first.join()
        assertEquals(1, h.requests.count { it.url.encodedPath == "/api/account/delete" }, "one delete only")
    }

    @Test
    fun `leaving the delete page clears the typed password`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("", HttpStatusCode.NoContent) }
        val flow = DeleteFlow(scope, h.api, h.auth)
        flow.setPassword("a-long-password")
        flow.leave()
        assertEquals("", flow.password.value)
    }

    @Test
    fun `the account read says who may delete`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("""{"delete":"LAST_ADMIN"}""", HttpStatusCode.OK, json) }
        val flow = DeleteFlow(scope, h.api, h.auth)
        flow.account.reloadAndAwait()
        val read = flow.account.state.value
        assertIs<LoadState.Data<dev.opencoach.mobile.api.AccountState>>(read)
        assertEquals(dev.opencoach.mobile.api.DeleteState.LAST_ADMIN, read.value.delete)
        assertEquals("/api/account", h.requests.single().url.encodedPath)
    }

    @Test
    fun `a new login after the delete removes the deleted line`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("", HttpStatusCode.NoContent) }
        val flow = DeleteFlow(scope, h.api, h.auth)
        flow.setPassword("a-long-password")
        flow.confirm().join()
        assertTrue(h.auth.accountDeleted.value)
        h.auth.clearError()
        assertFalse(h.auth.accountDeleted.value, "the first edit removes the line")
    }
}
