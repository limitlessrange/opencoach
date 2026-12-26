package dev.opencoach.mobile.export

import java.io.File
import java.io.FileOutputStream

/** The JVM target exists for the tests: a folder under the system's temporary folder (`gc.export.dir` moves it). */
private fun exportDir(): File = File(System.getProperty("gc.export.dir") ?: (System.getProperty("java.io.tmpdir") + "/opencoach-export")).also { it.mkdirs() }

private class JvmExportFile(private val file: File) : ExportFile {
    private var out: FileOutputStream? = FileOutputStream(file)
    override val path: String get() = file.path

    override fun write(bytes: ByteArray, count: Int) {
        val o = out ?: error("the export file is closed")
        o.write(bytes, 0, count)
    }

    override fun close() {
        out?.close()
        out = null
    }

    override fun delete() {
        close()
        file.delete()
    }
}

actual fun openExportFile(name: String): ExportFile = JvmExportFile(File(exportDir(), name).also { it.delete() })

actual fun clearExportFiles() {
    exportDir().listFiles()?.forEach { it.delete() }
}
