package dev.opencoach.core.call

import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.OpenPart
import dev.opencoach.core.dashboard.ReadinessBand
import dev.opencoach.core.dashboard.ReadinessModel
import dev.opencoach.core.fitness.WeekVerdict
import dev.opencoach.core.dashboard.ReadinessStatus
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.recovery.RecoverySign
import dev.opencoach.core.recovery.RecoverySigns
import dev.opencoach.core.recovery.SignVerdict

/** ADR 0009 section 5 (3, 4): today's call. Pure and deterministic; caps only lower the level (B6). */
object TodayCall {
    const val HARD_AEROBIC_EFFECT = 4.0
    const val HARD_ANAEROBIC_EFFECT = 3.0
    const val LIGHT_AEROBIC_EFFECT = 2.0
    const val LIGHT_ANAEROBIC_EFFECT = 1.0
    const val MAX_WEEK_SIGNALS = 2

    fun decide(input: CallInput): Call =
        if (input.checkinOnly) decideFromCheckin(input) else decide(input, RecoverySigns.of(input.dashboard))

    /**
     * ADR 0033 section 5.2 (I2): the call without a Garmin. Only today's energy and the open parts with today's answers count; readiness,
     * the signs, the load ratio, the week verdict and yesterday are ignored. NORMAL is the base when there is an energy or a complaint cap,
     * otherwise there is no advice. GO is impossible. Reasons come from the same cap list and selection as the Garmin call.
     */
    private fun decideFromCheckin(input: CallInput): Call {
        val signs = EffectMetric.entries.map { RecoverySign(it, SignVerdict.NO_DATA, null, null, null) }
        val caps = complaintReasons(input) + listOfNotNull(energyReason(input.energy))
        if (input.energy == null && caps.isEmpty()) return Call(CallStatus.INSUFFICIENT_DATA, null, emptyList(), signs, CallBasis.CHECKIN)
        val level = (caps.mapNotNull { it.cap } + CallLevel.NORMAL).min()
        return Call(CallStatus.OK, level, select(level, caps, null, false, null, null), signs, CallBasis.CHECKIN)
    }

    /** [signs] is a seam for tests: a sign the dashboard cannot produce today (WORSE without a value) must still cap. */
    internal fun decide(input: CallInput, signs: List<RecoverySign>): Call {
        val caps = capReasons(input, signs)
        // ADR 0020: the week can lower a call but never makes one out of nothing, so it does not count for the base.
        val otherCaps = caps.filterNot { it is CallReason.WeekCareful }
        val readiness = input.dashboard.readiness
        val score = readiness.score
        val band = readiness.band
        val ok = if (readiness.status == ReadinessStatus.OK && score != null && band != null) score to band else null

        val base: CallLevel = when {
            ok != null -> baseOf(ok.second)
            signs.any { it.verdict != SignVerdict.NO_DATA } || otherCaps.isNotEmpty() -> CallLevel.NORMAL
            else -> return Call(CallStatus.INSUFFICIENT_DATA, null, emptyList(), signs)
        }
        // The sign cap comes from the signs themselves: a WORSE sign without value/usual/delta (no reason to show)
        // still caps, it is never silently dropped.
        val level = (caps.mapNotNull { it.cap } + listOfNotNull(signCap(signs)) + base).min()

        val readinessReason = ok?.let { (s, b) ->
            if (base == level && base != CallLevel.GO) {
                CallReason.Readiness(s, b, ReasonEffect.LIMITS, base)
            } else {
                CallReason.Readiness(s, b, ReasonEffect.SUPPORTS, null)
            }
        }
        val allInLine = signs.none { it.verdict == SignVerdict.WORSE } &&
            signs.count { it.verdict != SignVerdict.NO_DATA } >= 3

        val restPaidOff = restPaidOff(input, ok, signs)
        // ADR 0020: WEEK_FITTER only next to NORMAL or GO, never at EASY or REST.
        val weekFitter = input.week?.takeIf { it.settled == WeekVerdict.FITTER && !it.early && level >= CallLevel.NORMAL }
            ?.let { CallReason.WeekFitter(it.fitter.take(MAX_WEEK_SIGNALS)) }
        return Call(CallStatus.OK, level, select(level, caps, readinessReason, allInLine, restPaidOff, weekFitter), signs)
    }

    /** ADR 0011 section 3. Yesterday's readiness was TAKE_IT_EASY, yesterday was light, today is READY/MODERATE with no WORSE sign. */
    private fun restPaidOff(input: CallInput, today: Pair<Int, ReadinessBand>?, signs: List<RecoverySign>): CallReason.RestPaidOff? {
        val yesterdayBand = input.yesterdayReadinessBand
        if (yesterdayBand != ReadinessBand.TAKE_IT_EASY || today == null) return null
        if (today.second == ReadinessBand.TAKE_IT_EASY || signs.any { it.verdict == SignVerdict.WORSE }) return null
        if (!input.yesterday.all { isLight(it) }) return null
        return CallReason.RestPaidOff(yesterdayBand, today.first, today.second)
    }

    private fun isLight(a: YesterdayActivity): Boolean {
        val aerobic = a.aerobicTrainingEffect ?: return false // unknown counts as not light
        return aerobic < LIGHT_AEROBIC_EFFECT && (a.anaerobicTrainingEffect ?: 0.0) < LIGHT_ANAEROBIC_EFFECT
    }

    /** One WORSE sign caps at NORMAL, two or more at EASY; null without a WORSE sign. */
    private fun signCap(signs: List<RecoverySign>): CallLevel? {
        val worse = signs.count { it.verdict == SignVerdict.WORSE }
        return when {
            worse >= 2 -> CallLevel.EASY
            worse == 1 -> CallLevel.NORMAL
            else -> null
        }
    }

    private fun baseOf(band: ReadinessBand) = when (band) {
        ReadinessBand.READY -> CallLevel.GO
        ReadinessBand.MODERATE -> CallLevel.NORMAL
        ReadinessBand.TAKE_IT_EASY -> CallLevel.EASY
    }

    /** Cap reasons in priority order (5.4, ADR 0020): COMPLAINT (worst first), SIGN_WORSE, LOAD_HIGH, WEEK_CAREFUL, ENERGY_LOW, HARD_YESTERDAY. */
    private fun capReasons(input: CallInput, signs: List<RecoverySign>): List<CallReason> {
        val out = complaintReasons(input).toMutableList()

        val signCap = signCap(signs)
        if (signCap != null) {
            signs.filter { it.verdict == SignVerdict.WORSE }.forEach { s ->
                val value = s.value
                val usual = s.usual
                val delta = s.delta
                // The reason needs its values to be shown; the cap itself does not (see decide).
                if (value != null && usual != null && delta != null) out += CallReason.SignWorse(s.metric, value, usual, delta, signCap)
            }
        }

        val ratio = input.dashboard.load.ratio
        if (ratio != null && ratio > ReadinessModel.SAFE_LOAD_MAX) out += CallReason.LoadHigh(ratio, CallLevel.EASY)

        input.week?.takeIf { it.effective == WeekVerdict.WATCH }
            ?.let { out += CallReason.WeekCareful(it.early, it.careful.take(MAX_WEEK_SIGNALS)) }

        energyReason(input.energy)?.let { out += it }

        input.yesterday
            .firstOrNull { isHard(it) }
            ?.let {
                out += CallReason.HardYesterday(it.id, it.typeKey, it.aerobicTrainingEffect, it.anaerobicTrainingEffect, CallLevel.NORMAL)
            }
        return out
    }

    /** COMPLAINT reasons, worst first (kind, then severity, then part). */
    private fun complaintReasons(input: CallInput): List<CallReason> = input.openParts
        .mapNotNull { part -> complaintCap(part, part.part in input.worsenedToday)?.let { part to it } }
        .sortedWith(
            compareByDescending<Pair<OpenPart, CallLevel>> { it.first.kind }
                .thenByDescending { it.first.severity }
                .thenBy { it.first.part.ordinal },
        )
        .map { (p, cap) -> CallReason.Complaint(p.part, p.kind, p.severity, p.since, p.trend, cap) }

    private fun energyReason(energy: Int?): CallReason? = when (energy) {
        1 -> CallReason.EnergyLow(1, CallLevel.EASY)
        2 -> CallReason.EnergyLow(2, CallLevel.NORMAL)
        else -> null
    }

    private fun isHard(a: YesterdayActivity) =
        (a.aerobicTrainingEffect ?: 0.0) >= HARD_AEROBIC_EFFECT || (a.anaerobicTrainingEffect ?: 0.0) >= HARD_ANAEROBIC_EFFECT

    private fun complaintCap(part: OpenPart, worsenedToday: Boolean): CallLevel? {
        val bySeverity = when {
            part.kind == BodyKind.PAIN && part.severity == BodySeverity.BAD -> CallLevel.REST
            part.kind == BodyKind.PAIN && part.severity == BodySeverity.MODERATE -> CallLevel.EASY
            part.severity == BodySeverity.BAD -> CallLevel.EASY
            part.severity == BodySeverity.MODERATE -> CallLevel.NORMAL
            else -> null
        }
        val byAnswer = if (worsenedToday) CallLevel.EASY else null
        return listOfNotNull(bySeverity, byAnswer).minOrNull()
    }

    /** 5.4: limiting-the-final-level first, other LIMITS, then SUPPORTS; first 2, third is READINESS when available. */
    private fun select(
        level: CallLevel,
        caps: List<CallReason>,
        readinessReason: CallReason.Readiness?,
        allInLine: Boolean,
        restPaidOff: CallReason.RestPaidOff?,
        weekFitter: CallReason.WeekFitter?,
    ): List<CallReason> {
        // B13: a SUPPORTS reason never contradicts the level, so at REST there is none.
        val readiness = readinessReason?.takeUnless { level == CallLevel.REST && it.effect == ReasonEffect.SUPPORTS }
        val limits = caps + listOfNotNull(readiness?.takeIf { it.effect == ReasonEffect.LIMITS })
        // `limits` is already in priority order (READINESS last); a stable partition keeps it.
        val (binding, other) = limits.partition { it.cap == level }
        val supports = listOfNotNull(restPaidOff?.takeIf { level != CallLevel.REST }, CallReason.AllInLine.takeIf { allInLine && level != CallLevel.REST }, weekFitter, readiness?.takeIf { it.effect == ReasonEffect.SUPPORTS })
        val ordered = binding + other + supports

        val picked = ordered.take(2).toMutableList()
        if (readiness != null && readiness !in picked) {
            picked += readiness
        } else {
            ordered.firstOrNull { it !in picked }?.let { picked += it }
        }
        return picked
    }
}
