package dev.opencoach.core.status

import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.insights.CardKind
import dev.opencoach.core.insights.CardStatus
import dev.opencoach.core.insights.InsightsEvaluation
import dev.opencoach.core.model.Percentiles
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** ADR 0014 S17: the phase changes words and the Slaap & stress content only; positions never move. */
object PhaseRule {
    val EVENING_FROM: LocalTime = LocalTime.of(18, 0)
    val EVENING_UNTIL: LocalTime = LocalTime.of(4, 0)

    /** [sessionEndedToday]: an activity with local start date today is stored and its ADR 0007 end is <= now. */
    fun of(localTime: LocalTime, sessionEndedToday: Boolean): Phase = when {
        !localTime.isBefore(EVENING_FROM) || localTime.isBefore(EVENING_UNTIL) -> Phase.EVENING
        sessionEndedToday -> Phase.AFTER_SESSION
        else -> Phase.MORNING
    }
}

/** ADR 0014 S19-S21: is the night in, and when does it usually arrive HERE (bounded by our sync schedule). */
object NightArrival {
    val PENDING_UNTIL: LocalTime = LocalTime.NOON
    const val WINDOW_DAYS = 14L
    const val MIN_ARRIVALS = 5
    const val ROUND_SECONDS = 300

    fun status(sleepIn: Boolean, localTime: LocalTime): NightStatus = when {
        sleepIn -> NightStatus.IN
        localTime.isBefore(PENDING_UNTIL) -> NightStatus.PENDING
        else -> NightStatus.MISSING
    }

    /**
     * Median local time of the first arrivals over the [WINDOW_DAYS] dates before [today] whose arrival fell on the
     * calendar date itself; >= 5 needed, rounded to 5 minutes. `(expectedAround, basis)`; basis 0 when null.
     */
    fun expected(arrivals: Map<LocalDate, Instant>, today: LocalDate, zone: ZoneId): Pair<LocalTime?, Int> {
        val times = (1..WINDOW_DAYS).mapNotNull { back ->
            val date = today.minusDays(back)
            arrivals[date]?.atZone(zone)?.takeIf { it.toLocalDate() == date }?.toLocalTime()
        }
        if (times.size < MIN_ARRIVALS) return null to 0
        return Percentiles.roundTo(Percentiles.medianSecondOfDay(times), ROUND_SECONDS) to times.size
    }
}

/** ADR 0014 S18: usual wake (median of the last 14 nights, >= 5) and the evening "bedtime around". */
object Bedtime {
    const val WAKE_NIGHTS = 14L
    const val MIN_WAKES = 5
    const val ROUND_DOWN_MINUTES = 15

    fun usualWake(sleepEnds: Map<LocalDate, Instant>, today: LocalDate, zone: ZoneId): LocalTime? {
        val wakes = (0 until WAKE_NIGHTS).mapNotNull { back -> sleepEnds[today.minusDays(back)]?.atZone(zone)?.toLocalTime() }
        if (wakes.size < MIN_WAKES) return null
        return Percentiles.roundTo(Percentiles.medianSecondOfDay(wakes), SECONDS_PER_MINUTE)
    }

    /** `usualWake - need`, rounded DOWN to 15 minutes (system.md §3.2). */
    fun around(usualWake: LocalTime?, needMinutes: Int?): LocalTime? {
        if (usualWake == null || needMinutes == null) return null
        val minutes = Math.floorMod(usualWake.hour * 60 + usualWake.minute - needMinutes, MINUTES_PER_DAY)
        return LocalTime.of(0, 0).plusMinutes((minutes / ROUND_DOWN_MINUTES * ROUND_DOWN_MINUTES).toLong())
    }

    private const val SECONDS_PER_MINUTE = 60
    private const val MINUTES_PER_DAY = 1_440
}

/** ADR 0014 S12: the first ranked OK + CLEAR + BETTER TYPE/TIME_OF_DAY card whose type fits today, with its points; never one with `fixedDays` (#337). */
object EffectOfTheDayRule {
    fun pick(evaluation: InsightsEvaluation, fitsOk: List<FitOk>): EffectOfTheDay? {
        val ok = fitsOk.map { it.typeKey }.toSet()
        val card = evaluation.result.cards.firstOrNull {
            it.status == CardStatus.OK && it.strength == Strength.CLEAR && !it.fixedDays && it.headline?.valence == Valence.BETTER &&
                (it.kind == CardKind.TYPE || it.kind == CardKind.TIME_OF_DAY) && it.typeKey in ok
        } ?: return null
        return EffectOfTheDay(card, evaluation.sessionPoints(card))
    }
}
