package dev.opencoach.app.support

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

private const val DEGREES_PER_METRE = 1.0 / 111_194.9266

/**
 * A synthetic run due north: 150 records one second and 4.2 m apart (4.2 m/s, a believable pace), 625.8 m in all. ADR 0046 section 2.4 cuts the
 * first and last 200 m, so the records at 201.6 m to 424.2 m stay: indexes [SYNTHETIC_FIRST_KEPT] to [SYNTHETIC_LAST_KEPT], [SYNTHETIC_KEPT] of them.
 * The heart rate is 100 at the first kept record, none at the third, 120 elsewhere.
 */
val SYNTHETIC_ROUTE = List(150) { i ->
    GpsRecord(10.0 + i * 4.2 * DEGREES_PER_METRE, 20.0, if (i == 48) 100 else if (i == 50) null else 120)
}
const val SYNTHETIC_FIRST_KEPT = 48
const val SYNTHETIC_LAST_KEPT = 101
const val SYNTHETIC_KEPT = SYNTHETIC_LAST_KEPT - SYNTHETIC_FIRST_KEPT + 1
