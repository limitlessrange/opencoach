package dev.opencoach.core.status

import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.HealingState
import dev.opencoach.core.body.Spot
import dev.opencoach.core.model.Availability
import dev.opencoach.core.model.AvailabilityUnit
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.call.Call
import dev.opencoach.core.call.CallBasis
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.call.CallReason
import dev.opencoach.core.call.CallStatus
import dev.opencoach.core.recovery.RecoveryState
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

/**
 * ADR 0033 ruling E26: around a CHECKIN call (no Garmin) the verdict has no disagreement and its lead comes only from the call's own LIMITS
 * reasons (COMPLAINT → BODY with its spot, ENERGY_LOW → FEEL LOW), else NONE; never NIGHT_PENDING, LEARNING, RECOVERY, SLEEP_STRESS or
 * PERFORMING. The same calls with basis GARMIN keep the rules of ADR 0014 S8 and S10 unchanged.
 */
class CheckinVerdictTest {
    private val day = LocalDate.of(2026, 12, 5)
    private val session = LeadSession(7, "basketball", day.minusDays(1))

    /** Every domain wants to lead: a pending night, recovery still learning, a sleep word and a performing word, and a spot. */
    private val loud = VerdictLead.Domains(
        RecoveryState.IN_PROGRESS, Availability.learning(2, 5, AvailabilityUnit.NIGHTS), SleepStressState.SHORT, PerformingState.BUILDING,
        listOf(
            Spot(BodyPart.KNEE_LEFT, BodyKind.PAIN, BodySeverity.BAD, BodySeverity.BAD, day, 1, day, null, HealingState.NEW, null, 0, false, emptyList(), emptyList()),
        ),
        session,
    )

    private val energy1 = CallReason.EnergyLow(1, CallLevel.EASY)
    private val energy2 = CallReason.EnergyLow(2, CallLevel.NORMAL)
    private val painBad = CallReason.Complaint(BodyPart.KNEE_LEFT, BodyKind.PAIN, BodySeverity.BAD, day, null, CallLevel.REST)

    private fun call(level: CallLevel?, vararg reasons: CallReason, basis: CallBasis = CallBasis.CHECKIN) =
        Call(if (level == null) CallStatus.INSUFFICIENT_DATA else CallStatus.OK, level, reasons.toList(), emptyList(), basis)

    @Test
    fun `energy 1, the CHECKIN call EASY with ENERGY_LOW, has no disagreement and leads FEEL LOW, even with a pending night`() {
        val c = call(CallLevel.EASY, energy1)

        assertThat(DisagreementRule.of(1, c)).isNull()
        assertThat(VerdictLead.lead(NightStatus.PENDING, c, loud)).isEqualTo(Lead(LeadDomain.FEEL, FeelState.LOW, null, null))
    }

    @Test
    fun `energy 2, the CHECKIN call NORMAL with ENERGY_LOW, has no disagreement and leads FEEL LOW`() {
        val c = call(CallLevel.NORMAL, energy2)

        assertThat(DisagreementRule.of(2, c)).isNull()
        assertThat(VerdictLead.lead(NightStatus.MISSING, c, loud)).isEqualTo(Lead(LeadDomain.FEEL, FeelState.LOW, null, null))
    }

    @Test
    fun `PAIN with BAD, the CHECKIN call REST with COMPLAINT, has no disagreement and leads BODY with its spot`() {
        val c = call(CallLevel.REST, painBad)

        assertThat(DisagreementRule.of(5, c)).isNull()
        assertThat(VerdictLead.lead(NightStatus.PENDING, c, loud)).isEqualTo(Lead(LeadDomain.BODY, HealingState.NEW, BodyPart.KNEE_LEFT, null))
    }

    @Test
    fun `a CHECKIN call without a reason leads NONE, never a night, learning or a Garmin domain, and has no disagreement`() {
        for (night in NightStatus.entries) {
            assertThat(VerdictLead.lead(night, call(CallLevel.NORMAL), loud).domain).describedAs("night $night").isEqualTo(LeadDomain.NONE)
            assertThat(VerdictLead.lead(night, call(null), loud).domain).isEqualTo(LeadDomain.NONE)
        }
        assertThat(DisagreementRule.of(5, call(CallLevel.NORMAL))).isNull()
        assertThat(DisagreementRule.of(null, call(null))).isNull()
    }

    @Test
    fun `the same calls with basis GARMIN keep S8 and S10 unchanged`() {
        assertThat(DisagreementRule.of(1, call(CallLevel.EASY, energy1, basis = CallBasis.GARMIN))).isEqualTo(Disagreement.FEEL_LOWER)
        assertThat(DisagreementRule.of(5, call(CallLevel.EASY, basis = CallBasis.GARMIN))).isEqualTo(Disagreement.FEEL_HIGHER)
        assertThat(DisagreementRule.of(3, call(CallLevel.NORMAL, basis = CallBasis.GARMIN))).isEqualTo(Disagreement.NONE)
        assertThat(VerdictLead.lead(NightStatus.PENDING, call(CallLevel.EASY, energy1, basis = CallBasis.GARMIN), loud).domain).isEqualTo(LeadDomain.NIGHT_PENDING)
        assertThat(VerdictLead.lead(NightStatus.IN, call(CallLevel.NORMAL, basis = CallBasis.GARMIN), loud).domain).isEqualTo(LeadDomain.LEARNING)
        assertThat(VerdictLead.lead(NightStatus.IN, call(CallLevel.EASY, energy1, basis = CallBasis.GARMIN), loud)).isEqualTo(Lead(LeadDomain.FEEL, FeelState.LOW, null, null))
    }
}
