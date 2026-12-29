package dev.opencoach.core.effect

import dev.opencoach.core.effect.PatternChance.Reading
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.math.abs

/** ADR 0034 section 19.1: the chance bar on its own, on made-up z values. */
class PatternChanceTest {
    private val start = LocalDate.parse("2026-06-01")

    /** Readings on consecutive dates from [offset], one per value. */
    private fun run(offset: Int, values: List<Double>) = values.mapIndexed { i, z -> Reading(start.plusDays((offset + i).toLong()), z) }

    /**
     * [blocks] rows of WITH and WITHOUT in turn, each [length] days long: WITH rows start at day 0, WITHOUT rows follow each. [with] and [without] give the z of
     * the i-th WITH and WITHOUT row (each repeated through its row), plus [jitter] on alternate days so the groups are not constant.
     */
    private fun alternating(blocks: Int, length: Int, with: (Int) -> Double, without: (Int) -> Double, jitter: Double = 0.0): Pair<List<Reading>, List<Reading>> {
        val w = mutableListOf<Reading>()
        val o = mutableListOf<Reading>()
        for (b in 0 until blocks) {
            for (k in 0 until length) {
                val sign = if (k % 2 == 0) jitter else -jitter
                w += Reading(start.plusDays((2L * b * length) + k), with(b) + sign)
                o += Reading(start.plusDays((2L * b * length) + length + k), without(b) + sign)
            }
        }
        return w to o
    }

    @Test
    fun `T of the expansion is within 0-02 of the published table at its six degrees of freedom`() {
        val table = mapOf(8 to 4.501, 10 to 4.144, 20 to 3.552, 30 to 3.385, 60 to 3.232, 120 to 3.160)

        for ((df, published) in table) assertThat(abs(PatternChance.threshold(df) - published)).describedAs("df $df").isLessThanOrEqualTo(0.02)
    }

    @Test
    fun `T for what the watch measured is within 0-03 of the published 0-1 percent table`() {
        val table = mapOf(8 to 5.041, 10 to 4.587, 20 to 3.850, 30 to 3.646, 60 to 3.460, 120 to 3.373)

        for ((df, published) in table) {
            assertThat(abs(PatternChance.threshold(df, PatternChance.Bar.MEASURED) - published)).describedAs("df $df").isLessThanOrEqualTo(0.03)
        }
    }

    @Test
    fun `a difference between the two bars passes for an activity and not for what the watch measured`() {
        // 12 and 12 stretches (df 22): the bars are 3.50 and 3.79, |d| / se is about 3.65
        val (w, o) = alternating(blocks = 12, length = 4, with = { 0.6 }, without = { 0.0 }, jitter = 0.8)

        assertThat(PatternChance.passes(w, o)).isTrue()
        assertThat(PatternChance.passes(w, o, PatternChance.Bar.MEASURED)).isFalse()
    }

    @Test
    fun `a clear difference over many stretches passes`() {
        val (w, o) = alternating(blocks = 12, length = 2, with = { 1.0 }, without = { 0.0 }, jitter = 0.3)

        assertThat(PatternChance.passes(w, o)).isTrue()
    }

    @Test
    fun `two blocks of 7 days with a big difference give no card - 14 days are only 2 stretches`() {
        val with = run(0, List(7) { 2.0 + (if (it % 2 == 0) 0.1 else -0.1) }) + run(28, List(7) { 2.0 + (if (it % 2 == 0) 0.1 else -0.1) })
        val without = run(7, List(21) { 0.0 + (if (it % 2 == 0) 0.1 else -0.1) }) + run(35, List(40) { 0.0 + (if (it % 2 == 0) 0.1 else -0.1) })

        assertThat(with).hasSize(14)
        assertThat(PatternChance.passes(with, without)).isFalse()
    }

    @Test
    fun `fewer than 5 stretches on either side is no pass, however big the difference`() {
        val (w, o) = alternating(blocks = 4, length = 6, with = { 3.0 }, without = { 0.0 }, jitter = 0.1)

        assertThat(w).hasSize(24)
        assertThat(PatternChance.passes(w, o)).describedAs("4 and 4 stretches").isFalse()
        val (w5, o5) = alternating(blocks = 5, length = 6, with = { 3.0 }, without = { 0.0 }, jitter = 0.1)
        assertThat(PatternChance.passes(w5, o5)).describedAs("5 and 5 stretches").isTrue()
    }

    @Test
    fun `fewer than 5 observations on either side is no pass`() {
        val with = run(0, listOf(3.0, 3.1, 2.9, 3.0))
        val without = run(10, List(40) { if (it % 2 == 0) 0.1 else -0.1 })

        assertThat(PatternChance.passes(with, without)).isFalse()
        assertThat(PatternChance.passes(without, with)).isFalse()
    }

    @Test
    fun `rows of one group with only unobserved days between them are one stretch`() {
        // WITH on days 0-2 and 6-8 with nothing observed on days 3-5: the two rows join.
        val with = (0..2).map { Reading(start.plusDays(it.toLong()), 2.0 + it * 0.01) } + (6..8).map { Reading(start.plusDays(it.toLong()), 2.0 - it * 0.01) }
        val without = (9..20).map { Reading(start.plusDays(it.toLong()), 0.0 + (it % 2) * 0.01) }

        // one stretch of WITH, one of WITHOUT: nowhere near 5
        assertThat(PatternChance.passes(with, without)).isFalse()
    }

    @Test
    fun `constant z in both groups gives no pass and no NaN`() {
        val (w, o) = alternating(blocks = 12, length = 2, with = { 1.0 }, without = { 0.0 })

        assertThat(w.all { it.z == 1.0 } && o.all { it.z == 0.0 }).isTrue()
        assertThat(PatternChance.passes(w, o)).isFalse()
    }

    @Test
    fun `a difference that rounds below 0-5 is no pass however sure it is`() {
        val (small, smallO) = alternating(blocks = 12, length = 2, with = { 0.44 }, without = { 0.0 }, jitter = 0.01)
        val (enough, enoughO) = alternating(blocks = 12, length = 2, with = { 0.46 }, without = { 0.0 }, jitter = 0.01)

        assertThat(PatternChance.passes(small, smallO)).describedAs("d 0.44 shows 0.4").isFalse()
        assertThat(PatternChance.passes(enough, enoughO)).describedAs("d 0.46 shows 0.5").isTrue()
    }

    @Test
    fun `the stretch-based error holds back what only looks sure per day`() {
        // WITH rows sit at 2 and 0 in turn (each day of a row the same), WITHOUT rows at about 0: per day 30 against 30 days with d = 1 look sure (se ~ 0.19),
        // but each group is only 6 rows whose own level moves by 2: se by stretches ~ 0.45, below the bar
        val (w, o) = alternating(blocks = 6, length = 5, with = { if (it % 2 == 0) 2.0 else 0.0 }, without = { 0.0 }, jitter = 0.05)

        assertThat(w).hasSize(30)
        assertThat(PatternChance.passes(w, o)).isFalse()
    }

    @Test
    fun `the bar is the 0-2 percent value of t at the stretch count, not a fixed one`() {
        // 5 and 5 stretches (df 8, T 4.50) and 12 and 12 (df 22, T 3.50), both with |d| / se of about 4.0: only the second clears its bar
        val (few, fewO) = alternating(blocks = 5, length = 4, with = { 0.6 }, without = { 0.0 }, jitter = 0.46)
        val (many, manyO) = alternating(blocks = 12, length = 4, with = { 0.6 }, without = { 0.0 }, jitter = 0.72)

        assertThat(PatternChance.passes(few, fewO)).isFalse()
        assertThat(PatternChance.passes(many, manyO)).isTrue()
    }
}
