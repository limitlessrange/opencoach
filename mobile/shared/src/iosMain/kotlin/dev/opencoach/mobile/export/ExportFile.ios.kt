package dev.opencoach.mobile.export

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileProtectionCompleteUnlessOpen
import platform.Foundation.NSFileProtectionKey
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.create
import platform.Foundation.fileHandleForWritingAtPath
import platform.Foundation.writeData

/** `NSTemporaryDirectory()/export/` (ADR 0049 section 1.4); every file in it has `NSFileProtectionCompleteUnlessOpen`. */
@OptIn(ExperimentalForeignApi::class)
private fun exportDir(): String {
    val dir = NSTemporaryDirectory().trimEnd('/') + "/export"
    NSFileManager.defaultManager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = protection(), error = null)
    return dir
}

// CompleteUnlessOpen, not Complete: a download of minutes while the person waits without touching the screen is written while the device auto-locks,
// and `Complete` would make those writes fail half way. A file opened while the device was unlocked stays writable (ADR 0049 section 1.4).
private fun protection(): Map<Any?, Any?> = mapOf(NSFileProtectionKey to NSFileProtectionCompleteUnlessOpen)

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private class IosExportFile(override val path: String) : ExportFile {
    private var handle: NSFileHandle? = NSFileHandle.fileHandleForWritingAtPath(path)

    override fun write(bytes: ByteArray, count: Int) {
        val h = handle ?: error("the export file is closed")
        if (count <= 0) return
        bytes.usePinned { pinned ->
            // `NSData.create(bytes:length:)` copies the chunk: the pinned array can move on.
            val data = NSData.create(bytes = pinned.addressOf(0), length = count.toULong())
            memScoped {
                val failure = alloc<ObjCObjectVar<NSError?>>()
                if (!h.writeData(data, error = failure.ptr)) error("the export file could not be written")
            }
        }
    }

    override fun close() {
        val h = handle ?: return
        handle = null
        h.closeAndReturnError(null)
    }

    override fun delete() {
        close()
        NSFileManager.defaultManager.removeItemAtPath(path, error = null)
    }
}

@OptIn(ExperimentalForeignApi::class)
actual fun openExportFile(name: String): ExportFile {
    val path = exportDir() + "/" + name
    NSFileManager.defaultManager.removeItemAtPath(path, error = null)
    if (!NSFileManager.defaultManager.createFileAtPath(path, contents = null, attributes = protection())) error("the export file could not be made")
    return IosExportFile(path)
}

@OptIn(ExperimentalForeignApi::class)
actual fun clearExportFiles() {
    val dir = NSTemporaryDirectory().trimEnd('/') + "/export"
    NSFileManager.defaultManager.removeItemAtPath(dir, error = null)
}
