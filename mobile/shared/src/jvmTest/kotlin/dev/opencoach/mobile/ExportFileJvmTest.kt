package dev.opencoach.mobile

import dev.opencoach.mobile.export.clearExportFiles
import dev.opencoach.mobile.export.openExportFile
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `ExportFile` on the JVM (ADR 0049 section 4): written in pieces, deleted, and cleared at a start, a logout and a deleted account. */
@OptIn(ExperimentalCoroutinesApi::class)
class ExportFileJvmTest {
    private fun run(block: suspend (CoroutineScope) -> Unit) = runTest { block(CoroutineScope(UnconfinedTestDispatcher(testScheduler))) }

    @Test
    fun `a file takes the pieces it is given and stays after close`() {
        val file = openExportFile("opencoach-a.zip")
        file.write(byteArrayOf(1, 2, 3, 4, 5), 3)
        file.write(byteArrayOf(9, 9), 2)
        file.close()
        assertContentEquals(byteArrayOf(1, 2, 3, 9, 9), File(file.path).readBytes())
        file.delete()
        assertFalse(File(file.path).exists())
        file.delete()
    }

    @Test
    fun `deleting an open file closes and removes it`() {
        val file = openExportFile("opencoach-b.zip")
        file.write(ByteArray(10), 10)
        file.delete()
        assertFalse(File(file.path).exists())
    }

    @Test
    fun `clearing the export folder removes every file`() {
        val a = openExportFile("opencoach-c.zip").also { it.write(ByteArray(3), 3); it.close() }
        val b = openExportFile("opencoach-d.zip").also { it.close() }
        clearExportFiles()
        assertFalse(File(a.path).exists())
        assertFalse(File(b.path).exists())
    }

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"alex","role":"USER"}}"""
    private val ok = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun `the start of the app removes an export file the last run left`() = run { scope ->
        val h = OwnDataHarness(scope) { respond(session, HttpStatusCode.OK, ok) }
        val left = openExportFile("opencoach-left.zip").also { it.write(ByteArray(3), 3); it.close() }
        h.auth.start().join()
        assertFalse(File(left.path).exists(), "an export file never outlives the run that made it")
    }

    @Test
    fun `a logout removes the export file`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("{}", HttpStatusCode.OK, ok) }
        val left = openExportFile("opencoach-out.zip").also { it.write(ByteArray(3), 3); it.close() }
        assertTrue(File(left.path).exists())
        h.auth.logout().join()
        assertFalse(File(left.path).exists())
    }

    @Test
    fun `the chunks are written off the caller's thread`() = run { scope ->
        val zipBytes = ByteArray(200_000) { 1 } + ByteArray(22).also { it[0] = 0x50; it[1] = 0x4B; it[2] = 0x05; it[3] = 0x06 }
        val h = OwnDataHarness(scope) {
            respond(zipBytes, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType to listOf("application/zip"), HttpHeaders.ContentDisposition to listOf("attachment; filename=\"opencoach-t.zip\"")))
        }
        val callers = Thread.currentThread()
        val writers = java.util.concurrent.ConcurrentLinkedQueue<Thread>()
        val file = object : dev.opencoach.mobile.export.ExportFile {
            override val path = "/tmp/opencoach-thread.zip"
            override fun write(bytes: ByteArray, count: Int) { writers += Thread.currentThread() }
            override fun close() {}
            override fun delete() {}
        }
        h.api.downloadExport("tkt") { file }
        assertTrue(writers.isNotEmpty())
        assertTrue(writers.none { it === callers }, "the writes run on a worker thread, not on the one that asked: ${writers.map { it.name }.distinct()}")
    }

    @Test
    fun `a deleted account removes the export file`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("{}", HttpStatusCode.OK, ok) }
        val left = openExportFile("opencoach-gone.zip").also { it.write(ByteArray(3), 3); it.close() }
        h.auth.deleted()
        assertFalse(File(left.path).exists())
        assertEquals(null, h.tokens.get())
    }
}
