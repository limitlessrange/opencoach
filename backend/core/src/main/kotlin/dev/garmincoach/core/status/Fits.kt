package dev.garmincoach.core.status

import dev.garmincoach.core.body.PainPatterns
import dev.garmincoach.core.call.Call
import dev.garmincoach.core.call.CallLevel
import dev.garmincoach.core.call.CallStatus
import dev.garmincoach.core.port.StatusSession
import java.time.LocalDate

/** ADR 0014 S11: what fits today, from the user's own sport types. Types only, never movements. */
object Fits {
    const val WINDOW_DAYS = 56L
    const val MIN_SESSIONS = 2
    const val MAX_OK = 4
    const val MAX_AVOID = 3
    const val LIGHT_AEROBIC = 2.0
    const val LIGHT_ANAEROBIC = 1.0
    const val HARD_AEROBIC = 3.0
    const val HARD_ANAEROBIC = 2.0

    /** LIGHT aerobic < 2.0 and anaerobic < 1.0; HARD aerobic >= 3.0 or anaerobic >= 2.0; no aerobic TE: UNKNOWN. */
    fun intensity(aerobic: Double?, anaerobic: Double?): Intensity {
        if (aerobic == null) return Intensity.UNKNOWN
        val an = anaerobic ?: 0.0
        return when {
            aerobic >= HARD_AEROBIC || an >= HARD_ANAEROBIC -> Intensity.HARD
            aerobic < LIGHT_AEROBIC && an < LIGHT_ANAEROBIC -> Intensity.LIGHT
            else -> Intensity.MODERATE
        }
    }

    data class SportType(val typeKey: String, val intensity: Intensity, val sessions56d: Int)

    /** Types with >= 2 sessions in `[D-55, D]`; intensity from the medians of the sessions with an aerobic TE. */
    fun sportTypes(today: LocalDate, sessions: List<StatusSession>): List<SportType> =
        sessions.filter { it.typeKey != null && it.startTimeLocal.toLocalDate() in today.minusDays(WINDOW_DAYS - 1)..today }
            .groupBy { checkNotNull(it.typeKey) }
            .filter { it.value.size >= MIN_SESSIONS }
            .map { (type, list) ->
                val measured = list.filter { it.aerobicTrainingEffect != null }
                val intensity = if (measured.isEmpty()) {
                    Intensity.UNKNOWN
                } else {
                    intensity(median(measured.mapNotNull { it.aerobicTrainingEffect }), median(measured.map { it.anaerobicTrainingEffect ?: 0.0 }))
                }
                SportType(type, intensity, list.size)
            }

    fun of(today: LocalDate, sessions: List<StatusSession>, call: Call, spots: List<Spot>, patterns: PainPatterns): FitsResult {
        // S13a: without a call there is no advice at all, PATTERN avoids included.
        if (call.status == CallStatus.INSUFFICIENT_DATA) return FitsResult(emptyList(), emptyList())
        val types = sportTypes(today, sessions)
        val byType = types.associateBy { it.typeKey }
        val (okByLevel, avoidByLevel) = byLevel(call, types)
        val pattern = spots.mapNotNull { spot ->
            val worse = patterns.parts.firstOrNull { it.part == spot.part }?.headline?.worse ?: return@mapNotNull null
            val type = byType[worse] ?: return@mapNotNull null // NO_WORKOUT and JOURNAL:... are never sport types
            FitAvoid(type.typeKey, type.intensity, AvoidBecause.PATTERN, spot.part, spot.kind)
        }.distinctBy { it.typeKey }
        val patternTypes = pattern.map { it.typeKey }.toSet()
        val ok = okByLevel.filter { it.typeKey !in patternTypes }
            .sortedWith(compareByDescending<SportType> { it.sessions56d }.thenBy { it.typeKey })
            .take(MAX_OK)
            .map { FitOk(it.typeKey, it.intensity, it.sessions56d) }
        val level = avoidByLevel.filter { it.typeKey !in patternTypes }
            .sortedWith(compareByDescending<SportType> { it.sessions56d }.thenBy { it.typeKey })
            .map { FitAvoid(it.typeKey, it.intensity, AvoidBecause.LEVEL, null, null) }
        return FitsResult(ok, (pattern + level).take(MAX_AVOID))
    }

    private fun byLevel(call: Call, types: List<SportType>): Pair<List<SportType>, List<SportType>> {
        if (call.status == CallStatus.INSUFFICIENT_DATA) return emptyList<SportType>() to emptyList()
        return when (call.level) {
            CallLevel.GO, CallLevel.NORMAL -> types to emptyList()
            CallLevel.EASY -> types.filter { it.intensity == Intensity.LIGHT } to types.filter { it.intensity == Intensity.HARD }
            CallLevel.REST -> emptyList<SportType>() to types.filter { it.intensity == Intensity.MODERATE || it.intensity == Intensity.HARD }
            null -> emptyList<SportType>() to emptyList()
        }
    }

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2
    }
}
