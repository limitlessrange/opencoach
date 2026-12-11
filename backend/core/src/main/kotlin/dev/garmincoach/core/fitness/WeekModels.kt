package dev.garmincoach.core.fitness

import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.TrendDirection
import dev.garmincoach.core.insights.Valence
import dev.garmincoach.core.model.Vo2MaxSport
import dev.garmincoach.core.port.FitnessAgePoint
import dev.garmincoach.core.status.Availability
import dev.garmincoach.core.status.RecoveryState
import java.time.LocalDate

// ADR 0020. Codes and numbers only (copy is the clients'); every enum here is a closed contract set.

enum class WeekVerdict { FITTER, STABLE, WATCH }

/** The six evidence rows, in contract order (ADR 0020 section 2). */
enum class WeekSignal { VO2_MAX, FITNESS_AGE, RESTING_HR, HRV, LOAD, RECOVERY }

enum class WeekPush { FITTER, CAREFUL, NONE }

/**
 * One evidence row. [now] and [then] are in the signal's unit (RECOVERY: [now] counts mornings, [of] the judged ones).
 * [acute7d] / [chronic28dWeekly] only on LOAD; [strong] only on LOAD.
 */
data class EvidenceRow(
    val signal: WeekSignal,
    val now: Double?,
    val then: Double?,
    val of: Int?,
    val direction: TrendDirection?,
    val valence: Valence?,
    val push: WeekPush,
    val judged: Boolean,
    val strong: Boolean,
    val acute7d: Double?,
    val chronic28dWeekly: Double?,
)

/** An evaluation at end date [end] (ADR 0020 section 2 and 3). [verdict] is null with [availability] LEARNING or NO_DATA. */
data class WeekEvaluation(
    val end: LocalDate,
    val verdict: WeekVerdict?,
    val availability: Availability,
    /** The rows that push the verdict's way, at most 2 (section 3); empty for STABLE and null. */
    val signals: List<WeekSignal>,
    /** Always 6. */
    val evidence: List<EvidenceRow>,
)

/** Everything the rules read: gathered once per request. */
class WeekInputs(
    /** Must hold every date of `[E - 55, E]` for each evaluated E. */
    val dashboards: Map<LocalDate, Dashboard>,
    val vo2Sport: Vo2MaxSport,
    /** The S22 series of [vo2Sport]: date to value, ascending. */
    val vo2: List<Pair<LocalDate, Double>>,
    /** Ascending by date. */
    val fitnessAge: List<FitnessAgePoint>,
    val firstStoredDay: LocalDate?,
)

/** The served recovery state of [date] (today), which the stored dashboards cannot know (ADR 0014 S4 / S16a). */
data class TodayRecovery(val date: LocalDate, val state: RecoveryState?)

/** The early warning of section 3: the rolling evaluation at today, always WATCH. */
data class EarlyWarning(val asOf: LocalDate, val signals: List<WeekSignal>, val evidence: List<EvidenceRow>)

/** `performing.week` (ADR 0020 section 6) as core types. */
data class WeekAnswer(
    val verdict: WeekVerdict?,
    val availability: Availability,
    val from: LocalDate,
    val to: LocalDate,
    val signals: List<WeekSignal>,
    val evidence: List<EvidenceRow>,
    val early: EarlyWarning?,
)

/** What ADR 0020 section 4 hands to the call: [careful] / [fitter] are the signals of the verdict that applies. */
data class WeekCall(
    val effective: WeekVerdict?,
    val settled: WeekVerdict?,
    val early: Boolean,
    val careful: List<WeekSignal>,
    val fitter: List<WeekSignal>,
)

/** The one evaluation pass of a request: settled week, early warning and the history of past Sundays. */
class WeekVerdicts(
    val today: LocalDate,
    val settled: WeekEvaluation,
    /** The rolling evaluation at today, whatever its verdict (the early warning is derived from it). */
    val rolling: WeekEvaluation,
    /** The rolling evaluation at today when it is WATCH and the settled verdict is not; else null. */
    val early: WeekEvaluation?,
    /** Past ISO weeks' Sundays, newest first, starting with the judged week's Sunday. */
    val history: List<WeekEvaluation>,
) {
    /** WATCH when the settled verdict is WATCH or an early warning exists (W5), else the settled verdict. */
    val effective: WeekVerdict? = if (settled.verdict == WeekVerdict.WATCH || early != null) WeekVerdict.WATCH else settled.verdict

    val from: LocalDate = settled.end.minusDays(6)
    val to: LocalDate = settled.end

    fun answer() = WeekAnswer(
        settled.verdict, settled.availability, from, to, settled.signals, settled.evidence,
        early?.let { EarlyWarning(today, it.signals, it.evidence) },
    )

    fun call(): WeekCall {
        val careful = early?.signals ?: settled.signals.takeIf { settled.verdict == WeekVerdict.WATCH }.orEmpty()
        val fitter = settled.signals.takeIf { settled.verdict == WeekVerdict.FITTER }.orEmpty()
        return WeekCall(effective, settled.verdict, early != null, careful, fitter)
    }

    /** The verdict of the evaluation at [sunday], null when it was not evaluated or had none. */
    fun at(sunday: LocalDate): WeekVerdict? = history.firstOrNull { it.end == sunday }?.verdict
}
