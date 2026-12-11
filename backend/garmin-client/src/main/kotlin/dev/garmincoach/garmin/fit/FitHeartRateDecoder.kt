package dev.garmincoach.garmin.fit

import com.garmin.fit.Decode
import com.garmin.fit.FitRuntimeException
import com.garmin.fit.MesgBroadcaster
import com.garmin.fit.RecordMesgListener
import dev.garmincoach.garmin.GarminApiException
import java.io.ByteArrayInputStream
import java.time.Instant
import java.util.TreeMap

data class HeartRateSamplePoint(val timestamp: Instant, val bpm: Int)

object FitHeartRateDecoder {

    /** Heart rate samples of all `record` messages, sorted by time; a repeated timestamp keeps the last value. */
    fun decode(fit: ByteArray): List<HeartRateSamplePoint> {
        val samples = TreeMap<Instant, Int>()
        try {
            // Decode keeps state between calls, so each check and the read get their own instance.
            if (!Decode().isFileFit(ByteArrayInputStream(fit)) || !Decode().checkFileIntegrity(ByteArrayInputStream(fit))) {
                throw GarminApiException.InvalidResponse("FIT file failed the integrity check")
            }
            val decode = Decode()
            val broadcaster = MesgBroadcaster(decode)
            broadcaster.addListener(
                RecordMesgListener { record ->
                    val timestamp = record.timestamp
                    val heartRate = record.heartRate
                    if (timestamp != null && heartRate != null) {
                        samples[timestamp.date.toInstant()] = heartRate.toInt()
                    }
                },
            )
            decode.read(ByteArrayInputStream(fit), broadcaster, broadcaster)
        } catch (e: FitRuntimeException) {
            throw GarminApiException.InvalidResponse("FIT file cannot be decoded", e)
        }
        return samples.map { (timestamp, bpm) -> HeartRateSamplePoint(timestamp, bpm) }
    }
}
