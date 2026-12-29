package dev.opencoach.core.journal

import dev.opencoach.core.dashboard.Mornings
import dev.opencoach.core.dashboard.Rounding
import dev.opencoach.core.journal.port.HeartRateSample
import dev.opencoach.core.effect.port.InsightSession
import dev.opencoach.core.journal.port.StoredBbEvent
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A detected moment before local times and heart rate (ADR 0010 section 5). */
internal data class MomentCandidate(
    val id: String,
    val date: LocalDate,
    val kind: MomentKind,
    val eventType: String,
    val start: Instant,
    val end: Instant,
    val durationSeconds: Long,
    val impact: Int,
)

/** A half-open [start, end) interval. */
internal data class Window(val start: Instant, val end: Instant) {
    fun intersects(other: Window): Boolean = start < other.end && other.start < end
}

/** Pure functions of ADR 0010 section 5. */
internal object MomentDetector {
    fun activityWindows(sessions: List<InsightSession>): List<Window> =
        sessions.map { Window(it.startTime, Mornings.activityEnd(it.startTime, it.durationSeconds, it.lastHeartRate)) }

    /** The rules table; null for "not a moment" (other types, null duration, null impact where required). */
    fun classify(e: StoredBbEvent): MomentCandidate? {
        val duration = e.durationSeconds ?: return null
        val kind = when (e.type) {
            "RECOVERY" -> if (duration >= MomentRules.RECOVERY_MIN_SECONDS && (e.impact ?: return null) >= MomentRules.RECOVERY_MIN_IMPACT) MomentKind.RELAXED else null
            "NAP" -> if (duration >= MomentRules.NAP_MIN_SECONDS) MomentKind.RELAXED else null
            "STRESS" -> if (duration >= MomentRules.STRESS_MIN_SECONDS && (e.impact ?: return null) <= MomentRules.STRESS_MAX_IMPACT) MomentKind.STRESSFUL else null
            else -> null
        } ?: return null
        // The output field is an int: a NAP without impact is not a moment.
        val impact = e.impact ?: return null
        return MomentCandidate(
            idOf(e), e.date, kind, e.type, e.start, e.start.plusSeconds(duration), duration, impact,
        )
    }

    /**
     * The times of the moments the person acted on (ADR 0034 section 20.6). A `journal_moment` row holds no times: the start is in its id (as [classify]
     * writes it), the end is that of the event with that id in [events], else [MomentRules.ACTED_MINUTES] after the start.
     */
    fun actedWindows(states: List<MomentState>, events: List<StoredBbEvent>): List<Window> {
        val ends = events.mapNotNull { e -> e.durationSeconds?.let { idOf(e) to e.start.plusSeconds(it) } }.toMap()
        return states.mapNotNull { state ->
            val start = state.id.substringAfterLast('-').toLongOrNull()?.let(Instant::ofEpochSecond) ?: return@mapNotNull null
            Window(start, ends[state.id] ?: start.plusSeconds(MomentRules.ACTED_MINUTES * 60))
        }
    }

    private fun idOf(e: StoredBbEvent): String = "${e.type}-${e.start.epochSecond}"

    /** All detected moments not intersecting an activity, newest first. */
    fun detect(events: List<StoredBbEvent>, activities: List<Window>): List<MomentCandidate> =
        events.mapNotNull(::classify)
            .filter { c -> activities.none { it.intersects(Window(c.start, c.end)) } }
            .sortedBy { it.date } // the same id on two dates: the earlier calendar_date wins (deterministic)
            .distinctBy { it.id }
            .sortedByDescending { it.start }

    fun durationMinutes(seconds: Long): Int =
        BigDecimal(seconds).divide(BigDecimal(60), 10, RoundingMode.HALF_UP).setScale(0, RoundingMode.HALF_UP).intValueExact()

    /**
     * Heart-rate context: [samples] must cover every window. Null without >= 3 samples in the moment's window or
     * without >= 5 usual days (>= 3 samples, no activity intersection).
     */
    fun heartRate(c: MomentCandidate, zone: ZoneId, samples: List<HeartRateSample>, activities: List<Window>): HeartRateContext? {
        val own = mean(samples, Window(c.start, c.end)) ?: return null
        val localStart = c.start.atZone(zone).toLocalDateTime()
        val localEnd = c.end.atZone(zone).toLocalDateTime()
        val days = (1..MomentRules.HR_USUAL_DAYS).mapNotNull { k ->
            val w = Window(localStart.minusDays(k.toLong()).atZone(zone).toInstant(), localEnd.minusDays(k.toLong()).atZone(zone).toInstant())
            if (activities.any { it.intersects(w) }) null else mean(samples, w)
        }
        if (days.size < MomentRules.HR_MIN_USUAL_DAYS) return null
        val usual = days.sum() / days.size
        return HeartRateContext(
            Rounding.roundToInt(BigDecimal.valueOf(own)),
            Rounding.round(usual, 1),
            Rounding.round(own - usual, 1),
        )
    }

    /** Overall window to read once: the moment windows and their 14 shifted copies. */
    fun heartRateSpan(cs: List<MomentCandidate>, zone: ZoneId): Window? {
        if (cs.isEmpty()) return null
        val starts = cs.map { it.start.atZone(zone).toLocalDateTime().minusDays(MomentRules.HR_USUAL_DAYS.toLong()).atZone(zone).toInstant() }
        return Window(starts.min(), cs.maxOf { it.end })
    }

    private fun mean(samples: List<HeartRateSample>, w: Window): Double? {
        val inside = samples.filter { it.at >= w.start && it.at < w.end }
        return if (inside.size >= MomentRules.HR_MIN_SAMPLES) inside.sumOf { it.bpm }.toDouble() / inside.size else null
    }
}
