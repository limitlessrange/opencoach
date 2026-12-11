package dev.garmincoach.garmin.fit

import dev.garmincoach.garmin.GarminApiException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.zip.ZipInputStream

object ActivityArchive {

    /** Returns the FIT file inside a downloaded activity: the first `*.fit` ZIP entry, or [bytes] if already FIT. */
    fun extractFit(bytes: ByteArray): ByteArray = when {
        isZip(bytes) -> firstFitEntry(bytes)
        isFit(bytes) -> bytes
        else -> throw GarminApiException.InvalidResponse("Activity download is neither a ZIP nor a FIT file")
    }

    private fun isZip(bytes: ByteArray) = bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    private fun isFit(bytes: ByteArray) =
        bytes.size >= 12 && String(bytes, 8, 4, Charsets.US_ASCII) == ".FIT"

    private fun firstFitEntry(bytes: ByteArray): ByteArray {
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                generateSequence { zip.nextEntry }.forEach { entry ->
                    if (!entry.isDirectory && entry.name.endsWith(".fit", ignoreCase = true)) return zip.readAllBytes()
                }
            }
        } catch (e: IOException) {
            throw GarminApiException.InvalidResponse("Activity ZIP is corrupt", e)
        }
        throw GarminApiException.InvalidResponse("Activity ZIP contains no .fit entry")
    }
}
