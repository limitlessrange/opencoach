package dev.opencoach.core.status

import dev.opencoach.core.body.Spot
import dev.opencoach.core.call.Call
import dev.opencoach.core.call.CallBasis
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.call.CallReason
import dev.opencoach.core.call.ReasonEffect
import dev.opencoach.core.checkin.Tier
import dev.opencoach.core.checkin.YouVsGarmin
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.model.Availability
import dev.opencoach.core.model.AvailabilityStatus
import dev.opencoach.core.recovery.RecoveryState

/**
 * ADR 0014 S8 (system.md §9.2): the one place the verdict's lead is decided, so the first sentence always uses the lead
 * domain's own word. Clients never derive it.
 */
object VerdictLead {
    /** The domain states the lead can name. */
    data class Domains(
        val recovery: RecoveryState?,
        val recoveryAvailability: Availability,
        val sleepStress: SleepStressState?,
        val performing: PerformingState?,
        val spots: List<Spot>,
        /** RECOVERY's "nog bezig met {zaterdag}": the newest HARD session of the last two days, else null. */
        val session: LeadSession?,
        val sleepStressAvailability: Availability = Availability.OK,
        val performingAvailability: Availability = Availability.OK,
    )

    /**
     * ADR 0033 E26: a CHECKIN call (no Garmin) is led only by its own LIMITS reasons (COMPLAINT → BODY with its spot, ENERGY_LOW → FEEL LOW),
     * else NONE; never NIGHT_PENDING, LEARNING, RECOVERY, SLEEP_STRESS or PERFORMING, since no night or measurement ever arrives without a key.
     * A GARMIN call is unchanged.
     */
    fun lead(night: NightStatus, call: Call, d: Domains): Lead {
        if (call.basis == CallBasis.CHECKIN) return checkinLead(call, d)
        if (night == NightStatus.PENDING) return Lead(LeadDomain.NIGHT_PENDING, null, null, null)
        for (reason in call.reasons) {
            if (reason.effect != ReasonEffect.LIMITS) continue
            // S8a (widened): a RECOVERY / SLEEP_STRESS / PERFORMING reason qualifies only with a word (state non-null),
            // so LEARNING, NO_DATA and NOT_IN_YET never lead with an empty word.
            qualify(reason, d)?.takeUnless { it.domain in ANSWERS && it.state == null }?.let { return it }
        }
        return when {
            d.recoveryAvailability.status == AvailabilityStatus.LEARNING -> Lead(LeadDomain.LEARNING, null, null, null)
            d.recovery != null -> recovery(d)
            d.sleepStress != null -> Lead(LeadDomain.SLEEP_STRESS, d.sleepStress, null, null)
            else -> Lead(LeadDomain.NONE, null, null, null)
        }
    }

    private fun checkinLead(call: Call, d: Domains): Lead {
        for (reason in call.reasons) {
            if (reason.effect != ReasonEffect.LIMITS) continue
            if (reason is CallReason.Complaint || reason is CallReason.EnergyLow) qualify(reason, d)?.let { return it }
        }
        return Lead(LeadDomain.NONE, null, null, null)
    }

    private val ANSWERS = setOf(LeadDomain.RECOVERY, LeadDomain.SLEEP_STRESS, LeadDomain.PERFORMING)

    /** S8b: the "nog bezig met {zaterdag}" session only while still recovering. */
    private fun recovery(d: Domains) = Lead(
        LeadDomain.RECOVERY, d.recovery, null,
        d.session.takeIf { d.recovery == RecoveryState.IN_PROGRESS || d.recovery == RecoveryState.BEHIND },
    )

    private val RECOVERY_METRICS = setOf(EffectMetric.HRV, EffectMetric.RESTING_HR, EffectMetric.BODY_BATTERY_AT_WAKE)

    /** The §4 table: the lead for [reason] when its domain agrees, else null (walk on). */
    private fun qualify(reason: CallReason, d: Domains): Lead? = when (reason) {
        is CallReason.Complaint -> Lead(LeadDomain.BODY, d.spots.firstOrNull { it.part == reason.part }?.healingState, reason.part, null)
        is CallReason.SignWorse ->
            if (reason.metric in RECOVERY_METRICS) recovery(d) else Lead(LeadDomain.SLEEP_STRESS, d.sleepStress, null, null)
        is CallReason.LoadHigh ->
            d.performing?.takeIf { it == PerformingState.BUILDING || it == PerformingState.MUCH_MORE }
                ?.let { Lead(LeadDomain.PERFORMING, it, null, null) }
        is CallReason.EnergyLow -> Lead(LeadDomain.FEEL, FeelState.LOW, null, null)
        is CallReason.HardYesterday ->
            recovery(d).takeIf { d.recovery == RecoveryState.IN_PROGRESS || d.recovery == RecoveryState.BEHIND }
        is CallReason.Readiness -> when {
            d.recovery != null && d.recovery != RecoveryState.RECOVERED -> recovery(d)
            d.sleepStress != null && d.sleepStress != SleepStressState.GOOD -> Lead(LeadDomain.SLEEP_STRESS, d.sleepStress, null, null)
            else -> null
        }
        // ADR 0020 W4: the week sentence belongs to Presteren, never to the lead.
        is CallReason.RestPaidOff, CallReason.AllInLine, is CallReason.WeekCareful, is CallReason.WeekFitter -> null
    }

    /** ADR 0014 S8: REST 1, EASY 2, NORMAL 3, GO 4. */
    fun step(level: CallLevel?): Int? = level?.let { it.ordinal + 1 }
}

/** ADR 0014 S9 (amended 2026-11-23): the first 2 LIMITS reasons without READINESS; SUPPORTS reasons never appear. */
object Because {
    const val MAX = 2

    fun of(call: Call): List<CallReason> =
        call.reasons.filter { it.effect == ReasonEffect.LIMITS && it !is CallReason.Readiness }.take(MAX)
}

/** ADR 0014 S10: the feeling against the advice (never changes the call, ADR 0009 B6). */
object DisagreementRule {
    fun callTier(level: CallLevel): Tier = when (level) {
        CallLevel.REST, CallLevel.EASY -> Tier.LOW
        CallLevel.NORMAL -> Tier.MID
        CallLevel.GO -> Tier.HIGH
    }

    /**
     * Null without energy today; FEEL_LOWER when an ENERGY_LOW reason set the final level; FEEL_HIGHER two tiers above.
     * ADR 0033 E26: null for a CHECKIN call, whose level the energy itself made (there are no numbers to disagree with).
     */
    fun of(energy: Int?, call: Call): Disagreement? {
        if (energy == null || call.basis == CallBasis.CHECKIN) return null
        val level = call.level ?: return Disagreement.NONE
        if (call.reasons.any { it is CallReason.EnergyLow && it.cap == level }) return Disagreement.FEEL_LOWER
        val gap = YouVsGarmin.energyTier(energy).ordinal - callTier(level).ordinal
        return if (gap >= 2) Disagreement.FEEL_HIGHER else Disagreement.NONE
    }
}
