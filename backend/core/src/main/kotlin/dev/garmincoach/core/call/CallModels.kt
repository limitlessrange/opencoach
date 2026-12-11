package dev.garmincoach.core.call

import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.fitness.WeekCall
import dev.garmincoach.core.fitness.WeekSignal
import dev.garmincoach.core.dashboard.ReadinessBand
import dev.garmincoach.core.body.OpenPart
import dev.garmincoach.core.insights.EffectMetric
import java.time.LocalDate

/** Low to high (ADR 0009 section 5.3); the call is the minimum of the base and every cap. */
enum class CallLevel { REST, EASY, NORMAL, GO }

enum class CallStatus { OK, INSUFFICIENT_DATA }

enum class SignVerdict { NO_DATA, IN_LINE, WORSE, BETTER }

enum class ReasonCode { SIGN_WORSE, COMPLAINT, LOAD_HIGH, WEEK_CAREFUL, ENERGY_LOW, HARD_YESTERDAY, READINESS, ALL_IN_LINE, REST_PAID_OFF, WEEK_FITTER }

enum class ReasonEffect { LIMITS, SUPPORTS }

/** One of the five recovery signs; [value], [usual] (baseline7d.mean) and [delta] are null on NO_DATA. */
data class RecoverySign(
    val metric: EffectMetric,
    val verdict: SignVerdict,
    val value: Int?,
    val usual: Double?,
    val delta: Double?,
)

/** Activity of yesterday (local start date = today - 1) with its training effects. */
data class YesterdayActivity(
    val id: Long,
    val typeKey: String?,
    val aerobicTrainingEffect: Double?,
    val anaerobicTrainingEffect: Double?,
)

data class CallInput(
    val dashboard: Dashboard,
    val openParts: List<OpenPart>,
    /** Parts answered WORSE today. */
    val worsenedToday: Set<BodyPart>,
    val energy: Int?,
    /** Newest first (latest start first): HARD_YESTERDAY takes the FIRST activity that qualifies, so the order decides which one is shown. */
    val yesterday: List<YesterdayActivity>,
    /** ADR 0011 section 3: yesterday's readiness band when its status was OK, else null. */
    val yesterdayReadinessBand: ReadinessBand? = null,
    /** ADR 0020 section 4: the weekly verdict; null = not evaluated (old callers, tests). */
    val week: WeekCall? = null,
    /**
     * ADR 0033 section 5.2: true without a Garmin key (mode NONE or PENDING). Readiness, the signs, the load ratio, the week verdict and
     * yesterday's activities are then ignored; only today's energy and the open parts count.
     */
    val checkinOnly: Boolean = false,
)

/** ADR 0009 section 7: every reason has [code], [effect], [cap]; the subtypes add the fields of their code. */
sealed interface CallReason {
    val code: ReasonCode
    val effect: ReasonEffect
    val cap: CallLevel?

    data class SignWorse(
        val metric: EffectMetric,
        val value: Int,
        val usual: Double,
        val delta: Double,
        override val cap: CallLevel,
    ) : CallReason {
        override val code get() = ReasonCode.SIGN_WORSE
        override val effect get() = ReasonEffect.LIMITS
    }

    data class Complaint(
        val part: BodyPart,
        val kind: BodyKind,
        val severity: BodySeverity,
        val since: LocalDate,
        val trend: BodyAnswer?,
        override val cap: CallLevel,
    ) : CallReason {
        override val code get() = ReasonCode.COMPLAINT
        override val effect get() = ReasonEffect.LIMITS
    }

    data class LoadHigh(val ratio: Double, override val cap: CallLevel) : CallReason {
        override val code get() = ReasonCode.LOAD_HIGH
        override val effect get() = ReasonEffect.LIMITS
    }

    /** ADR 0020 section 4: the effective weekly verdict is WATCH; LIMITS with cap NORMAL. [signals] has at most 2. */
    data class WeekCareful(val early: Boolean, val signals: List<WeekSignal>) : CallReason {
        override val code get() = ReasonCode.WEEK_CAREFUL
        override val effect get() = ReasonEffect.LIMITS
        override val cap: CallLevel get() = CallLevel.NORMAL
    }

    data class EnergyLow(val energy: Int, override val cap: CallLevel) : CallReason {
        override val code get() = ReasonCode.ENERGY_LOW
        override val effect get() = ReasonEffect.LIMITS
    }

    data class HardYesterday(
        val activityId: Long,
        val typeKey: String?,
        val aerobicTrainingEffect: Double?,
        val anaerobicTrainingEffect: Double?,
        override val cap: CallLevel,
    ) : CallReason {
        override val code get() = ReasonCode.HARD_YESTERDAY
        override val effect get() = ReasonEffect.LIMITS
    }

    /** LIMITS with `cap` = base, or SUPPORTS with `cap` null. */
    data class Readiness(
        val score: Int,
        val band: ReadinessBand,
        override val effect: ReasonEffect,
        override val cap: CallLevel?,
    ) : CallReason {
        override val code get() = ReasonCode.READINESS
    }

    /** ADR 0011 section 3: SUPPORTS only, never a cap. */
    data class RestPaidOff(val yesterdayBand: ReadinessBand, val score: Int, val band: ReadinessBand) : CallReason {
        override val code get() = ReasonCode.REST_PAID_OFF
        override val effect get() = ReasonEffect.SUPPORTS
        override val cap: CallLevel? get() = null
    }

    /** ADR 0020 section 4: SUPPORTS only (the settled week is FITTER, no early warning), never a cap. */
    data class WeekFitter(val signals: List<WeekSignal>) : CallReason {
        override val code get() = ReasonCode.WEEK_FITTER
        override val effect get() = ReasonEffect.SUPPORTS
        override val cap: CallLevel? get() = null
    }

    data object AllInLine : CallReason {
        override val code get() = ReasonCode.ALL_IN_LINE
        override val effect get() = ReasonEffect.SUPPORTS
        override val cap: CallLevel? get() = null
    }
}

/** What the call stands on (ADR 0033 section 5.2): Garmin data, or the check-in alone (no key). */
enum class CallBasis { GARMIN, CHECKIN }

/** [level] is null exactly when [status] is INSUFFICIENT_DATA; [signs] is always 5, in EffectMetric order. */
data class Call(
    val status: CallStatus,
    val level: CallLevel?,
    val reasons: List<CallReason>,
    val signs: List<RecoverySign>,
    val basis: CallBasis = CallBasis.GARMIN,
)
