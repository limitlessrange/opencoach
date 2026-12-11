package dev.garmincoach.core.call

import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.dashboard.ReadinessBand
import dev.garmincoach.core.fitness.WeekCall
import dev.garmincoach.core.fitness.WeekSignal
import dev.garmincoach.core.fitness.WeekVerdict
import dev.garmincoach.core.insights.EffectMetric
import dev.garmincoach.core.status.Because
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0020 section 4: WEEK_CAREFUL (LIMITS, cap NORMAL) and WEEK_FITTER (SUPPORTS) in today's call. */
class TodayCallWeekTest {
    private val signals = listOf(WeekSignal.LOAD, WeekSignal.RESTING_HR)
    private val watch = WeekCall(WeekVerdict.WATCH, WeekVerdict.WATCH, false, signals, emptyList())
    private val early = WeekCall(WeekVerdict.WATCH, WeekVerdict.STABLE, true, signals, emptyList())
    private val fitter = WeekCall(WeekVerdict.FITTER, WeekVerdict.FITTER, false, emptyList(), listOf(WeekSignal.VO2_MAX, WeekSignal.HRV))

    private fun codes(c: Call) = c.reasons.map { it.code }

    @Test
    fun `WATCH caps a GO call at NORMAL and names the signals`() {
        val call = TodayCall.decide(input(week = watch))

        assertThat(call.level).isEqualTo(CallLevel.NORMAL)
        val reason = call.reasons.filterIsInstance<CallReason.WeekCareful>().single()
        assertThat(reason.effect).isEqualTo(ReasonEffect.LIMITS)
        assertThat(reason.cap).isEqualTo(CallLevel.NORMAL)
        assertThat(reason.early).isFalse()
        assertThat(reason.signals).containsExactly(WeekSignal.LOAD, WeekSignal.RESTING_HR)
        assertThat(call.reasons.first()).isSameAs(reason)
    }

    @Test
    fun `an early warning is flagged on the reason`() {
        val call = TodayCall.decide(input(week = early))

        assertThat(call.reasons.filterIsInstance<CallReason.WeekCareful>().single().early).isTrue()
    }

    @Test
    fun `the cap priority puts WEEK_CAREFUL after LOAD_HIGH and before ENERGY_LOW`() {
        val call = TodayCall.decide(input(dashboardWith(ratio = 1.31), energy = 2, week = watch))

        assertThat(call.level).isEqualTo(CallLevel.EASY)
        assertThat(codes(call)).containsExactly(ReasonCode.LOAD_HIGH, ReasonCode.WEEK_CAREFUL, ReasonCode.READINESS)
    }

    @Test
    fun `WEEK_CAREFUL comes before ENERGY_LOW when both bind NORMAL, and after a worse sign`() {
        val bothBind = TodayCall.decide(input(energy = 2, week = watch))
        assertThat(codes(bothBind)).containsExactly(ReasonCode.WEEK_CAREFUL, ReasonCode.ENERGY_LOW, ReasonCode.READINESS)

        val withSign = TodayCall.decide(input(dashboardWith(setOf(EffectMetric.HRV)), week = watch))
        assertThat(codes(withSign)).containsExactly(ReasonCode.SIGN_WORSE, ReasonCode.WEEK_CAREFUL, ReasonCode.READINESS)
    }

    @Test
    fun `a complaint outranks WEEK_CAREFUL`() {
        val call = TodayCall.decide(input(openParts = listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.MODERATE)), week = watch))

        assertThat(call.level).isEqualTo(CallLevel.EASY)
        assertThat(codes(call).take(2)).containsExactly(ReasonCode.COMPLAINT, ReasonCode.WEEK_CAREFUL)
    }

    @Test
    fun `WEEK_CAREFUL never raises a level`() {
        for (band in listOf(ReadinessBand.TAKE_IT_EASY, ReadinessBand.MODERATE, ReadinessBand.READY)) {
            val without = TodayCall.decide(input(dashboardWith(band = band)))
            val with = TodayCall.decide(input(dashboardWith(band = band), week = watch))
            assertThat(checkNotNull(with.level) <= checkNotNull(without.level)).isTrue()
        }
        assertThat(TodayCall.decide(input(dashboardWith(band = ReadinessBand.TAKE_IT_EASY), week = watch)).level).isEqualTo(CallLevel.EASY)
    }

    @Test
    fun `the week alone never makes a call out of no data`() {
        val call = TodayCall.decide(input(dashboard(band = null, hrv = noData(), restingHr = noData(), sleepScore = noData(), sleepDuration = noData(), bodyBattery = noData()), week = watch))

        assertThat(call.status).isEqualTo(CallStatus.INSUFFICIENT_DATA)
        assertThat(call.level).isNull()
        assertThat(call.reasons).isEmpty()
    }

    @Test
    fun `WEEK_CAREFUL is a because candidate like any LIMITS reason, WEEK_FITTER never is`() {
        val careful = TodayCall.decide(input(week = watch))
        assertThat(Because.of(careful).map { it.code }).containsExactly(ReasonCode.WEEK_CAREFUL)

        val supports = TodayCall.decide(input(week = fitter))
        assertThat(Because.of(supports)).isEmpty()
    }

    @Test
    fun `WEEK_FITTER supports at GO and NORMAL, ahead of READINESS`() {
        val go = TodayCall.decide(input(week = fitter))
        assertThat(go.level).isEqualTo(CallLevel.GO)
        val reason = go.reasons.filterIsInstance<CallReason.WeekFitter>().single()
        assertThat(reason.effect).isEqualTo(ReasonEffect.SUPPORTS)
        assertThat(reason.cap).isNull()
        assertThat(reason.signals).containsExactly(WeekSignal.VO2_MAX, WeekSignal.HRV)
        assertThat(codes(go)).containsExactly(ReasonCode.ALL_IN_LINE, ReasonCode.WEEK_FITTER, ReasonCode.READINESS)

        val normal = TodayCall.decide(input(dashboardWith(band = ReadinessBand.MODERATE), week = fitter))
        assertThat(normal.level).isEqualTo(CallLevel.NORMAL)
        assertThat(codes(normal)).contains(ReasonCode.WEEK_FITTER)
    }

    @Test
    fun `WEEK_FITTER comes after REST_PAID_OFF and ALL_IN_LINE`() {
        val call = TodayCall.decide(
            input(
                dashboardWith(band = ReadinessBand.READY), yesterday = listOf(YesterdayActivity(1, "yoga", 1.0, 0.0)),
                yesterdayBand = ReadinessBand.TAKE_IT_EASY, week = fitter,
            ),
        )

        assertThat(codes(call)).containsExactly(ReasonCode.REST_PAID_OFF, ReasonCode.ALL_IN_LINE, ReasonCode.READINESS)
    }

    @Test
    fun `WEEK_FITTER is never served next to EASY or REST`() {
        val easy = TodayCall.decide(input(dashboardWith(band = ReadinessBand.TAKE_IT_EASY), week = fitter))
        assertThat(easy.level).isEqualTo(CallLevel.EASY)
        assertThat(codes(easy)).doesNotContain(ReasonCode.WEEK_FITTER)

        val rest = TodayCall.decide(input(openParts = listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.BAD)), week = fitter))
        assertThat(rest.level).isEqualTo(CallLevel.REST)
        assertThat(codes(rest)).doesNotContain(ReasonCode.WEEK_FITTER)

        val capped = TodayCall.decide(input(dashboardWith(ratio = 1.31), week = fitter))
        assertThat(capped.level).isEqualTo(CallLevel.EASY)
        assertThat(codes(capped)).doesNotContain(ReasonCode.WEEK_FITTER)
    }

    @Test
    fun `WEEK_FITTER never changes the level`() {
        for (band in ReadinessBand.entries + null) for (ratio in listOf(1.0, 1.31)) {
            val without = TodayCall.decide(input(dashboardWith(band = band, ratio = ratio)))
            val with = TodayCall.decide(input(dashboardWith(band = band, ratio = ratio), week = fitter))
            assertThat(with.level).isEqualTo(without.level)
            assertThat(with.status).isEqualTo(without.status)
        }
    }

    @Test
    fun `a settled FITTER with an early warning serves WEEK_CAREFUL and no WEEK_FITTER`() {
        val both = WeekCall(WeekVerdict.WATCH, WeekVerdict.FITTER, true, signals, listOf(WeekSignal.VO2_MAX))

        val call = TodayCall.decide(input(week = both))

        assertThat(codes(call)).contains(ReasonCode.WEEK_CAREFUL)
        assertThat(codes(call)).doesNotContain(ReasonCode.WEEK_FITTER)
    }

    @Test
    fun `STABLE and a missing verdict add no week reason`() {
        for (w in listOf(null, WeekCall(WeekVerdict.STABLE, WeekVerdict.STABLE, false, emptyList(), emptyList()), WeekCall(null, null, false, emptyList(), emptyList()))) {
            assertThat(codes(TodayCall.decide(input(week = w)))).doesNotContain(ReasonCode.WEEK_CAREFUL, ReasonCode.WEEK_FITTER)
        }
    }
}
