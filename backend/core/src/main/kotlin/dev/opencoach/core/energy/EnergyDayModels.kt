package dev.opencoach.core.energy

import java.time.Instant
import java.time.LocalDate

/** ADR 0034 section 6.1: a comparison with the person's own normal, never a population norm. */
enum class EnergyComparison { BELOW, WITHIN, ABOVE }

/** ADR 0034 section 6.3: the states of the day view, first match. `CONSENT_MISSING` is [EnergyDay.ConsentMissing]. */
enum class EnergyDayState { OK, NO_GARMIN, NO_DATA_YET }

/** The rows medication greys (section 2.2). */
enum class GreyedRow { RESTING_HR, HRV }

/** The Garmin Body Battery event types the day view shows (section 9: SLEEP, STRESS and others are left out). */
enum class GarminEventType { ACTIVITY, NAP, RECOVERY }

/** One `body_battery_event` of the day. [durationSeconds] and [impact] are null when Garmin did not report them. */
data class GarminEnergyEvent(val type: GarminEventType, val start: Instant, val durationSeconds: Long?, val impact: Int?)

/** The newest point of the day's line with its age at the request's one `now`. Stale = older than [EnergyDayRules.STALE_AFTER_MINUTES]. */
data class NowReading(val level: Int, val at: Instant, val ageMinutes: Long, val stale: Boolean)

/** "Usual at this time" (section 6.1). [low] and [high] are null unless [valid]; [comparison] is null unless valid and there is a `now`. */
data class UsualBand(val low: Int?, val high: Int?, val days: Int, val valid: Boolean, val comparison: EnergyComparison?)

/** Body Battery at wake against the person's 28-day mean. [usualMean] is null while the baseline is not valid (14 days). */
data class WakeReading(val level: Int, val usualMean: Double?, val days: Int, val comparison: EnergyComparison?)

/** The night and day rows: today's values and the comparison by the ADR 0004/0008 margin rule. Null = not reported or no valid baseline. */
data class DayRows(
    val sleepMinutes: Int?,
    val sleep: EnergyComparison?,
    val restingHr: Int?,
    val restingHrCmp: EnergyComparison?,
    val hrv: Int?,
    val hrvCmp: EnergyComparison?,
    val stressAvg: Int?,
    val stress: EnergyComparison?,
) {
    companion object {
        val EMPTY = DayRows(null, null, null, null, null, null, null, null)
    }
}

object EnergyDayRules {
    const val STALE_AFTER_MINUTES = 60L

    /** `date` may be today minus this many days up to today (section 9). */
    const val HISTORY_DAYS = 27L
    const val USUAL_DAYS = 28
    const val USUAL_MIN_DAYS = 7
    const val USUAL_LOOKBACK_MINUTES = 60L
}

/** `GET /api/energy/day` (ADR 0034 section 9). The logs, the check and the medication answer are health data: [toString] says nothing of them. */
sealed interface EnergyDay {
    val date: LocalDate

    /** No current consent: nothing else was read. */
    data class ConsentMissing(override val date: LocalDate, val consentVersion: String) : EnergyDay

    @Suppress("LongParameterList")
    class Full(
        override val date: LocalDate,
        val state: EnergyDayState,
        val consentVersion: String,
        val threshold: Int,
        val now: NowReading?,
        val usual: UsualBand,
        val wake: WakeReading?,
        val lowest: CurvePoint?,
        val curveSource: CurveSource?,
        val curveFirstOwnAt: Instant?,
        val curve: List<CurvePoint>,
        val moments: List<EnergyMoment>,
        val ownCategories: List<OwnCategory>,
        val garminEvents: List<GarminEnergyEvent>,
        val check: FatigueCheck?,
        val rows: DayRows,
        val heartRateMedication: Boolean?,
        val greyed: List<GreyedRow>,
        /** Section 10.1; null without a Garmin (nothing to compare). */
        val outlook: Outlook? = null,
        /** Section 10.3: by moment id; a moment without a point on both sides has no entry. */
        val momentEffects: Map<java.util.UUID, MomentEffect> = emptyMap(),
        /** Section 22: when the person probably drops below the limit today; null = nothing is said (also for a past date and without a reading). */
        val lookAhead: LookAhead? = null,
        /** ADR 0035 section 5.3: the date's nine statements; null on a date with an old check and no battery day, or a past date without one. */
        val batteries: BatteryDay? = null,
        /** Section 20.4: the questions that are open and allowed now, by start, at most two; empty for an older date and without a Garmin. */
        val questions: List<StoredQuestion> = emptyList(),
    ) : EnergyDay {
        override fun toString(): String = "EnergyDay.Full(redacted)"
    }
}

/** The requested date is not within today minus 27 days up to today (400 INVALID_PARAMETER). Fixed text. */
class EnergyDayDateException : RuntimeException("date must be within the last 28 days, up to today")

/** Constants of the insights of ADR 0034 section 10. */
object EnergyInsightRules {
    /** "Mornings like this" look this many days back (section 10.1); `loggingDays` of the patterns keeps this meaning. */
    const val LIKE_TODAY_DAYS = 56L

    /** The patterns page looks this many days back, 26 weeks (ADR 0034 section 19.3). */
    const val PATTERN_WEEKS = 26

    /** [PATTERN_WEEKS] in days. */
    const val PATTERN_DAYS = PATTERN_WEEKS * 7L

    /** `likeToday` is shown with at least this many mornings of the same level. */
    const val LIKE_TODAY_MIN_DAYS = 5

    /** The 28-day baseline span of the effect engine (ADR 0008). */
    const val BASELINE_DAYS = 28L
}
