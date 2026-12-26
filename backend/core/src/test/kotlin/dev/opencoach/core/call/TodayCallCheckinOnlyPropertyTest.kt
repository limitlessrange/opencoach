package dev.opencoach.core.call

import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.OpenPart
import dev.opencoach.core.dashboard.ReadinessBand
import dev.opencoach.core.fitness.WeekCall
import dev.opencoach.core.fitness.WeekSignal
import dev.opencoach.core.fitness.WeekVerdict
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.recovery.SignVerdict
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Invariant I2 (ADR 0033 section 6, 5.2): without a Garmin the call stands on today's check-in energy and the open parts alone.
 * Predicate over the WHOLE result: basis CHECKIN, five NO_DATA signs, never GO, only COMPLAINT / ENERGY_LOW reasons, and the level is the
 * ORACLE below: written here from the ADR 0033 section 5.2 table and ADR 0009 section 5.3 caps, not by calling `TodayCall`. The worlds include
 * states that break other rules (a READY readiness with hard load, WATCH week, a hard yesterday) which the check-in call must ignore.
 * The Garmin-basis half: `checkinOnly = false` is equal, bit for bit, to [LegacyTodayCall], the frozen pre-change function.
 */
class TodayCallCheckinOnlyPropertyTest {

    /** One reason as the oracle sees it: its code, the part of a COMPLAINT (null for ENERGY_LOW) and its cap. */
    private data class Reason(val code: ReasonCode, val part: BodyPart?, val cap: CallLevel)

    private data class Expected(val status: CallStatus, val level: CallLevel?, val reasons: List<Reason>)

    /** ADR 0009 section 5.4 "worst first": PAIN before SORE before STIFF, BAD before MODERATE, then catalogue order (written here, not taken from the code). */
    private val kindRank = mapOf(BodyKind.PAIN to 0, BodyKind.SORE to 1, BodyKind.STIFF to 2)
    private val severityRank = mapOf(BodySeverity.BAD to 0, BodySeverity.MODERATE to 1, BodySeverity.MILD to 2)

    /** The oracle: the cap of one open part (ADR 0009 section 5.3), as a table, never by the production function. */
    private fun partCap(part: OpenPart, worsened: Boolean): CallLevel? {
        val bySeverity = when (part.kind) {
            BodyKind.PAIN -> mapOf(BodySeverity.BAD to CallLevel.REST, BodySeverity.MODERATE to CallLevel.EASY)
            BodyKind.SORE, BodyKind.STIFF -> mapOf(BodySeverity.BAD to CallLevel.EASY, BodySeverity.MODERATE to CallLevel.NORMAL)
        }[part.severity]
        val byAnswer = if (worsened) CallLevel.EASY else null
        return listOfNotNull(bySeverity, byAnswer).minOrNull()
    }

    /**
     * ADR 0033 section 5.2 with ADR 0009 sections 5.3 and 5.4: the caps are the COMPLAINTs (worst first) and then ENERGY_LOW (the 5.4 priority);
     * the reasons are the caps that set the final level, then the other caps, each group in that priority; the first three (no READINESS
     * exists without a Garmin, so the third is simply the next candidate).
     */
    private fun oracle(energy: Int?, parts: List<OpenPart>, worsened: Set<BodyPart>): Expected {
        val complaints = parts
            .mapNotNull { p -> partCap(p, p.part in worsened)?.let { p to it } }
            .sortedWith(compareBy({ kindRank.getValue(it.first.kind) }, { severityRank.getValue(it.first.severity) }, { it.first.part.ordinal }))
            .map { (p, cap) -> Reason(ReasonCode.COMPLAINT, p.part, cap) }
        val energyCap = mapOf(1 to CallLevel.EASY, 2 to CallLevel.NORMAL)[energy]
        val candidates = complaints + listOfNotNull(energyCap?.let { Reason(ReasonCode.ENERGY_LOW, null, it) })
        if (energy == null && candidates.isEmpty()) return Expected(CallStatus.INSUFFICIENT_DATA, null, emptyList())
        val level = (candidates.map { it.cap } + CallLevel.NORMAL).minBy { it.ordinal }
        val ordered = candidates.filter { it.cap == level } + candidates.filter { it.cap != level }
        return Expected(CallStatus.OK, level, ordered.take(3))
    }

    private fun actual(call: Call) = Expected(
        call.status,
        call.level,
        call.reasons.map { r -> Reason(r.code, (r as? CallReason.Complaint)?.part, checkNotNull(r.cap) { "a check-in reason always caps: $r" }) },
    )

    private val watch = WeekCall(WeekVerdict.WATCH, WeekVerdict.WATCH, false, listOf(WeekSignal.LOAD), emptyList())
    private val fitter = WeekCall(WeekVerdict.FITTER, WeekVerdict.FITTER, false, emptyList(), listOf(WeekSignal.VO2_MAX))

    private val partOptions: List<List<OpenPart>> = listOf(
        emptyList(),
        listOf(open(kind = BodyKind.SORE, severity = BodySeverity.MILD)),
        listOf(open(kind = BodyKind.SORE, severity = BodySeverity.MODERATE)),
        listOf(open(kind = BodyKind.STIFF, severity = BodySeverity.BAD)),
        listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.MILD)),
        listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.MODERATE)),
        listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.BAD)),
        listOf(open(BodyPart.LOWER_BACK, BodyKind.PAIN, BodySeverity.BAD), open(BodyPart.ABS, BodyKind.SORE, BodySeverity.MODERATE)),
        listOf(BodyPart.LOWER_BACK, BodyPart.KNEE_LEFT, BodyPart.ABS, BodyPart.NECK_BACK).map { open(it, BodyKind.SORE, BodySeverity.MILD) },
        // Four capping spots in no particular order: the worst-first sort and the cut at three reasons both matter.
        listOf(
            open(BodyPart.NECK_BACK, BodyKind.STIFF, BodySeverity.BAD),
            open(BodyPart.KNEE_LEFT, BodyKind.SORE, BodySeverity.MODERATE),
            open(BodyPart.ABS, BodyKind.PAIN, BodySeverity.MODERATE),
            open(BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.BAD),
        ),
        // Two spots of the same kind and severity: the catalogue order decides.
        listOf(open(BodyPart.KNEE_LEFT, BodyKind.SORE, BodySeverity.MODERATE), open(BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE)),
    )

    private val energies = listOf(null, 1, 2, 3, 4, 5)

    /** Every combination of the check-in facts and of the Garmin facts the check-in call must ignore. */
    private fun worlds(block: (CallInput) -> Unit) {
        // The last dashboard has no readiness and no sign at all (a Garmin user whose night has not arrived).
        val bare = dashboard(null, noData(), noData(), noData(), noData(), noData(), ratio = null)
        val dashboards = ReadinessBand.entries.plus(null).flatMap { band ->
            listOf(emptySet(), setOf(EffectMetric.HRV), setOf(EffectMetric.HRV, EffectMetric.RESTING_HR)).flatMap { worse ->
                listOf(1.0, 1.5).map { ratio -> dashboardWith(worse, band, ratio) }
            }
        } + bare
        for (dash in dashboards) for (yesterday in listOf(emptyList(), listOf(hardRun()))) for (week in listOf(null, watch, fitter))
            for (yesterdayBand in listOf(null, ReadinessBand.TAKE_IT_EASY)) for (parts in partOptions) for (worsenedFirst in listOf(false, true))
                for (energy in energies) {
                    block(input(dash, parts, if (worsenedFirst) parts.take(1).map { it.part }.toSet() else emptySet(), energy, yesterday, yesterdayBand, week))
                }
    }

    @Test
    fun `without a Garmin the call is exactly the oracle of the check-in and the open parts, whatever the Garmin facts say`() {
        val levels = mutableMapOf<CallLevel?, Int>()
        var worlds = 0
        var cut = 0
        var energyFirst = 0
        worlds { world ->
            val call = TodayCall.decide(world.copy(checkinOnly = true))
            val expected = oracle(world.energy, world.openParts, world.worsenedToday)
            worlds++
            levels.merge(call.level, 1, Int::plus)
            if (world.openParts.size == 4 && expected.reasons.size == 3) cut++
            if (expected.reasons.size > 1 && expected.reasons.first().code == ReasonCode.ENERGY_LOW) energyFirst++

            assertThat(call.basis).isEqualTo(CallBasis.CHECKIN)
            assertThat(call.signs.map { it.metric }).containsExactlyElementsOf(EffectMetric.entries)
            assertThat(call.signs.map { it.verdict }.distinct()).containsExactly(SignVerdict.NO_DATA)
            assertThat(call.signs.all { it.value == null && it.usual == null && it.delta == null }).isTrue()
            // I2: (status, level, reason codes) equal the oracle exactly, in order; the parts and caps of the reasons too.
            assertThat(actual(call)).describedAs("call of $world").isEqualTo(expected)
            assertThat(call.level).isNotEqualTo(CallLevel.GO)
            // The Garmin facts are ignored: the same check-in with an empty world decides the identical call.
            val plain = TodayCall.decide(input(openParts = world.openParts, worsenedToday = world.worsenedToday, energy = world.energy).copy(checkinOnly = true))
            assertThat(call).isEqualTo(plain)
        }
        // Non-vacuity: the worlds reach every outcome the oracle knows, and GO never.
        assertThat(worlds).isGreaterThan(10_000)
        assertThat(levels.keys).containsExactlyInAnyOrder(null, CallLevel.REST, CallLevel.EASY, CallLevel.NORMAL)
        assertThat(levels.values.all { it > 100 }).isTrue()
        assertThat(cut).describedAs("worlds with more caps than reasons").isGreaterThan(100)
        assertThat(energyFirst).describedAs("worlds where ENERGY_LOW sets the level and a COMPLAINT does not").isGreaterThan(100)
    }

    @Test
    fun `with a Garmin the call is unchanged, bit for bit, from the function before the check-in call existed`() {
        var go = 0
        var insufficient = 0
        worlds { world ->
            val call = TodayCall.decide(world)
            assertThat(call).describedAs("$world").isEqualTo(LegacyTodayCall.decide(world))
            assertThat(call.basis).isEqualTo(CallBasis.GARMIN)
            if (call.level == CallLevel.GO) go++
            if (call.status == CallStatus.INSUFFICIENT_DATA) insufficient++
        }
        assertThat(go).isGreaterThan(0)
        assertThat(insufficient).isGreaterThan(0)
    }

    // ---- the table of ADR 0033 section 5.2, row by row ----------------------------------------------------------

    private fun checkin(energy: Int? = null, parts: List<OpenPart> = emptyList(), worsened: Set<BodyPart> = emptySet()) =
        TodayCall.decide(input(openParts = parts, worsenedToday = worsened, energy = energy).copy(checkinOnly = true))

    @Test
    fun `no check-in and no capping spot gives no advice`() {
        val call = checkin()
        assertThat(call.status).isEqualTo(CallStatus.INSUFFICIENT_DATA)
        assertThat(call.level).isNull()
        assertThat(call.reasons).isEmpty()
        assertThat(checkin(parts = listOf(open(severity = BodySeverity.MILD))).status).describedAs("a mild spot caps nothing").isEqualTo(CallStatus.INSUFFICIENT_DATA)
    }

    @Test
    fun `energy 3 to 5 without a capping spot is NORMAL with no reason, never GO`() {
        for (e in 3..5) {
            val call = checkin(e)
            assertThat(call.level).describedAs("energy $e").isEqualTo(CallLevel.NORMAL)
            assertThat(call.reasons).isEmpty()
        }
    }

    @Test
    fun `energy 2 is NORMAL with ENERGY_LOW and energy 1 is EASY with ENERGY_LOW`() {
        assertThat(checkin(2).level).isEqualTo(CallLevel.NORMAL)
        assertThat(checkin(2).reasons.map { it.code }).containsExactly(ReasonCode.ENERGY_LOW)
        assertThat(checkin(1).level).isEqualTo(CallLevel.EASY)
        assertThat(checkin(1).reasons.map { it.code }).containsExactly(ReasonCode.ENERGY_LOW)
    }

    @Test
    fun `a spot capping at EASY, PAIN with BAD and a spot answered worse each cap as ADR 0009 says`() {
        assertThat(checkin(4, listOf(open(severity = BodySeverity.BAD))).level).isEqualTo(CallLevel.EASY)
        assertThat(checkin(4, listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.BAD))).level).isEqualTo(CallLevel.REST)
        val worse = checkin(5, listOf(open(severity = BodySeverity.MILD)), setOf(BodyPart.LOWER_BACK))
        assertThat(worse.level).isEqualTo(CallLevel.EASY)
        assertThat(worse.reasons.map { it.code }).containsExactly(ReasonCode.COMPLAINT)
    }

    @Test
    fun `a capping spot without a check-in gives the cap, with the COMPLAINT reason`() {
        val call = checkin(parts = listOf(open(kind = BodyKind.PAIN, severity = BodySeverity.MODERATE)))
        assertThat(call.status).isEqualTo(CallStatus.OK)
        assertThat(call.level).isEqualTo(CallLevel.EASY)
        assertThat(call.reasons.map { it.code }).containsExactly(ReasonCode.COMPLAINT)
    }
}
