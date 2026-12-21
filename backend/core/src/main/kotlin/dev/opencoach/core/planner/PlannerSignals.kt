package dev.opencoach.core.planner

import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.bodycoach.SuggestionMode
import dev.opencoach.core.call.CallBasis
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.fitness.WeekVerdict
import dev.opencoach.core.model.UserId
import java.time.LocalDate

/** An open body spot as the planner sees it (ADR 0016): [part] is the part id, [mode] decides guardrail G3. */
data class OpenSpot(val part: String, val kind: BodyKind, val severity: BodySeverity, val mode: SuggestionMode)

/** The body-side facts of one user today, all computed by the existing services (never re-derived by the planner). */
data class PlannerSignals(
    val today: LocalDate,
    /** ADR 0009 today's call level; null while the call has insufficient data. */
    val callLevel: CallLevel?,
    /** ADR 0009 reason codes of the call. */
    val callReasons: List<String>,
    /** ADR 0020 effective weekly verdict; null when not evaluated. */
    val weekVerdict: WeekVerdict?,
    /** ADR 0004 acute:chronic load ratio. */
    val loadRatio: Double?,
    val acute7d: Double?,
    val chronic28dWeekly: Double?,
    /** Today's check-in energy 1..5. */
    val energyToday: Int?,
    /** The last 7 check-ins (oldest first). */
    val energies: List<Pair<LocalDate, Int>>,
    val spots: List<OpenSpot>,
    /** Exercise keys whose weight is held (ADR 0015 HOLD, ADR 0016). */
    val heldExercises: List<String>,
    /** ADR 0033 section 5.2: what today's call stands on; the coach context carries it as `todaysCall.basis`. */
    val callBasis: CallBasis = CallBasis.GARMIN,
    /**
     * Issue 25: the metric of each SIGN_WORSE reason (`HRV`, `RESTING_HR`, ...), in the call's order, so that the coach can name the signal
     * instead of the code; the context carries it as `todaysCall.worseSigns`.
     */
    val callWorseSigns: List<String> = emptyList(),
)

/** The planner's one source of body signals. The real one composes the services of ADR 0009/0016/0020; tests use fakes. */
fun interface PlannerSignalSource {
    fun signals(userId: UserId): PlannerSignals
}
