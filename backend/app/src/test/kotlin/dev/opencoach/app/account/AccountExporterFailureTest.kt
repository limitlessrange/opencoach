package dev.opencoach.app.account

import dev.opencoach.app.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.sql.SQLException
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * ADR 0049 section 1.2: an error halfway leaves a BROKEN download, never a ZIP that looks whole. A ZIP is read from its end (the central
 * directory), so "broken" means: the end record is never written.
 */
@ExtendWith(OutputCaptureExtension::class)
class AccountExporterFailureTest {

    private val info = AccountInfo(7, "anna", "USER", Instant.parse("2026-03-15T10:00:00Z"))
    private val clock = MutableClock(Instant.parse("2026-12-22T10:00:00Z"))

    /** Rows of every table are `{"a":1}`; [failAt] throws [error] when its rows are asked for; the screenshot and FIT file are one each. */
    private class FakeData(private val failAt: String?, private val error: Throwable, private val fit: Boolean = false) : OwnData {
        var released = false

        override fun <T> snapshot(userId: Long, block: (OwnDataReader) -> T): T {
            try {
                return block(object : OwnDataReader {
                    override fun rows(table: OwnTable, each: (String) -> Unit) {
                        if (table.name == failAt) throw error
                        each("""{"a":1}""")
                    }

                    override fun fitActivityIds() = if (fit) listOf(5L) else emptyList()
                    override fun fit(activityId: Long): ByteArray? = if (fit) throw error else null
                    override fun screenshotIds() = emptyList<String>()
                    override fun screenshot(id: String): ByteArray? = null
                })
            } finally {
                released = true
            }
        }
    }

    private fun exporter(data: OwnData) = AccountExporter(data, clock, ZoneOffset.UTC, "1.0")

    private fun hasEndRecord(bytes: ByteArray): Boolean =
        bytes.indices.any { i -> i + 3 < bytes.size && bytes[i] == 'P'.code.toByte() && bytes[i + 1] == 'K'.code.toByte() && bytes[i + 2] == 5.toByte() && bytes[i + 3] == 6.toByte() }

    private fun hasCentralDirectory(bytes: ByteArray): Boolean =
        bytes.indices.any { i -> i + 3 < bytes.size && bytes[i] == 'P'.code.toByte() && bytes[i + 1] == 'K'.code.toByte() && bytes[i + 2] == 1.toByte() && bytes[i + 3] == 2.toByte() }

    @Test
    fun `an error in a table stops the ZIP without its end record and tells the caller`(@TempDir dir: Path, output: CapturedOutput) {
        val data = FakeData("body_log", SQLException("the row of person SECRET-VALUE-1 broke"))
        val sink = ByteArrayOutputStream()

        assertThatThrownBy { exporter(data).export(info, ExportLanguage.NL, sink) }
            .isInstanceOf(ExportAbortedException::class.java)
            .hasMessage("The export stopped: SQLException")
            .hasNoCause()

        val bytes = sink.toByteArray()
        assertThat(bytes).describedAs("what was written before the error went out").isNotEmpty()
        assertThat(hasEndRecord(bytes)).describedAs("no end record").isFalse()
        assertThat(hasCentralDirectory(bytes)).describedAs("no central directory").isFalse()
        val file = Files.write(dir.resolve("half.zip"), bytes)
        assertThatThrownBy { ZipFile(file.toFile()).close() }.isInstanceOf(ZipException::class.java)
        assertThat(data.released).describedAs("the transaction ends").isTrue()
        assertThat(output.all).contains("Export of user 7 stopped").contains("SQLException").doesNotContain("SECRET-VALUE-1")
    }

    @Test
    fun `an error in a FIT file also stops it without the end record`() {
        val sink = ByteArrayOutputStream()
        assertThatThrownBy { exporter(FakeData(null, IllegalStateException("FIT bytes SECRET"), fit = true)).export(info, ExportLanguage.EN, sink) }
            .isInstanceOf(ExportAbortedException::class.java).hasMessage("The export stopped: IllegalStateException")
        assertThat(hasEndRecord(sink.toByteArray())).isFalse()
    }

    @Test
    fun `an Error such as running out of memory also logs the one warning and ends the connection without the end record`(output: CapturedOutput) {
        val sink = ByteArrayOutputStream()
        val data = FakeData(null, OutOfMemoryError("Java heap space SECRET"), fit = true)
        assertThatThrownBy { exporter(data).export(info, ExportLanguage.EN, sink) }
            .isInstanceOf(ExportAbortedException::class.java).hasMessage("The export stopped: OutOfMemoryError").hasNoCause()
        assertThat(hasEndRecord(sink.toByteArray())).isFalse()
        assertThat(data.released).isTrue()
        assertThat(output.all).contains("Export of user 7 stopped").contains("OutOfMemoryError").doesNotContain("SECRET")
        assertThat(output.all.lines().count { it.contains("Export of user 7 stopped") }).isEqualTo(1)
    }

    @Test
    fun `a client that goes away stops the export, and nothing is written after the failure`() {
        var written = 0
        var failedAt = -1
        val sink = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (written >= 200) {
                    failedAt = written
                    throw IOException("Broken pipe")
                }
                written += len
            }
        }
        val data = FakeData(null, SQLException("unused"))
        assertThatThrownBy { exporter(data).export(info, ExportLanguage.NL, sink) }
            .isInstanceOf(ExportAbortedException::class.java).hasMessage("The export stopped: IOException")
        assertThat(failedAt).isGreaterThanOrEqualTo(200)
        assertThat(written).describedAs("the sealed sink got nothing after the broken write, the closing of the archive included").isEqualTo(failedAt)
        assertThat(data.released).isTrue()
    }

    @Test
    fun `without an error the ZIP has its end record and opens`(@TempDir dir: Path) {
        val sink = ByteArrayOutputStream()
        exporter(FakeData(null, SQLException("unused"))).export(info, ExportLanguage.NL, sink)
        val bytes = sink.toByteArray()
        assertThat(hasEndRecord(bytes)).isTrue()
        assertThat(hasCentralDirectory(bytes)).isTrue()
        ZipFile(Files.write(dir.resolve("whole.zip"), bytes).toFile()).use { zip ->
            assertThat(zip.size()).isEqualTo(2 + OwnTables.EXPORTED.size)
        }
    }
}
