package dev.opencoach.mobile

import dev.opencoach.mobile.api.APP_ORIGIN
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.export.EXPORT_CHUNK_BYTES
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The export download of ADR 0049 section 1.3 and 1.4 as the API client does it: streamed in chunks, whole or not at all. */
@OptIn(ExperimentalCoroutinesApi::class)
class OwnDataApiTest {
    private val zipHeaders = headersOf(
        HttpHeaders.ContentType to listOf("application/zip"),
        HttpHeaders.ContentDisposition to listOf("attachment; filename=\"opencoach-2026-12-22.zip\""),
    )
    private val problem = headersOf(HttpHeaders.ContentType, "application/problem+json")

    /** [n] bytes of body and the 22-byte end record a whole zip has. */
    private fun zip(n: Int): ByteArray = ByteArray(n) { (it % 251).toByte() } + ByteArray(22).also { it[0] = 0x50; it[1] = 0x4B; it[2] = 0x05; it[3] = 0x06 }

    private fun run(block: suspend (CoroutineScope) -> Unit) = runTest { block(CoroutineScope(UnconfinedTestDispatcher(testScheduler))) }

    @Test
    fun `a download is written whole into the file and the file is closed`() = run { scope ->
        val body = zip(1000)
        val h = OwnDataHarness(scope) { respond(body, HttpStatusCode.OK, zipHeaders) }
        val file = MemoryExportFile()
        var name: String? = null
        val got = h.api.downloadExport("tkt") { name = it; file }
        assertEquals(file, got)
        assertEquals("opencoach-2026-12-22.zip", name)
        assertContentEquals(body, file.bytes.toByteArray())
        assertTrue(file.closed)
        assertFalse(file.deleted)
    }

    @Test
    fun `the zip is written in pieces of at most 64 KB and never as one block`() = run { scope ->
        val body = zip(200_000)
        val h = OwnDataHarness(scope) { respond(body, HttpStatusCode.OK, zipHeaders) }
        val file = MemoryExportFile()
        h.api.downloadExport("tkt") { file }
        assertEquals(body.size, file.bytes.size)
        assertTrue(file.writes.size >= 4, "pieces: ${file.writes}")
        assertTrue(file.writes.all { it <= EXPORT_CHUNK_BYTES }, "pieces: ${file.writes}")
    }

    @Test
    fun `the download carries the session and no request timeout but a socket timeout of 60 s`() = run { scope ->
        val h = OwnDataHarness(scope) { respond(zip(10), HttpStatusCode.OK, zipHeaders) }
        h.api.downloadExport("tkt") { MemoryExportFile() }
        val r = h.requests.single()
        assertEquals(HttpMethod.Get, r.method)
        assertEquals("https://garmin.example.com/api/account/export/tkt", r.url.toString())
        assertEquals("Bearer tok", r.headers[HttpHeaders.Authorization])
        val t = r.getCapabilityOrNull(HttpTimeoutCapability)
        assertEquals(HttpTimeoutConfig.INFINITE_TIMEOUT_MS, t?.requestTimeoutMillis)
        assertEquals(60_000L, t?.socketTimeoutMillis)
    }

    @Test
    fun `a body that ends before the end record fails and deletes the file`() = run { scope ->
        val h = OwnDataHarness(scope) { respond(ByteArray(5000) { 3 }, HttpStatusCode.OK, zipHeaders) }
        val file = MemoryExportFile()
        val e = assertFailsWith<ApiException> { h.api.downloadExport("tkt") { file } }
        assertEquals(ApiException.Kind.INVALID_RESPONSE, e.kind)
        assertEquals(200, e.status)
        assertTrue(file.deleted)
    }

    @Test
    fun `a body shorter than Content-Length fails and deletes the file`() = run { scope ->
        val body = zip(1000)
        val headers = headersOf(
            HttpHeaders.ContentType to listOf("application/zip"),
            HttpHeaders.ContentDisposition to listOf("attachment; filename=\"opencoach-2026-12-22.zip\""),
            HttpHeaders.ContentLength to listOf((body.size + 500).toString()),
        )
        val h = OwnDataHarness(scope) { respond(body, HttpStatusCode.OK, headers) }
        val file = MemoryExportFile()
        assertFailsWith<ApiException> { h.api.downloadExport("tkt") { file } }
        assertTrue(file.deleted)
    }

    @Test
    fun `a refused download makes no file and keeps the code`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("""{"status":404,"code":"EXPORT_TICKET_GONE"}""", HttpStatusCode.NotFound, problem) }
        var opened = false
        val e = assertFailsWith<ApiException> { h.api.downloadExport("tkt") { opened = true; MemoryExportFile() } }
        assertEquals("EXPORT_TICKET_GONE", e.code)
        assertEquals(404, e.status)
        assertFalse(opened, "a refusal opens no file")
    }

    @Test
    fun `a busy download keeps its 409 code`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("""{"status":409,"code":"EXPORT_BUSY"}""", HttpStatusCode.Conflict, problem) }
        val e = assertFailsWith<ApiException> { h.api.downloadExport("tkt") { MemoryExportFile() } }
        assertEquals("EXPORT_BUSY", e.code)
    }

    @Test
    fun `a failing connection is no answer and leaves no file`() = run { scope ->
        val h = OwnDataHarness(scope) { throw IllegalStateException("offline") }
        var opened = false
        val e = assertFailsWith<ApiException> { h.api.downloadExport("tkt") { opened = true; MemoryExportFile() } }
        assertEquals(ApiException.Kind.NETWORK, e.kind)
        assertFalse(opened)
    }

    @Test
    fun `cancelling a running download deletes the half file`() = run { scope ->
        val channel = ByteChannel()
        val h = OwnDataHarness(scope) { respond(channel, HttpStatusCode.OK, zipHeaders) }
        val file = MemoryExportFile()
        val opened = CompletableDeferred<Unit>()
        val job = scope.launch { h.api.downloadExport("tkt") { opened.complete(Unit); file } }
        opened.await()
        channel.writeFully(ByteArray(2000) { 9 })
        channel.flush()
        job.cancel()
        job.join()
        assertTrue(file.deleted, "the half file must go when the page is left")
    }

    @Test
    fun `asking for a download posts the password with the app Origin`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("""{"ticket":"abc","expiresAt":"2026-12-22T19:31:00Z"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) }
        val t = h.api.requestExport("a-long-password", "nl")
        assertEquals("abc", t.ticket)
        val r = h.requests.single()
        assertEquals(HttpMethod.Post, r.method)
        assertEquals("https://garmin.example.com/api/account/export", r.url.toString())
        assertEquals(APP_ORIGIN, r.headers[HttpHeaders.Origin])
        assertEquals("""{"password":"a-long-password","lang":"nl"}""", h.bodies.single())
    }

    @Test
    fun `a wrong password leaves the token and the session alone`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("""{"status":401,"code":"INVALID_CREDENTIALS"}""", HttpStatusCode.Unauthorized, problem) }
        val e = assertFailsWith<ApiException> { h.api.requestExport("nope", "nl") }
        assertEquals("INVALID_CREDENTIALS", e.code)
        assertEquals("tok", h.tokens.get())
        assertEquals(dev.opencoach.mobile.state.AuthState.Ready, h.auth.state.value)
    }

    @Test
    fun `deleting posts the password and takes 204`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("", HttpStatusCode.NoContent) }
        h.api.deleteAccount("a-long-password")
        val r = h.requests.single()
        assertEquals(HttpMethod.Post, r.method)
        assertEquals("https://garmin.example.com/api/account/delete", r.url.toString())
        assertEquals("""{"password":"a-long-password"}""", h.bodies.single())
        assertEquals(APP_ORIGIN, r.headers[HttpHeaders.Origin])
    }
}
