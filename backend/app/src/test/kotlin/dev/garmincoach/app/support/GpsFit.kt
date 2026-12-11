package dev.garmincoach.app.support

import com.garmin.fit.DateTime
import com.garmin.fit.FileEncoder
import com.garmin.fit.FileIdMesg
import com.garmin.fit.Fit
import com.garmin.fit.Manufacturer
import com.garmin.fit.RecordMesg
import java.nio.file.Files
import java.time.Instant

/** A synthetic position (degrees) and heart rate; the values are invented, never real coordinates. */
data class GpsRecord(val lat: Double, val lon: Double, val bpm: Int?)

/** A FIT file written with the official SDK encoder: one `record` per entry, one second apart, with positions. */
fun gpsFitFile(start: Instant = FIT_START, records: List<GpsRecord> = SYNTHETIC_ROUTE): ByteArray {
    val file = Files.createTempFile("route", ".fit")
    try {
        val encoder = FileEncoder(file.toFile(), Fit.ProtocolVersion.V2_0)
        encoder.write(
            FileIdMesg().apply {
                type = com.garmin.fit.File.ACTIVITY
                manufacturer = Manufacturer.GARMIN
                product = 1
                timeCreated = DateTime(java.util.Date.from(start))
            },
        )
        records.forEachIndexed { i, r ->
            encoder.write(
                RecordMesg().apply {
                    timestamp = DateTime(java.util.Date.from(start.plusSeconds(i.toLong())))
                    positionLat = Math.round(r.lat * 2147483648.0 / 180.0).toInt()
                    positionLong = Math.round(r.lon * 2147483648.0 / 180.0).toInt()
                    r.bpm?.let { heartRate = it.toShort() }
                },
            )
        }
        encoder.close()
        return Files.readAllBytes(file)
    } finally {
        Files.deleteIfExists(file)
    }
}

val SYNTHETIC_ROUTE = listOf(
    GpsRecord(10.0, 20.0, 100),
    GpsRecord(10.001, 20.0, 120),
    GpsRecord(10.001, 20.002, null),
    GpsRecord(10.0, 20.002, 150),
)
