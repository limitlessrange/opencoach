package dev.garmincoach.stub

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** The synthetic sports. The numbers are round, textbook-style values, not anyone's data. */
internal enum class ActivityKind(
    val label: String,
    val typeId: Long,
    val typeKey: String,
    val parentTypeId: Long,
    /** Working heart rate as a fraction of [HR_MAX], the swing around it and how many waves the swing makes. */
    val level: Double,
    val swing: Double,
    val waves: Int,
    /** The single highest heart rate of the activity, as a fraction of [HR_MAX]. */
    val peak: Double,
    val kcalPerMinute: Double,
    val loadPerMinute: Double,
    val metersPerSecond: Double,
    val moderateShare: Double,
    val vigorousShare: Double,
    val anaerobicEffect: Double,
    val effectLabel: String,
) {
    RUN("Stub run", 1, "running", 17, 0.84, 0.04, 3, 0.97, 11.0, 2.3, 2.9, 0.4, 0.5, 0.8, "TEMPO"),
    RIDE("Stub ride", 2, "cycling", 17, 0.74, 0.05, 4, 0.90, 8.0, 1.6, 7.5, 0.6, 0.2, 0.3, "AEROBIC_BASE"),
    STRENGTH("Stub strength", 13, "strength_training", 29, 0.62, 0.06, 6, 0.80, 6.0, 1.4, 0.0, 0.3, 0.0, 0.5, "MAINTAINING"),
    BASKETBALL("Stub basketball", 38, "basketball", 29, 0.78, 0.10, 10, 0.96, 10.0, 3.6, 0.0, 0.3, 0.5, 2.2, "HIGH_AEROBIC"),
    HIKE("Stub hike", 3, "hiking", 17, 0.62, 0.05, 5, 0.80, 6.5, 1.2, 1.4, 0.7, 0.1, 0.2, "AEROBIC_BASE"),
    WALK("Stub walk", 9, "walking", 17, 0.50, 0.03, 3, 0.62, 4.0, 0.6, 1.4, 0.3, 0.0, 0.0, "RECOVERY"),
    YOGA("Stub yoga", 43, "yoga", 29, 0.42, 0.02, 2, 0.55, 3.5, 0.6, 0.0, 0.0, 0.0, 0.0, "RECOVERY"),
    ;

    /** Outdoor sports move (distance > 0) and their FIT records carry synthetic positions; indoor ones carry none (ADR 0009 H5/H6). */
    val outdoor: Boolean get() = metersPerSecond > 0
}

/**
 * One synthetic activity. Its summary values (average and maximum heart rate, time in zone) are computed FROM the heart
 * rate series that is also written to its FIT file, so the two cannot disagree.
 */
internal class ActivityPlan(
    val id: Long,
    val kind: ActivityKind,
    val startLocal: LocalDateTime,
    val zone: ZoneId,
    /** One heart rate sample per [SAMPLE_SECONDS]. */
    val heartRate: IntArray,
    loadNoise: Double,
    /**
     * Samples recorded AFTER the activity ended, [SAMPLE_SECONDS] apart, the first one exactly at [end] (a watch that
     * keeps measuring after stop). Not part of the summary values or the duration; only the FIT file carries them.
     */
    val tailHeartRate: IntArray = IntArray(0),
) {
    val start: Instant = startLocal.atZone(zone).toInstant()
    val durationSeconds: Int = heartRate.size * SAMPLE_SECONDS
    val end: Instant = start.plusSeconds(durationSeconds.toLong())
    val minutes: Double = durationSeconds / 60.0
    val averageHr: Double = (heartRate.average() * 10).roundToInt() / 10.0
    val maxHr: Int = heartRate.max()
    val calories: Int = (minutes * kind.kcalPerMinute).roundToInt()
    val distanceMeters: Double? = if (kind.metersPerSecond > 0) (durationSeconds * kind.metersPerSecond * 10).roundToInt() / 10.0 else null
    val trainingLoad: Double = ((minutes * kind.loadPerMinute * (1 + 0.1 * loadNoise)) * 10).roundToInt() / 10.0
    val aerobicEffect: Double = ((1.0 + trainingLoad / 45.0).coerceAtMost(5.0) * 10).roundToInt() / 10.0
    val moderateMinutes: Int = (minutes * kind.moderateShare).roundToInt()
    val vigorousMinutes: Int = (minutes * kind.vigorousShare).roundToInt()
    val recoveryHeartRate: Int = 25 + (trainingLoad / 20).roundToInt().coerceAtMost(15)
    val bodyBatteryDifference: Int = -(minutes / 5).roundToInt()

    /** Seconds spent in zones 1..5, by the floors of [HeartRateZoneFloors.DEFAULT]. */
    val zoneSeconds: List<Double> = HeartRateZoneFloors.DEFAULT.indices.map { zone ->
        val floor = HeartRateZoneFloors.DEFAULT[zone]
        val ceiling = HeartRateZoneFloors.DEFAULT.getOrNull(zone + 1) ?: Int.MAX_VALUE
        heartRate.count { it in floor until ceiling } * SAMPLE_SECONDS.toDouble()
    }

    fun sampleInstant(index: Int): Instant = start.plusSeconds(index.toLong() * SAMPLE_SECONDS)

    companion object {
        const val SAMPLE_SECONDS = 10
        const val HR_MAX = 180

        /** An id that says where it comes from and encodes the day: `99_000_000_000 + epochDay * 100 + index`. */
        fun idOf(date: LocalDate, index: Int): Long = ID_BASE + date.toEpochDay() * 100 + index

        /** The day and the index of an id built by [idOf], or null when [id] is not one of ours. */
        fun decode(id: Long): Pair<LocalDate, Int>? {
            val offset = id - ID_BASE
            if (offset < 0 || offset / 100 > MAX_EPOCH_DAY) return null
            return LocalDate.ofEpochDay(offset / 100) to (offset % 100).toInt()
        }

        private const val ID_BASE = 99_000_000_000L
        private const val MAX_EPOCH_DAY = 100_000L

        fun create(
            noise: Noise,
            date: LocalDate,
            index: Int,
            kind: ActivityKind,
            startTime: java.time.LocalTime,
            baseMinutes: Int,
            zone: ZoneId,
            recoverySeconds: Int = 0,
            /** Largest random deviation of the duration from [baseMinutes]; 0 gives exactly [baseMinutes]. */
            durationJitterSeconds: Int = 300,
        ): ActivityPlan {
            val id = idOf(date, index)
            val salt = index.toLong()
            val seconds = baseMinutes * 60 + (noise.signed(date, "act-duration", salt) * durationJitterSeconds).roundToInt()
            val samples = seconds / SAMPLE_SECONDS
            val intensity = 1 + 0.03 * noise.signed(date, "act-intensity", salt)
            val heartRate = heartRateSeries(noise, date, salt, kind, samples, intensity)
            return ActivityPlan(
                id = id,
                kind = kind,
                startLocal = LocalDateTime.of(date, startTime),
                zone = zone,
                heartRate = heartRate,
                loadNoise = noise.signed(date, "act-load", salt),
                tailHeartRate = recoveryTail(heartRate.last(), recoverySeconds / SAMPLE_SECONDS),
            )
        }

        /** Heart rate falling from [from] towards a resting level: about 15 bpm lower after 60 s, 22 after 120 s. */
        private fun recoveryTail(from: Int, samples: Int): IntArray =
            IntArray(samples) { i -> from - (RECOVERY_DROP * (1 - exp(-i * SAMPLE_SECONDS / RECOVERY_TAU_SECONDS))).roundToInt() }

        private const val RECOVERY_DROP = 30.0
        private const val RECOVERY_TAU_SECONDS = 90.0

        /**
         * Warm-up ramp, a steady body with a sine swing, a cool-down, and exactly one highest sample ([ActivityKind.peak]),
         * so the maximum is unambiguous. Every other sample stays below it.
         */
        private fun heartRateSeries(noise: Noise, date: LocalDate, salt: Long, kind: ActivityKind, samples: Int, intensity: Double): IntArray {
            val peakIndex = ((samples - 1) * 0.75).roundToInt()
            val peakHr = (HR_MAX * kind.peak).roundToInt()
            return IntArray(samples) { i ->
                val x = i.toDouble() / (samples - 1)
                val level = kind.level * intensity
                val shape = when {
                    x < 0.10 -> 0.5 + (level - 0.5) * (x / 0.10)
                    x > 0.92 -> level - (level - 0.6) * ((x - 0.92) / 0.08)
                    else -> level + kind.swing * sin(2 * PI * kind.waves * x)
                }
                val hr = (HR_MAX * (shape + 0.015 * noise.signed(date, "act-hr-$i", salt))).roundToInt()
                if (i == peakIndex) peakHr else hr.coerceAtMost(peakHr - 1)
            }
        }
    }
}

/** The heart rate zone floors of the DEFAULT sport, as served by the heart rate zones endpoint. */
internal object HeartRateZoneFloors {
    val DEFAULT = listOf(104, 119, 133, 148, 163)
}
