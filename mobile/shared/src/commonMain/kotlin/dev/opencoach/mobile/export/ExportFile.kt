package dev.opencoach.mobile.export

/** The chunk the download is written in (ADR 0049 section 1.4): the zip is never held whole in memory (300 MB is possible). */
const val EXPORT_CHUNK_BYTES = 64 * 1024

/**
 * One export file being written under the app's temporary `export/` folder (iOS: `NSTemporaryDirectory()/export/`, protection
 * `NSFileProtectionCompleteUnlessOpen`; the JVM: the system's temporary folder, for the tests). The file goes when the download fails, the page is
 * left, the share sheet closes, at logout and at the next start ([clearExportFiles]).
 */
interface ExportFile {
    /** Where the file is; the share sheet takes it from here once [close] has run. */
    val path: String

    /** Appends the first [count] bytes of [bytes]. */
    fun write(bytes: ByteArray, count: Int)

    /** Ends the writing; the file stays. */
    fun close()

    /** Closes (when still open) and removes the file; safe to call twice. */
    fun delete()
}

/** Opens a new, empty file called [name] (a plain file name, see [ExportName]); an old file of that name is replaced. */
expect fun openExportFile(name: String): ExportFile

/** Removes every file of the export folder (a start, a logout). */
expect fun clearExportFiles()

/** A file name from the server's `Content-Disposition`, reduced to what a path may safely hold. */
object ExportName {
    const val FALLBACK = "opencoach.zip"

    fun from(contentDisposition: String?): String {
        val raw = contentDisposition?.let { Regex("""filename\s*=\s*"?([^";]+)"?""").find(it)?.groupValues?.get(1) } ?: return FALLBACK
        val clean = raw.trim().map { if (it.isLetterOrDigit() && it.code < 128 || it == '.' || it == '-' || it == '_') it else '_' }.joinToString("").trimStart('.')
        return if (clean.length < 5 || !clean.endsWith(".zip")) FALLBACK else clean.takeLast(80)
    }
}

/**
 * Whether a body that has ended is a whole zip: the file ends with the "end of central directory" record (`PK 05 06`, 22 bytes, no comment), which the
 * server writes last. A download that ended early (the server stopped without closing the zip, a connection that dropped) does not have it.
 * Only the last 22 bytes are kept, so a 300 MB body costs no memory.
 */
class ZipEnd {
    private val tail = ByteArray(RECORD)
    private var seen = 0L

    fun push(bytes: ByteArray, count: Int) {
        if (count >= RECORD) {
            bytes.copyInto(tail, 0, count - RECORD, count)
        } else if (count > 0) {
            tail.copyInto(tail, 0, count, RECORD)
            bytes.copyInto(tail, RECORD - count, 0, count)
        }
        seen += count
    }

    val bytesSeen: Long get() = seen

    fun isComplete(): Boolean =
        seen >= RECORD && tail[0] == 0x50.toByte() && tail[1] == 0x4B.toByte() && tail[2] == 0x05.toByte() && tail[3] == 0x06.toByte() &&
            tail[20] == 0.toByte() && tail[21] == 0.toByte()

    private companion object { const val RECORD = 22 }
}
