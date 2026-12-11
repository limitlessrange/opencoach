package dev.garmincoach.stub

import com.garmin.fit.DateTime
import com.garmin.fit.BufferEncoder
import com.garmin.fit.FileIdMesg
import com.garmin.fit.Fit
import com.garmin.fit.Manufacturer
import com.garmin.fit.RecordMesg
import java.io.ByteArrayOutputStream
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A closed loop on an arbitrary synthetic spot in the open Atlantic Ocean (0.0 N, 30.0 W): NOT a real place and nobody's
 * route (ADR 0009 section 6 privacy). About 600 m across; positions are FIT semicircles (2^31 / 180 per degree).
 */
internal object SyntheticLoop {
    private const val CENTER_LAT_DEG = 0.0
    private const val CENTER_LON_DEG = -30.0
    private const val RADIUS_DEG = 0.003
    private const val SEMICIRCLES_PER_DEGREE = 2_147_483_648.0 / 180.0

    /** The point at [fraction] (0..1, clamped) of the loop: a smooth, slightly egg-shaped closed curve. */
    fun at(fraction: Double): Pair<Int, Int> {
        val angle = 2 * Math.PI * fraction.coerceIn(0.0, 1.0)
        val lat = CENTER_LAT_DEG + RADIUS_DEG * Math.sin(angle) * (1 + 0.2 * Math.cos(angle))
        val lon = CENTER_LON_DEG + RADIUS_DEG * 1.4 * Math.cos(angle)
        return Math.round(lat * SEMICIRCLES_PER_DEGREE).toInt() to Math.round(lon * SEMICIRCLES_PER_DEGREE).toInt()
    }
}

/** The activity download: a ZIP holding one FIT file, as Garmin serves the original file. */
internal object FitFiles {
    fun downloadOf(activity: ActivityPlan, strength: StrengthSessionPlan? = null): ByteArray =
        zip("${activity.id}_ACTIVITY.fit", fit(activity, strength))

    /** A FIT activity file, encoded with the official SDK, with one heart rate record per sample (the series, then the post-stop tail). */
    fun fit(activity: ActivityPlan, strength: StrengthSessionPlan? = null): ByteArray {
        // In memory: the SDK's FileEncoder issues one unbuffered file write per message, which made a sync of the stub
        // spend most of its time here. The bytes are the same (FitFilesTest compares both encoders).
        val encoder = BufferEncoder(Fit.ProtocolVersion.V2_0)
        encoder.write(
            FileIdMesg().apply {
                type = com.garmin.fit.File.ACTIVITY
                manufacturer = Manufacturer.GARMIN
                product = 1
                timeCreated = DateTime(Date.from(activity.start))
            },
        )
        (activity.heartRate + activity.tailHeartRate).forEachIndexed { index, bpm ->
            encoder.write(
                RecordMesg().apply {
                    timestamp = DateTime(Date.from(activity.sampleInstant(index)))
                    heartRate = bpm.toShort()
                    if (activity.kind.outdoor) {
                        val (lat, lon) = SyntheticLoop.at(index.toDouble() / (activity.heartRate.size - 1).coerceAtLeast(1))
                        positionLat = lat
                        positionLong = lon
                    }
                },
            )
        }
        // ADR 0015 section 7: a strength session also carries its Garmin workout and its sets.
        if (strength != null) StrengthScenario.messages(activity, strength).forEach(encoder::write)
        return encoder.close()
    }

    private fun zip(name: String, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            // A fixed entry time keeps the archive byte-identical for the same activity.
            zip.putNextEntry(ZipEntry(name).apply { time = FIXED_ENTRY_TIME })
            zip.write(content)
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    private const val FIXED_ENTRY_TIME = 946_684_800_000L // 2000-01-01T00:00:00Z
}
