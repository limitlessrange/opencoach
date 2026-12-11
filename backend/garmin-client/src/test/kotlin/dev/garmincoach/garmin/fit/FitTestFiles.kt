package dev.garmincoach.garmin.fit

import com.garmin.fit.DateTime
import com.garmin.fit.Fit
import com.garmin.fit.FileEncoder
import com.garmin.fit.FileIdMesg
import com.garmin.fit.Manufacturer
import com.garmin.fit.RecordMesg
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A heart rate record; a null [bpm] writes a record without a heart rate. */
data class TestRecord(val at: Instant, val bpm: Int?)

/** Writes a FIT activity file with the official SDK encoder and returns its bytes. */
fun buildFit(dir: Path, records: List<TestRecord>): ByteArray {
    val file = Files.createTempFile(dir, "activity", ".fit")
    val encoder = FileEncoder(file.toFile(), Fit.ProtocolVersion.V2_0)
    encoder.write(
        FileIdMesg().apply {
            type = com.garmin.fit.File.ACTIVITY
            manufacturer = Manufacturer.GARMIN
            product = 1
            timeCreated = DateTime(java.util.Date.from(records.first().at))
        },
    )
    records.forEach { record ->
        encoder.write(
            RecordMesg().apply {
                timestamp = DateTime(java.util.Date.from(record.at))
                record.bpm?.let { heartRate = it.toShort() }
            },
        )
    }
    encoder.close()
    return Files.readAllBytes(file)
}

fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        entries.forEach { (name, content) ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(content)
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

/** A record with a GPS position (degrees; null = no position) and optional heart rate and speeds. */
data class TestGpsRecord(
    val at: Instant,
    val lat: Double?,
    val lon: Double?,
    val bpm: Int? = null,
    val speed: Double? = null,
    val enhancedSpeed: Double? = null,
)

/** Writes a FIT activity file whose records carry positions (degrees converted to semicircles). */
fun buildGpsFit(dir: Path, records: List<TestGpsRecord>): ByteArray {
    val file = Files.createTempFile(dir, "route", ".fit")
    val encoder = FileEncoder(file.toFile(), Fit.ProtocolVersion.V2_0)
    encoder.write(
        FileIdMesg().apply {
            type = com.garmin.fit.File.ACTIVITY
            manufacturer = Manufacturer.GARMIN
            product = 1
            timeCreated = DateTime(java.util.Date.from(records.first().at))
        },
    )
    records.forEach { record ->
        encoder.write(
            RecordMesg().apply {
                timestamp = DateTime(java.util.Date.from(record.at))
                record.lat?.let { positionLat = Math.round(it * 2147483648.0 / 180.0).toInt() }
                record.lon?.let { positionLong = Math.round(it * 2147483648.0 / 180.0).toInt() }
                record.bpm?.let { heartRate = it.toShort() }
                record.speed?.let { speed = it.toFloat() }
                record.enhancedSpeed?.let { enhancedSpeed = it.toFloat() }
            },
        )
    }
    encoder.close()
    return Files.readAllBytes(file)
}
