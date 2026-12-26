package dev.opencoach.core.call

import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.dashboard.ReadinessBand
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.recovery.RecoverySign
import dev.opencoach.core.recovery.SignVerdict
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class TodayCallTest {
    private fun codes(c: Call) = c.reasons.map { it.code }

    // ---- invariants -------------------------------------------------------------------------------------------

    @Test
    fun `GO never appears with a worse sign, open moderate or bad part, high load, low energy or hard yesterday`() {
        val worseOptions = listOf(emptySet(), setOf(EffectMetric.HRV), setOf(EffectMetric.HRV, EffectMetric.RESTING_HR))
        val partOptions = listOf(
            emptyList(),
            listOf(open(severity = BodySeverity.MILD)),
            listOf(open(severity = BodySeverity.MODERATE)),
            listOf(open(severity = BodySeverity.BAD)),
            listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.MODERATE)),
        )
        val ratios = listOf(1.0, 1.3, 1.31)
        val energies = listOf(null, 1, 2, 3, 5)
        val yesterdays = listOf(emptyList(), listOf(hardRun()), listOf(hardRun(aerobic = null, anaerobic = 3.0)))
        var goSeen = 0
        for (band in ReadinessBand.entries + null) for (w in worseOptions) for (parts in partOptions) for (r in ratios)
            for (e in energies) for (y in yesterdays) {
                val call = TodayCall.decide(input(dashboardWith(w, band, r), parts, emptySet(), e, y))
                if (call.level != CallLevel.GO) continue
                goSeen++
                assertThat(w).isEmpty()
                assertThat(parts.none { it.severity != BodySeverity.MILD }).isTrue()
                assertThat(r).isLessThanOrEqualTo(1.3)
                assertThat(e == null || e > 2).isTrue()
                assertThat(y).isEmpty()
            }
        assertThat(goSeen).isGreaterThan(0)
    }

    @Test
    fun `GO never appears when a mild part was answered worse today`() {
        val call = TodayCall.decide(input(openParts = listOf(open(severity = BodySeverity.MILD)), worsenedToday = setOf(BodyPart.LOWER_BACK)))
        assertThat(call.level).isEqualTo(CallLevel.EASY)
    }

    @Test
    fun `readiness ready with a 1h48 short sleep and six sore areas is never GO`() {
        val parts = listOf(
            BodyPart.LOWER_BACK, BodyPart.KNEE_LEFT, BodyPart.GASTROCNEMIUS_LEFT, BodyPart.ABS, BodyPart.NECK_BACK, BodyPart.HAND_LEFT,
        ).map { open(it, BodyKind.SORE, BodySeverity.MILD) }
        val call = TodayCall.decide(input(dashboardWith(setOf(EffectMetric.SLEEP_DURATION)), parts))
        assertThat(call.level).isEqualTo(CallLevel.NORMAL)
        assertThat(call.reasons.first()).isInstanceOf(CallReason.SignWorse::class.java)
    }

    // ---- cap table ---------------------------------------------------------------------------------------------

    private fun levelOf(
        band: ReadinessBand = ReadinessBand.READY,
        parts: List<dev.opencoach.core.body.OpenPart> = emptyList(),
        worsened: Set<BodyPart> = emptySet(),
        energy: Int? = null,
        ratio: Double? = 1.0,
        yesterday: List<YesterdayActivity> = emptyList(),
        worse: Set<EffectMetric> = emptySet(),
    ) = TodayCall.decide(input(dashboardWith(worse, band, ratio), parts, worsened, energy, yesterday))

    @Test
    fun `base level follows the readiness band`() {
        assertThat(levelOf(ReadinessBand.READY).level).isEqualTo(CallLevel.GO)
        assertThat(levelOf(ReadinessBand.MODERATE).level).isEqualTo(CallLevel.NORMAL)
        assertThat(levelOf(ReadinessBand.TAKE_IT_EASY).level).isEqualTo(CallLevel.EASY)
    }

    @Test
    fun `one worse sign caps at NORMAL and two worse signs at EASY, on every SIGN_WORSE reason`() {
        val one = levelOf(worse = setOf(EffectMetric.HRV))
        assertThat(one.level).isEqualTo(CallLevel.NORMAL)
        assertThat(one.reasons.filterIsInstance<CallReason.SignWorse>().map { it.cap }).containsExactly(CallLevel.NORMAL)
        val two = levelOf(worse = setOf(EffectMetric.HRV, EffectMetric.SLEEP_SCORE))
        assertThat(two.level).isEqualTo(CallLevel.EASY)
        assertThat(two.reasons.filterIsInstance<CallReason.SignWorse>().map { it.cap }).containsExactly(CallLevel.EASY, CallLevel.EASY)
    }

    @Test
    fun `complaint caps follow kind severity and the answer today`() {
        fun cap(kind: BodyKind, sev: BodySeverity, worsened: Boolean = false): CallLevel? {
            val p = open(kind = kind, severity = sev)
            val c = levelOf(parts = listOf(p), worsened = if (worsened) setOf(p.part) else emptySet())
            return c.reasons.filterIsInstance<CallReason.Complaint>().singleOrNull()?.cap
        }
        assertThat(cap(BodyKind.SORE, BodySeverity.MODERATE)).isEqualTo(CallLevel.NORMAL)
        assertThat(cap(BodyKind.STIFF, BodySeverity.MODERATE)).isEqualTo(CallLevel.NORMAL)
        assertThat(cap(BodyKind.SORE, BodySeverity.BAD)).isEqualTo(CallLevel.EASY)
        assertThat(cap(BodyKind.PAIN, BodySeverity.MODERATE)).isEqualTo(CallLevel.EASY)
        assertThat(cap(BodyKind.PAIN, BodySeverity.BAD)).isEqualTo(CallLevel.REST)
        assertThat(cap(BodyKind.SORE, BodySeverity.MILD, worsened = true)).isEqualTo(CallLevel.EASY)
        assertThat(cap(BodyKind.SORE, BodySeverity.MODERATE, worsened = true)).isEqualTo(CallLevel.EASY)
        assertThat(cap(BodyKind.PAIN, BodySeverity.BAD, worsened = true)).isEqualTo(CallLevel.REST)
        assertThat(levelOf(parts = listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.BAD))).level).isEqualTo(CallLevel.REST)
    }

    @Test
    fun `mild complaint without worse answer adds no cap and no reason`() {
        val call = levelOf(parts = listOf(open(severity = BodySeverity.MILD)))
        assertThat(call.level).isEqualTo(CallLevel.GO)
        assertThat(call.reasons.filterIsInstance<CallReason.Complaint>()).isEmpty()
    }

    @Test
    fun `load ratio above 1_3 caps at EASY but exactly 1_3 or unknown does not`() {
        val high = levelOf(ratio = 1.31)
        assertThat(high.level).isEqualTo(CallLevel.EASY)
        assertThat(high.reasons.single { it.code == ReasonCode.LOAD_HIGH }).isEqualTo(CallReason.LoadHigh(1.31, CallLevel.EASY))
        assertThat(levelOf(ratio = 1.3).level).isEqualTo(CallLevel.GO)
        assertThat(levelOf(ratio = null).level).isEqualTo(CallLevel.GO)
    }

    @Test
    fun `energy 1 caps at EASY, 2 at NORMAL, 3 and above and unknown do not`() {
        assertThat(levelOf(energy = 1).level).isEqualTo(CallLevel.EASY)
        assertThat(levelOf(energy = 2).level).isEqualTo(CallLevel.NORMAL)
        assertThat(levelOf(energy = 2).reasons.single { it.code == ReasonCode.ENERGY_LOW }).isEqualTo(CallReason.EnergyLow(2, CallLevel.NORMAL))
        assertThat(levelOf(energy = 3).level).isEqualTo(CallLevel.GO)
        assertThat(levelOf(energy = 3).reasons.map { it.code }).doesNotContain(ReasonCode.ENERGY_LOW)
        assertThat(levelOf(energy = null).level).isEqualTo(CallLevel.GO)
    }

    @Test
    fun `hard yesterday caps at NORMAL by aerobic 4_0 or anaerobic 3_0 and takes the first qualifying activity`() {
        assertThat(levelOf(yesterday = listOf(hardRun(aerobic = 3.9))).level).isEqualTo(CallLevel.GO)
        assertThat(levelOf(yesterday = listOf(hardRun(aerobic = 4.0))).level).isEqualTo(CallLevel.NORMAL)
        assertThat(levelOf(yesterday = listOf(hardRun(aerobic = null, anaerobic = 2.9))).level).isEqualTo(CallLevel.GO)
        assertThat(levelOf(yesterday = listOf(hardRun(aerobic = null, anaerobic = 3.0))).level).isEqualTo(CallLevel.NORMAL)
        val call = levelOf(yesterday = listOf(hardRun(1, aerobic = 2.0), hardRun(2, aerobic = 4.5), hardRun(3, aerobic = 5.0)))
        assertThat(call.reasons.filterIsInstance<CallReason.HardYesterday>())
            .containsExactly(CallReason.HardYesterday(2, "running", 4.5, null, CallLevel.NORMAL))
    }

    @Test
    fun `hard yesterday takes the first qualifying activity of the input order, which is newest first`() {
        val newestFirst = listOf(hardRun(10, aerobic = 2.0), hardRun(20, aerobic = 4.1), hardRun(30, aerobic = 4.9))
        assertThat(levelOf(yesterday = newestFirst).reasons.filterIsInstance<CallReason.HardYesterday>().map { it.activityId })
            .containsExactly(20L)
        assertThat(levelOf(yesterday = newestFirst.reversed()).reasons.filterIsInstance<CallReason.HardYesterday>().map { it.activityId })
            .containsExactly(30L)
    }

    @Test
    fun `a worse sign without value usual or delta still caps the level and is not dropped`() {
        val incomplete = RecoverySign(EffectMetric.HRV, SignVerdict.WORSE, null, null, null)
        val one = TodayCall.decide(input(dashboard(ReadinessBand.READY)), listOf(incomplete))
        assertThat(one.level).isEqualTo(CallLevel.NORMAL)

        val two = TodayCall.decide(
            input(dashboard(ReadinessBand.READY)),
            listOf(incomplete, incomplete.copy(metric = EffectMetric.RESTING_HR)),
        )
        assertThat(two.level).isEqualTo(CallLevel.EASY)
    }

    @Test
    fun `level is the minimum of base and all caps`() {
        val call = levelOf(ReadinessBand.MODERATE, energy = 1, yesterday = listOf(hardRun()))
        assertThat(call.level).isEqualTo(CallLevel.EASY)
        val rest = levelOf(ReadinessBand.TAKE_IT_EASY, parts = listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.BAD)))
        assertThat(rest.level).isEqualTo(CallLevel.REST)
    }

    // ---- reason fields -----------------------------------------------------------------------------------------

    @Test
    fun `each reason carries exactly the fields of its code`() {
        val d = dashboardWith(setOf(EffectMetric.SLEEP_DURATION), ReadinessBand.MODERATE)
        val p = open(BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE)
        val call = TodayCall.decide(input(d, listOf(p), emptySet(), null, listOf(hardRun(7, 4.1, 1.0))))
        val byCode = call.reasons.associateBy { it.code }
        assertThat(byCode[ReasonCode.COMPLAINT])
            .isEqualTo(CallReason.Complaint(BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE, p.since, null, CallLevel.NORMAL))
        assertThat(byCode[ReasonCode.SIGN_WORSE])
            .isEqualTo(CallReason.SignWorse(EffectMetric.SLEEP_DURATION, 22320, 28800.0, -6480.0, CallLevel.NORMAL))
        // 4 binding candidates (complaint, sign, hard yesterday, readiness): first 2, then READINESS in the third slot
        assertThat(codes(call)).containsExactly(ReasonCode.COMPLAINT, ReasonCode.SIGN_WORSE, ReasonCode.READINESS)
    }

    @Test
    fun `reason codes serialise their field sets and effect and cap`() {
        val d = dashboardWith(setOf(EffectMetric.HRV), ReadinessBand.MODERATE, ratio = 1.4)
        val all = TodayCall.decide(input(d, listOf(open()), emptySet(), 2, listOf(hardRun(9))))
        assertThat(all.reasons.filter { it !is CallReason.Readiness }.all { it.effect == ReasonEffect.LIMITS && it.cap != null }).isTrue()
        // direct checks of the subtypes not shown above
        assertThat(CallReason.LoadHigh(1.4, CallLevel.EASY).code).isEqualTo(ReasonCode.LOAD_HIGH)
        assertThat(CallReason.EnergyLow(2, CallLevel.NORMAL).effect).isEqualTo(ReasonEffect.LIMITS)
        assertThat(CallReason.AllInLine.cap).isNull()
        assertThat(CallReason.AllInLine.effect).isEqualTo(ReasonEffect.SUPPORTS)
    }

    @Test
    fun `readiness limits when it equals the final level and is not GO`() {
        val call = levelOf(ReadinessBand.MODERATE)
        assertThat(call.reasons.filterIsInstance<CallReason.Readiness>())
            .containsExactly(CallReason.Readiness(85, ReadinessBand.MODERATE, ReasonEffect.LIMITS, CallLevel.NORMAL))
    }

    @Test
    fun `readiness supports with no cap under a lower level or at GO`() {
        val easy = levelOf(ReadinessBand.READY, energy = 1)
        assertThat(easy.reasons.filterIsInstance<CallReason.Readiness>())
            .containsExactly(CallReason.Readiness(85, ReadinessBand.READY, ReasonEffect.SUPPORTS, null))
        val go = levelOf(ReadinessBand.READY)
        assertThat(go.reasons).containsExactly(
            CallReason.AllInLine,
            CallReason.Readiness(85, ReadinessBand.READY, ReasonEffect.SUPPORTS, null),
        )
    }

    @Test
    fun `at REST no SUPPORTS reason is emitted even with ready readiness and signs in line`() {
        val call = levelOf(ReadinessBand.READY, parts = listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.BAD)))

        assertThat(call.level).isEqualTo(CallLevel.REST)
        assertThat(call.reasons).isNotEmpty()
        assertThat(call.reasons.map { it.effect }).doesNotContain(ReasonEffect.SUPPORTS)
    }

    // ---- ordering and limit ----------------------------------------------------------------------------------

    @Test
    fun `complaints are ordered pain before sore before stiff, bad before moderate, then catalogue order`() {
        val parts = listOf(
            open(BodyPart.KNEE_LEFT, BodyKind.STIFF, BodySeverity.BAD),
            open(BodyPart.ABS, BodyKind.SORE, BodySeverity.MODERATE),
            open(BodyPart.NECK_FRONT, BodyKind.SORE, BodySeverity.BAD),
            open(BodyPart.HAND_LEFT, BodyKind.PAIN, BodySeverity.MODERATE),
            open(BodyPart.NECK_BACK, BodyKind.SORE, BodySeverity.BAD),
        )
        val call = levelOf(ReadinessBand.MODERATE, parts = parts)
        // final level is EASY (PAIN moderate); binding complaints (cap EASY): HAND_LEFT pain, then sore bad x2 by catalogue
        // order, then the stiff bad; only 2 + the READINESS slot are returned.
        val complaints = TodayCall.decide(input(dashboardWith(band = ReadinessBand.MODERATE), parts))
        assertThat(complaints.reasons.map { (it as? CallReason.Complaint)?.part })
            .containsExactly(BodyPart.HAND_LEFT, BodyPart.NECK_FRONT, null)
        assertThat(call.reasons.last().code).isEqualTo(ReasonCode.READINESS)
    }

    @Test
    fun `binding reasons come before other limits, then the third slot is readiness when available`() {
        // final EASY: energy 1 (EASY) binds; sign worse (NORMAL) and hard yesterday (NORMAL) do not
        val d = dashboardWith(setOf(EffectMetric.HRV), ReadinessBand.MODERATE)
        val call = TodayCall.decide(input(d, emptyList(), emptySet(), 1, listOf(hardRun())))
        assertThat(codes(call)).containsExactly(ReasonCode.ENERGY_LOW, ReasonCode.SIGN_WORSE, ReasonCode.READINESS)
    }

    @Test
    fun `third slot is the next candidate when readiness is unavailable`() {
        val d = dashboardWith(setOf(EffectMetric.HRV), band = null)
        val call = TodayCall.decide(input(d, emptyList(), emptySet(), 1, listOf(hardRun())))
        assertThat(codes(call)).containsExactly(ReasonCode.ENERGY_LOW, ReasonCode.SIGN_WORSE, ReasonCode.HARD_YESTERDAY)
        assertThat(call.level).isEqualTo(CallLevel.EASY)
    }

    @Test
    fun `priority inside the binding group is sign worse, load, energy, hard yesterday`() {
        val d = dashboardWith(setOf(EffectMetric.HRV, EffectMetric.SLEEP_SCORE), ReadinessBand.READY, ratio = 1.5)
        val call = TodayCall.decide(input(d, emptyList(), emptySet(), 1, listOf(hardRun())))
        // final EASY: SIGN_WORSE x2 bind, LOAD_HIGH, ENERGY_LOW bind; first 2 are the sign reasons, third READINESS
        assertThat(codes(call)).containsExactly(ReasonCode.SIGN_WORSE, ReasonCode.SIGN_WORSE, ReasonCode.READINESS)
        assertThat(call.reasons.filterIsInstance<CallReason.SignWorse>().map { it.metric })
            .containsExactly(EffectMetric.HRV, EffectMetric.SLEEP_SCORE)
    }

    @Test
    fun `a single candidate yields a single reason`() {
        val d = dashboard(band = ReadinessBand.MODERATE, sleepScore = noData(), sleepDuration = noData(), bodyBattery = noData())
        val call = TodayCall.decide(input(d))
        assertThat(codes(call)).containsExactly(ReasonCode.READINESS)
    }

    @Test
    fun `all in line needs no worse sign and at least three signs with data`() {
        val three = TodayCall.decide(input(dashboard(sleepScore = noData(), sleepDuration = noData())))
        assertThat(codes(three)).contains(ReasonCode.ALL_IN_LINE)
        val two = TodayCall.decide(input(dashboard(hrv = noData(), sleepScore = noData(), sleepDuration = noData())))
        assertThat(codes(two)).doesNotContain(ReasonCode.ALL_IN_LINE)
        val worse = TodayCall.decide(input(dashboardWith(setOf(EffectMetric.HRV))))
        assertThat(codes(worse)).doesNotContain(ReasonCode.ALL_IN_LINE)
    }

    // ---- insufficient data -------------------------------------------------------------------------------------

    private val allNoData = dashboard(band = null, hrv = noData(), restingHr = noData(), sleepScore = noData(), sleepDuration = noData(), bodyBattery = noData())

    @Test
    fun `no readiness, no signs and no caps is INSUFFICIENT_DATA with no level and no reasons`() {
        val call = TodayCall.decide(input(allNoData))
        assertThat(call.status).isEqualTo(CallStatus.INSUFFICIENT_DATA)
        assertThat(call.level).isNull()
        assertThat(call.reasons).isEmpty()
        assertThat(call.signs).hasSize(5)
    }

    @Test
    fun `no readiness but a sign with data gives base NORMAL`() {
        val call = TodayCall.decide(input(dashboard(band = null, hrv = metric(), restingHr = noData(), sleepScore = noData(), sleepDuration = noData(), bodyBattery = noData())))
        assertThat(call.status).isEqualTo(CallStatus.OK)
        assertThat(call.level).isEqualTo(CallLevel.NORMAL)
        assertThat(codes(call)).doesNotContain(ReasonCode.READINESS)
    }

    @Test
    fun `no readiness and no signs but a cap gives OK at the lower of NORMAL and the cap`() {
        val easy = TodayCall.decide(input(allNoData, energy = 1))
        assertThat(easy.status).isEqualTo(CallStatus.OK)
        assertThat(easy.level).isEqualTo(CallLevel.EASY)
        assertThat(codes(easy)).containsExactly(ReasonCode.ENERGY_LOW)
        val normal = TodayCall.decide(input(allNoData, yesterday = listOf(hardRun())))
        assertThat(normal.level).isEqualTo(CallLevel.NORMAL)
        // a mild part without WORSE is no cap: still insufficient
        val mild = TodayCall.decide(input(allNoData, openParts = listOf(open(severity = BodySeverity.MILD))))
        assertThat(mild.status).isEqualTo(CallStatus.INSUFFICIENT_DATA)
    }
}

class RestPaidOffTest {
    private val cases = tools.jackson.databind.ObjectMapper()
        .readTree(java.nio.file.Files.readString(java.nio.file.Path.of("../../docs/adr/0009-verdict-cases.json")))

    private fun band(n: tools.jackson.databind.JsonNode) = if (n.isNull) null else ReadinessBand.valueOf(n.asString())

    @org.junit.jupiter.api.TestFactory
    fun `every shared rest paid off case gets its expected answer`(): List<org.junit.jupiter.api.DynamicTest> {
        val list = cases["restPaidOffCases"].toList()
        assertThat(list).isNotEmpty()
        return list.mapIndexed { i, c ->
            org.junit.jupiter.api.DynamicTest.dynamicTest("case $i: ${c["why"].asString()}") {
                val activities = c["yesterdayActivities"].toList().mapIndexed { k, a ->
                    YesterdayActivity(k.toLong(), "running", a["aerobic"].let { if (it.isNull) null else it.asDouble() }, a["anaerobic"].let { if (it.isNull) null else it.asDouble() })
                }
                val worse = c["todayWorseSigns"].asInt()
                val metrics = EffectMetric.entries.take(worse).toSet()
                val call = TodayCall.decide(input(dashboardWith(metrics, band(c["todayBand"])), emptyList(), emptySet(), null, activities, band(c["yesterdayBand"])))
                assertThat(call.reasons.any { it.code == ReasonCode.REST_PAID_OFF }).isEqualTo(c["expected"].asBoolean())
            }
        }
    }

    @Test
    fun `the reason is supportive, first among supports, and does not change the level`() {
        val with = TodayCall.decide(input(dashboardWith(emptySet(), ReadinessBand.READY), yesterdayBand = ReadinessBand.TAKE_IT_EASY))
        val without = TodayCall.decide(input(dashboardWith(emptySet(), ReadinessBand.READY)))
        assertThat(with.level).isEqualTo(without.level).isEqualTo(CallLevel.GO)
        val reason = with.reasons.first() as CallReason.RestPaidOff
        assertThat(reason.effect).isEqualTo(ReasonEffect.SUPPORTS)
        assertThat(reason.cap).isNull()
        assertThat(reason.yesterdayBand).isEqualTo(ReadinessBand.TAKE_IT_EASY)
        assertThat(with.reasons.map { it.code }).containsExactly(ReasonCode.REST_PAID_OFF, ReasonCode.ALL_IN_LINE, ReasonCode.READINESS)
    }

    @Test
    fun `it is not shown at REST and never replaces a limiting reason`() {
        val rest = TodayCall.decide(
            input(dashboard(), listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.BAD)), yesterdayBand = ReadinessBand.TAKE_IT_EASY),
        )
        assertThat(rest.level).isEqualTo(CallLevel.REST)
        assertThat(rest.reasons.none { it.code == ReasonCode.REST_PAID_OFF }).isTrue()
        val limited = TodayCall.decide(input(dashboard(), listOf(open(severity = BodySeverity.MODERATE)), yesterdayBand = ReadinessBand.TAKE_IT_EASY))
        assertThat(limited.reasons.first().code).isEqualTo(ReasonCode.COMPLAINT)
        assertThat(limited.reasons.any { it.code == ReasonCode.REST_PAID_OFF }).isTrue()
    }
}
