package dev.opencoach.core.status

import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.HealingState
import dev.opencoach.core.body.Spot
import dev.opencoach.core.model.Availability
import dev.opencoach.core.model.AvailabilityUnit
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.PainPatterns
import dev.opencoach.core.body.PartHeadline
import dev.opencoach.core.body.PartPatterns
import dev.opencoach.core.call.Call
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.call.CallReason
import dev.opencoach.core.call.CallStatus
import dev.opencoach.core.call.ReasonEffect
import dev.opencoach.core.dashboard.ReadinessBand
import dev.opencoach.core.fitness.WeekSignal
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.recovery.RecoveryState
import dev.opencoach.core.workout.Intensity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

class VerdictLeadTest {
    private val day = LocalDate.of(2026, 11, 22)
    private val session = LeadSession(7, "basketball", day.minusDays(1))

    private fun spot(part: BodyPart, state: HealingState) = Spot(
        part, BodyKind.STIFF, BodySeverity.MODERATE, BodySeverity.MODERATE, day, 1, day, null, state, null, 0, false, emptyList(), emptyList(),
    )

    private fun domains(
        recovery: RecoveryState? = RecoveryState.RECOVERED,
        availability: Availability = Availability.OK,
        sleep: SleepStressState? = SleepStressState.GOOD,
        performing: PerformingState? = PerformingState.HOLDING,
        spots: List<Spot> = emptyList(),
    ) = VerdictLead.Domains(recovery, availability, sleep, performing, spots, session)

    private fun call(vararg reasons: CallReason, level: CallLevel = CallLevel.EASY) = Call(CallStatus.OK, level, reasons.toList(), emptyList())

    private val complaint = CallReason.Complaint(BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE, day, null, CallLevel.NORMAL)
    private fun signWorse(m: EffectMetric) = CallReason.SignWorse(m, 40, 50.0, -10.0, CallLevel.NORMAL)
    private val loadHigh = CallReason.LoadHigh(1.5, CallLevel.EASY)
    private val energyLow = CallReason.EnergyLow(1, CallLevel.EASY)
    private val hardYesterday = CallReason.HardYesterday(7, "basketball", 4.2, 2.0, CallLevel.NORMAL)
    private val readinessLimits = CallReason.Readiness(55, ReadinessBand.MODERATE, ReasonEffect.LIMITS, CallLevel.NORMAL)

    private val weekCareful = CallReason.WeekCareful(false, listOf(WeekSignal.LOAD))
    private val weekFitter = CallReason.WeekFitter(listOf(WeekSignal.HRV))

    @Test
    fun `W4 WEEK_CAREFUL as the first reason never leads, the next reason does`() {
        val next = VerdictLead.lead(NightStatus.IN, call(weekCareful, signWorse(EffectMetric.HRV), level = CallLevel.NORMAL), domains(recovery = RecoveryState.IN_PROGRESS))
        assertThat(next).isEqualTo(Lead(LeadDomain.RECOVERY, RecoveryState.IN_PROGRESS, null, session))

        val fallback = VerdictLead.lead(NightStatus.IN, call(weekCareful, level = CallLevel.NORMAL), domains(recovery = RecoveryState.RECOVERED))
        assertThat(fallback).isEqualTo(Lead(LeadDomain.RECOVERY, RecoveryState.RECOVERED, null, null))
    }

    @Test
    fun `W4 WEEK_FITTER as the first reason never leads, the fallback names the recovery or sleep word`() {
        val fallback = VerdictLead.lead(NightStatus.IN, call(weekFitter, level = CallLevel.GO), domains(recovery = null, sleep = SleepStressState.GOOD))
        assertThat(fallback).isEqualTo(Lead(LeadDomain.SLEEP_STRESS, SleepStressState.GOOD, null, null))

        val none = VerdictLead.lead(NightStatus.IN, call(weekFitter, level = CallLevel.GO), domains(recovery = null, sleep = null))
        assertThat(none.domain).isEqualTo(LeadDomain.NONE)
    }

    @Test
    fun `a pending night leads before any reason`() {
        assertThat(VerdictLead.lead(NightStatus.PENDING, call(complaint), domains()).domain).isEqualTo(LeadDomain.NIGHT_PENDING)
    }

    @Test
    fun `COMPLAINT leads with the spot's healing state and part`() {
        val lead = VerdictLead.lead(NightStatus.IN, call(complaint), domains(spots = listOf(spot(BodyPart.LOWER_BACK, HealingState.WORSE))))
        assertThat(lead).isEqualTo(Lead(LeadDomain.BODY, HealingState.WORSE, BodyPart.LOWER_BACK, null))
    }

    @Test
    fun `SIGN_WORSE leads recovery or sleep by its metric, always`() {
        val rec = VerdictLead.lead(NightStatus.IN, call(signWorse(EffectMetric.HRV)), domains(recovery = RecoveryState.IN_PROGRESS))
        assertThat(rec).isEqualTo(Lead(LeadDomain.RECOVERY, RecoveryState.IN_PROGRESS, null, session))
        val sleep = VerdictLead.lead(NightStatus.IN, call(signWorse(EffectMetric.SLEEP_DURATION)), domains(sleep = SleepStressState.NEARLY_ENOUGH))
        assertThat(sleep).isEqualTo(Lead(LeadDomain.SLEEP_STRESS, SleepStressState.NEARLY_ENOUGH, null, null))
    }

    @Test
    fun `LOAD_HIGH leads only when performing says more than normal`() {
        assertThat(VerdictLead.lead(NightStatus.IN, call(loadHigh), domains(performing = PerformingState.MUCH_MORE)))
            .isEqualTo(Lead(LeadDomain.PERFORMING, PerformingState.MUCH_MORE, null, null))
        assertThat(VerdictLead.lead(NightStatus.IN, call(loadHigh), domains(performing = PerformingState.BUILDING)).domain).isEqualTo(LeadDomain.PERFORMING)
        // skipped: falls back to RECOVERY
        assertThat(VerdictLead.lead(NightStatus.IN, call(loadHigh), domains(performing = PerformingState.HOLDING)).domain).isEqualTo(LeadDomain.RECOVERY)
    }

    @Test
    fun `ENERGY_LOW leads FEEL with LOW`() {
        assertThat(VerdictLead.lead(NightStatus.IN, call(energyLow), domains())).isEqualTo(Lead(LeadDomain.FEEL, FeelState.LOW, null, null))
    }

    @Test
    fun `HARD_YESTERDAY leads recovery only while not recovered`() {
        assertThat(VerdictLead.lead(NightStatus.IN, call(hardYesterday), domains(recovery = RecoveryState.BEHIND)))
            .isEqualTo(Lead(LeadDomain.RECOVERY, RecoveryState.BEHIND, null, session))
        // skipped, then the next qualifying reason leads
        assertThat(VerdictLead.lead(NightStatus.IN, call(hardYesterday, energyLow), domains()).domain).isEqualTo(LeadDomain.FEEL)
    }

    @Test
    fun `READINESS leads recovery, else sleep, else is skipped`() {
        assertThat(VerdictLead.lead(NightStatus.IN, call(readinessLimits), domains(recovery = RecoveryState.IN_PROGRESS, sleep = SleepStressState.SHORT)).domain)
            .isEqualTo(LeadDomain.RECOVERY)
        assertThat(VerdictLead.lead(NightStatus.IN, call(readinessLimits), domains(sleep = SleepStressState.SHORT)))
            .isEqualTo(Lead(LeadDomain.SLEEP_STRESS, SleepStressState.SHORT, null, null))
        val skipped = VerdictLead.lead(NightStatus.IN, call(readinessLimits), domains(recovery = null, sleep = SleepStressState.GOOD))
        assertThat(skipped).isEqualTo(Lead(LeadDomain.SLEEP_STRESS, SleepStressState.GOOD, null, null))
    }

    @Test
    fun `SUPPORTS reasons never lead`() {
        val supports = CallReason.Readiness(80, ReadinessBand.READY, ReasonEffect.SUPPORTS, null)
        assertThat(VerdictLead.lead(NightStatus.IN, call(CallReason.AllInLine, supports, level = CallLevel.GO), domains()))
            .isEqualTo(Lead(LeadDomain.RECOVERY, RecoveryState.RECOVERED, null, null)) // S8b: no session once recovered
    }

    @Test
    fun `without a qualifying reason the fallbacks are LEARNING, RECOVERY, SLEEP_STRESS, NONE`() {
        val learning = Availability.learning(5, 14, AvailabilityUnit.NIGHTS)
        assertThat(VerdictLead.lead(NightStatus.IN, call(), domains(recovery = null, availability = learning)).domain).isEqualTo(LeadDomain.LEARNING)
        assertThat(VerdictLead.lead(NightStatus.IN, call(), domains(recovery = RecoveryState.RECOVERED)).domain).isEqualTo(LeadDomain.RECOVERY)
        assertThat(VerdictLead.lead(NightStatus.IN, call(), domains(recovery = null, availability = Availability.NO_DATA)).domain).isEqualTo(LeadDomain.SLEEP_STRESS)
        assertThat(VerdictLead.lead(NightStatus.MISSING, call(), domains(recovery = null, availability = Availability.NO_DATA, sleep = null)).domain)
            .isEqualTo(LeadDomain.NONE)
    }

    @Test
    fun `S8a a reason whose domain is LEARNING does not qualify and falls through to LEARNING`() {
        val learning = Availability.learning(0, 14, AvailabilityUnit.NIGHTS)
        val lead = VerdictLead.lead(NightStatus.IN, call(signWorse(EffectMetric.HRV)), domains(recovery = null, availability = learning))
        assertThat(lead).isEqualTo(Lead(LeadDomain.LEARNING, null, null, null))
        // the walk goes on to the next reason whose domain has a word
        val sleepLearning = VerdictLead.Domains(
            RecoveryState.RECOVERED, Availability.OK, null, PerformingState.MUCH_MORE, emptyList(), session,
            sleepStressAvailability = Availability.learning(9, 14, AvailabilityUnit.NIGHTS),
        )
        assertThat(VerdictLead.lead(NightStatus.IN, call(signWorse(EffectMetric.SLEEP_SCORE), loadHigh), sleepLearning).domain).isEqualTo(LeadDomain.PERFORMING)
        val performingLearning = sleepLearning.copy(sleepStressAvailability = Availability.OK, sleepStress = SleepStressState.GOOD, performing = null,
            performingAvailability = Availability.learning(5, 28, AvailabilityUnit.DAYS))
        assertThat(VerdictLead.lead(NightStatus.IN, call(loadHigh), performingLearning).domain).isEqualTo(LeadDomain.RECOVERY)
    }

    @Test
    fun `S8a widened a missing night with a resting HR SIGN_WORSE never leads RECOVERY with an empty word`() {
        val missing = VerdictLead.Domains(null, Availability.NO_DATA, null, null, emptyList(), session, Availability.NO_DATA, Availability.OK)
        val lead = VerdictLead.lead(NightStatus.MISSING, call(signWorse(EffectMetric.RESTING_HR)), missing)
        assertThat(lead).isEqualTo(Lead(LeadDomain.NONE, null, null, null))
        // NOT_IN_YET has no word either; a sleep reason falls through to the next domain with one
        val notIn = missing.copy(recoveryAvailability = Availability.NOT_IN_YET, sleepStressAvailability = Availability.NOT_IN_YET, performing = PerformingState.BUILDING)
        assertThat(VerdictLead.lead(NightStatus.MISSING, call(signWorse(EffectMetric.SLEEP_SCORE), loadHigh), notIn))
            .isEqualTo(Lead(LeadDomain.PERFORMING, PerformingState.BUILDING, null, null))
    }

    @Test
    fun `S8b the session is served only while recovery is in progress or behind`() {
        val reason = call(signWorse(EffectMetric.HRV))
        assertThat(VerdictLead.lead(NightStatus.IN, reason, domains(recovery = RecoveryState.IN_PROGRESS)).session).isEqualTo(session)
        assertThat(VerdictLead.lead(NightStatus.IN, reason, domains(recovery = RecoveryState.BEHIND)).session).isEqualTo(session)
        assertThat(VerdictLead.lead(NightStatus.IN, reason, domains(recovery = RecoveryState.RECOVERED)).session).isNull()
        assertThat(VerdictLead.lead(NightStatus.IN, call(), domains(recovery = RecoveryState.RECOVERED)).session).isNull()
    }

    @Test
    fun `S8a COMPLAINT and ENERGY_LOW still lead while every answer is learning`() {
        val learning = Availability.learning(0, 14, AvailabilityUnit.NIGHTS)
        val all = VerdictLead.Domains(
            null, learning, null, null, listOf(spot(BodyPart.LOWER_BACK, HealingState.NEW)), session,
            sleepStressAvailability = learning, performingAvailability = Availability.learning(5, 28, AvailabilityUnit.DAYS),
        )
        assertThat(VerdictLead.lead(NightStatus.IN, call(complaint), all).domain).isEqualTo(LeadDomain.BODY)
        assertThat(VerdictLead.lead(NightStatus.IN, call(energyLow), all).domain).isEqualTo(LeadDomain.FEEL)
    }

    @Test
    fun `S9 because holds the first two LIMITS reasons without READINESS and never a SUPPORTS reason`() {
        val supports = CallReason.Readiness(80, ReadinessBand.READY, ReasonEffect.SUPPORTS, null)
        assertThat(Because.of(call(CallReason.AllInLine, supports, level = CallLevel.GO))).isEmpty()
        assertThat(Because.of(call(complaint, readinessLimits, CallReason.AllInLine, level = CallLevel.NORMAL))).containsExactly(complaint)
        assertThat(Because.of(call(complaint, energyLow, hardYesterday))).containsExactly(complaint, energyLow)
        assertThat(Because.of(call(readinessLimits, energyLow, level = CallLevel.NORMAL))).containsExactly(energyLow)
    }

    @Test
    fun `step follows the level`() {
        assertThat(CallLevel.entries.map { VerdictLead.step(it) }).containsExactly(1, 2, 3, 4)
        assertThat(VerdictLead.step(null)).isNull()
    }
}

class FitsTest {
    private val today = LocalDate.of(2026, 11, 22)

    private fun sessions() = listOf(
        session(1, "2026-11-01T07:00", "yoga", aerobic = 1.0, anaerobic = 0.0),
        session(2, "2026-11-08T07:00", "yoga", aerobic = 1.5, anaerobic = 0.0),
        session(3, "2026-11-15T07:00", "yoga", aerobic = 1.2, anaerobic = 0.0),
        session(4, "2026-11-02T19:00", "basketball", aerobic = 3.5, anaerobic = 2.5),
        session(5, "2026-11-09T19:00", "basketball", aerobic = 3.8, anaerobic = 2.0),
        session(6, "2026-11-03T08:00", "running", aerobic = 2.5, anaerobic = 0.5),
        session(7, "2026-11-10T08:00", "running", aerobic = 2.7, anaerobic = 0.5),
        session(8, "2026-11-11T08:00", "golf", aerobic = 1.0),
        session(9, "2026-09-01T08:00", "rowing"), session(10, "2026-09-02T08:00", "rowing"), // outside 56 days
    )

    private fun call(level: CallLevel?) = Call(if (level == null) CallStatus.INSUFFICIENT_DATA else CallStatus.OK, level, emptyList(), emptyList())
    private val noPatterns = PainPatterns(5, emptyList())

    @Test
    fun `sport list needs two sessions in 56 days and takes median intensities`() {
        assertThat(Fits.sportTypes(today, sessions()).associate { it.typeKey to it.intensity })
            .isEqualTo(mapOf("yoga" to Intensity.LIGHT, "basketball" to Intensity.HARD, "running" to Intensity.MODERATE))
    }

    @Test
    fun `by level`() {
        val go = Fits.of(today, sessions(), call(CallLevel.GO), emptyList(), noPatterns)
        assertThat(go.ok.map { it.typeKey }).containsExactly("yoga", "basketball", "running")
        assertThat(go.avoid).isEmpty()
        val easy = Fits.of(today, sessions(), call(CallLevel.EASY), emptyList(), noPatterns)
        assertThat(easy.ok.map { it.typeKey }).containsExactly("yoga")
        assertThat(easy.avoid).containsExactly(FitAvoid("basketball", Intensity.HARD, AvoidBecause.LEVEL, null, null))
        val rest = Fits.of(today, sessions(), call(CallLevel.REST), emptyList(), noPatterns)
        assertThat(rest.ok).isEmpty()
        assertThat(rest.avoid.map { it.typeKey }).containsExactly("basketball", "running")
        val none = Fits.of(today, sessions(), call(null), emptyList(), noPatterns)
        assertThat(none.ok).isEmpty()
        assertThat(none.avoid).isEmpty()
    }

    @Test
    fun `an open spot's worse pattern is avoided with its part and kind, first, and removed from ok`() {
        val spot = Spot(
            BodyPart.GASTROCNEMIUS_RIGHT, BodyKind.STIFF, BodySeverity.MILD, BodySeverity.MODERATE, today, 1, today, null,
            HealingState.NEW, null, 0, false, emptyList(), emptyList(),
        )
        val patterns = PainPatterns(5, listOf(PartPatterns(BodyPart.GASTROCNEMIUS_RIGHT, true, 6, PartHeadline("running", null), emptyList())))
        val go = Fits.of(today, sessions(), call(CallLevel.GO), listOf(spot), patterns)
        assertThat(go.ok.map { it.typeKey }).containsExactly("yoga", "basketball")
        assertThat(go.avoid).containsExactly(FitAvoid("running", Intensity.MODERATE, AvoidBecause.PATTERN, BodyPart.GASTROCNEMIUS_RIGHT, BodyKind.STIFF))
        // S13a: without a call, no advice at all, PATTERN avoids included
        val insufficient = Fits.of(today, sessions(), call(null), listOf(spot), patterns)
        assertThat(insufficient).isEqualTo(FitsResult(emptyList(), emptyList()))
        // NO_WORKOUT and journal headlines are never sport types
        val other = PainPatterns(5, listOf(PartPatterns(BodyPart.GASTROCNEMIUS_RIGHT, true, 6, PartHeadline(PainPatterns.NO_WORKOUT, null), emptyList())))
        assertThat(Fits.of(today, sessions(), call(CallLevel.GO), listOf(spot), other).avoid).isEmpty()
    }
}
