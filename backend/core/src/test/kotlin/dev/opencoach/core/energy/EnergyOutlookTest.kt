package dev.opencoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** ADR 0034 section 10.1 and EB8: the morning outlook comes from the person's own baselines and the fixed margins only. */
class EnergyOutlookTest {
    private val margins = mapOf(
        OutlookSignal.SLEEP to 2.0, OutlookSignal.HRV to 3.0, OutlookSignal.RESTING_HR to 2.0, OutlookSignal.BODY_BATTERY_AT_WAKE to 5.0,
    )

    /** A signal with a valid baseline of [mean] (no SD: the fixed margin counts) and [value]; [days] below 14 makes the baseline not valid (mean null). */
    private fun sig(key: OutlookSignal, value: Int?, mean: Double? = 50.0, days: Int = 28, sd: Double? = null) =
        SignalInput(key, value, if (days >= 14) mean else null, if (days >= 14) sd else null, days, margins.getValue(key))

    private fun all(sleep: Int?, hrv: Int?, rhr: Int?, wake: Int?, days: Int = 28) = listOf(
        sig(OutlookSignal.SLEEP, sleep, 50.0, days), sig(OutlookSignal.HRV, hrv, 50.0, days),
        sig(OutlookSignal.RESTING_HR, rhr, 50.0, days), sig(OutlookSignal.BODY_BATTERY_AT_WAKE, wake, 50.0, days),
    )

    @Test
    fun `the outlook leaves out HRV and resting HR with medication`() {
        // HRV and resting HR are far off the usual (z = -10 and +10 signed), sleep and wake are as usual.
        val outlook = EnergyOutlook.of(all(sleep = 50, hrv = 20, rhr = 70, wake = 50), heartRateMedication = true)

        assertThat(outlook.state).isEqualTo(OutlookState.READY)
        assertThat(outlook.level).describedAs("only sleep and wake count: both as usual").isEqualTo(OutlookLevel.USUAL)
        assertThat(outlook.signals.map { it.key }).containsExactly(*OutlookSignal.entries.toTypedArray())
        assertThat(outlook.signals.single { it.key == OutlookSignal.HRV }).isEqualTo(OutlookSignalReading(OutlookSignal.HRV, null, true))
        assertThat(outlook.signals.single { it.key == OutlookSignal.RESTING_HR }).isEqualTo(OutlookSignalReading(OutlookSignal.RESTING_HR, null, true))
        assertThat(outlook.signals.filter { !it.excluded }.map { it.key }).containsExactly(OutlookSignal.SLEEP, OutlookSignal.BODY_BATTERY_AT_WAKE)

        val without = EnergyOutlook.of(all(sleep = 50, hrv = 20, rhr = 70, wake = 50), heartRateMedication = false)
        assertThat(without.level).describedAs("without medication the same values pull the morning down").isEqualTo(OutlookLevel.LOWER)
    }

    @Test
    fun `the outlook shows no level before 14 nights`() {
        val outlook = EnergyOutlook.of(all(sleep = 50, hrv = 50, rhr = 50, wake = 50, days = 13), heartRateMedication = null)

        assertThat(outlook.state).isEqualTo(OutlookState.LEARNING)
        assertThat(outlook.level).isNull()
        assertThat(outlook.learningDays).isEqualTo(13)
        assertThat(outlook.signals.map { it.cmp }).describedAs("no baseline, no comparison").containsOnlyNulls()
    }

    @Test
    fun `the outlook waits for today's sleep and wake value and never learns without them`() {
        assertThat(EnergyOutlook.of(all(sleep = null, hrv = 50, rhr = 50, wake = 50), null).state).isEqualTo(OutlookState.WAITING)
        assertThat(EnergyOutlook.of(all(sleep = 50, hrv = 50, rhr = 50, wake = null), null).state).isEqualTo(OutlookState.WAITING)
        assertThat(EnergyOutlook.of(all(sleep = 50, hrv = null, rhr = null, wake = 50), null).state).describedAs("neither HRV nor resting HR yet").isEqualTo(OutlookState.WAITING)
        assertThat(EnergyOutlook.of(all(sleep = 50, hrv = null, rhr = null, wake = 50), true).state).describedAs("with medication they are not needed").isEqualTo(OutlookState.READY)
        assertThat(EnergyOutlook.of(all(sleep = 50, hrv = null, rhr = 50, wake = 50), null).state).describedAs("one of the two is enough").isEqualTo(OutlookState.READY)
    }

    @Test
    fun `a signal compares as lower from half a margin under the usual and as higher from half a margin above it, resting HR too`() {
        val outlook = EnergyOutlook.of(
            listOf(
                sig(OutlookSignal.SLEEP, 49), // -1 / 2 = -0.5 -> BELOW
                sig(OutlookSignal.HRV, 51), // 1 / 3 -> WITHIN
                sig(OutlookSignal.RESTING_HR, 49), // -1 / 2 = -0.5 -> BELOW: the word is about the value, not about what is better
                sig(OutlookSignal.BODY_BATTERY_AT_WAKE, 53), // 3 / 5 = 0.6 -> ABOVE
            ),
            heartRateMedication = false,
        )

        assertThat(outlook.signals.map { it.cmp }).containsExactly(EnergyComparison.BELOW, EnergyComparison.WITHIN, EnergyComparison.BELOW, EnergyComparison.ABOVE)
    }

    @Test
    fun `a raised resting HR reads as higher and still pulls the morning down, a lowered one the other way round (#370)`() {
        fun morning(rhr: Int) = EnergyOutlook.of(all(sleep = 50, hrv = 50, rhr = rhr, wake = 50), heartRateMedication = false)
        fun word(outlook: Outlook) = outlook.signals.single { it.key == OutlookSignal.RESTING_HR }.cmp

        val raised = morning(54) // 4 / 2 = 2 margins above; the mean of the four is -0.5
        assertThat(word(raised)).isEqualTo(EnergyComparison.ABOVE)
        assertThat(raised.level).isEqualTo(OutlookLevel.LOWER)

        val lowered = morning(46)
        assertThat(word(lowered)).isEqualTo(EnergyComparison.BELOW)
        assertThat(lowered.level).isEqualTo(OutlookLevel.HIGHER)
    }

    @Test
    fun `the 28-day SD is the margin when it is valid and above zero, the fixed margin otherwise`() {
        val wide = EnergyOutlook.of(
            listOf(sig(OutlookSignal.SLEEP, 40, sd = 20.0), sig(OutlookSignal.HRV, 50), sig(OutlookSignal.RESTING_HR, 50), sig(OutlookSignal.BODY_BATTERY_AT_WAKE, 50, sd = 0.0)),
            heartRateMedication = false,
        )
        // sleep: -10 / 20 = -0.5 -> BELOW; a zero SD falls back to the fixed margin.
        assertThat(wide.signals.first().cmp).isEqualTo(EnergyComparison.BELOW)
        val tight = EnergyOutlook.of(
            listOf(sig(OutlookSignal.SLEEP, 40, sd = 40.0), sig(OutlookSignal.HRV, 50), sig(OutlookSignal.RESTING_HR, 50), sig(OutlookSignal.BODY_BATTERY_AT_WAKE, 50)),
            heartRateMedication = false,
        )
        assertThat(tight.signals.first().cmp).describedAs("-10 / 40 = -0.25").isEqualTo(EnergyComparison.WITHIN)
    }

    // ------------------------------------------------------------------------------------------------ EB8

    private fun world(random: Random): List<SignalInput> = OutlookSignal.entries.map { key ->
        val days = if (random.nextInt(10) == 0) random.nextInt(0, 14) else random.nextInt(14, 29)
        val mean = random.nextInt(30, 70).toDouble()
        val sd = if (random.nextBoolean()) random.nextInt(0, 12).toDouble() else null
        val value = if (random.nextInt(12) == 0) null else random.nextInt(0, 100)
        SignalInput(key, value, if (days >= 14) mean else null, if (days >= 14) sd else null, days, margins.getValue(key))
    }

    private fun zOf(i: SignalInput): Double? {
        val value = i.value ?: return null
        val mean = i.mean ?: return null
        val margin = if (i.sd != null && i.sd > 0) i.sd else i.fallbackMargin
        val raw = (value - mean) / margin
        return if (i.signal == OutlookSignal.RESTING_HR) -raw else raw
    }

    /** Section 10.1 written out once more, differently: the oracle. */
    private fun oracle(inputs: List<SignalInput>, medication: Boolean?): Pair<OutlookState, OutlookLevel?> {
        val counted = inputs.filter { !(medication == true && (it.signal == OutlookSignal.HRV || it.signal == OutlookSignal.RESTING_HR)) }
        val sleep = counted.first { it.signal == OutlookSignal.SLEEP }
        val wake = counted.first { it.signal == OutlookSignal.BODY_BATTERY_AT_WAKE }
        val extras = counted.filter { it.signal == OutlookSignal.HRV || it.signal == OutlookSignal.RESTING_HR }
        if (sleep.value == null || wake.value == null) return OutlookState.WAITING to null
        if (extras.isNotEmpty() && extras.all { it.value == null }) return OutlookState.WAITING to null
        if (zOf(sleep) == null || zOf(wake) == null || (extras.isNotEmpty() && extras.all { zOf(it) == null })) return OutlookState.LEARNING to null
        val zs = counted.mapNotNull { zOf(it) }
        val mean = zs.average()
        return OutlookState.READY to when {
            mean <= -0.5 -> OutlookLevel.LOWER
            mean >= 0.5 -> OutlookLevel.HIGHER
            else -> OutlookLevel.USUAL
        }
    }

    @Test
    fun `EB8 the outlook is the written rule over many own-data worlds and each outcome occurs`() {
        val random = Random(34)
        val seen = mutableSetOf<Any>()
        repeat(2000) {
            val inputs = world(random)
            val medication = listOf(null, false, true)[random.nextInt(3)]
            val got = EnergyOutlook.of(inputs, medication)
            val (state, level) = oracle(inputs, medication)
            assertThat(got.state).isEqualTo(state)
            assertThat(got.level).isEqualTo(level)
            assertThat(got.learningDays != null).describedAs("learningDays only when LEARNING").isEqualTo(state == OutlookState.LEARNING)
            seen += level ?: state
        }
        assertThat(seen).describedAs("non-vacuity: every outcome occurs").containsExactlyInAnyOrder(
            OutlookLevel.LOWER, OutlookLevel.USUAL, OutlookLevel.HIGHER, OutlookState.LEARNING, OutlookState.WAITING,
        )
    }

    @Test
    fun `EB8 the word of every signal says on which side of the person's usual the value lies`() {
        val random = Random(37)
        val seen = mutableSetOf<Pair<OutlookSignal, EnergyComparison>>()
        repeat(2000) {
            val inputs = world(random)
            val got = EnergyOutlook.of(inputs, heartRateMedication = false)
            if (got.state != OutlookState.READY) return@repeat
            for (input in inputs) {
                val cmp = got.signals.single { it.key == input.signal }.cmp
                val value = input.value
                val mean = input.mean
                if (value == null || mean == null) {
                    assertThat(cmp).describedAs("$input").isNull()
                    continue
                }
                val half = (if (input.sd != null && input.sd > 0) input.sd else input.fallbackMargin) / 2
                val expected = if (value <= mean - half) EnergyComparison.BELOW else if (value >= mean + half) EnergyComparison.ABOVE else EnergyComparison.WITHIN
                assertThat(cmp).describedAs("$input").isEqualTo(expected)
                seen += input.signal to expected
            }
        }
        assertThat(seen).describedAs("non-vacuity: every word occurs for every signal").hasSize(OutlookSignal.entries.size * EnergyComparison.entries.size)
    }

    @Test
    fun `EB8 a better value for one signal never lowers the level`() {
        val random = Random(35)
        var checked = 0
        repeat(2000) {
            val inputs = world(random)
            val medication = random.nextBoolean()
            val before = EnergyOutlook.of(inputs, medication)
            val which = random.nextInt(inputs.size)
            val input = inputs[which]
            val value = input.value ?: return@repeat
            // better for the person: more sleep, HRV, Body Battery; a lower resting HR
            val better = if (input.signal.higherIsBetter) value + random.nextInt(1, 30) else value - random.nextInt(1, 30)
            val after = EnergyOutlook.of(inputs.mapIndexed { i, s -> if (i == which) s.copy(value = better) else s }, medication)
            val levelBefore = before.level
            val levelAfter = after.level
            if (levelBefore != null && levelAfter != null) {
                assertThat(levelAfter.ordinal).describedAs("$before -> $after").isGreaterThanOrEqualTo(levelBefore.ordinal)
                checked++
            }
        }
        assertThat(checked).describedAs("non-vacuity").isGreaterThan(300)
    }

    @Test
    fun `EB8 with medication yes the outlook is the same for every HRV and resting HR value`() {
        val random = Random(36)
        var checked = 0
        repeat(1000) {
            val inputs = world(random)
            val other = inputs.map {
                if (it.signal == OutlookSignal.HRV || it.signal == OutlookSignal.RESTING_HR) {
                    it.copy(value = random.nextInt(0, 120), mean = random.nextInt(0, 120).toDouble(), sd = random.nextInt(0, 20).toDouble(), days = random.nextInt(0, 29))
                } else {
                    it
                }
            }
            val a = EnergyOutlook.of(inputs, true)
            val b = EnergyOutlook.of(other, true)
            assertThat(b.state).isEqualTo(a.state)
            assertThat(b.level).isEqualTo(a.level)
            assertThat(b.learningDays).isEqualTo(a.learningDays)
            assertThat(b.signals.filter { !it.excluded }).isEqualTo(a.signals.filter { !it.excluded })
            if (a.level != null) checked++
        }
        assertThat(checked).describedAs("non-vacuity: READY worlds were compared").isGreaterThan(200)
    }
}
