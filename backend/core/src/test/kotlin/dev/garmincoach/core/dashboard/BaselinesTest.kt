package dev.garmincoach.core.dashboard

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import java.time.LocalDate

class BaselinesTest {
    private val d = LocalDate.of(2026, 11, 19)
    private fun series(vararg offsets: Pair<Long, Int>) = offsets.associate { d.minusDays(it.first) to it.second }

    private fun b7(s: Map<LocalDate, Int>) = Baselines.compute(s, d, 7, 4)
    private fun b28(s: Map<LocalDate, Int>) = Baselines.compute(s, d, 28, 14, withSd = true)
    private fun alternating(n: Int) = (1L..n.toLong()).associate { d.minusDays(it) to if (it % 2 == 0L) 10 else 20 }

    @Test
    fun `7 day baseline is invalid with 3 days and valid with 4`() {
        val three = b7(series(1L to 10, 2L to 20, 3L to 30))
        assertThat(three.valid).isFalse()
        assertThat(three.mean).isNull()
        assertThat(three.sampleDays).isEqualTo(3)
        val four = b7(series(1L to 10, 2L to 20, 3L to 30, 4L to 40))
        assertThat(four.valid).isTrue()
        assertThat(four.mean).isEqualTo(25.0)
    }

    @Test
    fun `28 day baseline is invalid with 13 days and valid with 14`() {
        val thirteen = b28((1L..13L).associate { d.minusDays(it) to 5 })
        assertThat(thirteen.valid).isFalse()
        assertThat(thirteen.mean).isNull()
        assertThat(thirteen.sampleDays).isEqualTo(13)
        val fourteen = b28((1L..14L).associate { d.minusDays(it) to 5 })
        assertThat(fourteen.valid).isTrue()
        assertThat(fourteen.mean).isEqualTo(5.0)
    }

    @Test
    fun `the day itself is excluded from its own baseline`() {
        val s = series(0L to 1000, 1L to 10, 2L to 10, 3L to 10, 4L to 10)
        assertThat(b7(s).mean).isEqualTo(10.0)
        assertThat(b7(s).sampleDays).isEqualTo(4)
    }

    @Test
    fun `the window reaches back exactly N days`() {
        val s = series(7L to 10, 8L to 1000, 1L to 10, 2L to 10, 3L to 10)
        assertThat(b7(s).sampleDays).isEqualTo(4)
        assertThat(b7(s).mean).isEqualTo(10.0)
        assertThat(b28(series(28L to 1, 29L to 1)).sampleDays).isEqualTo(1)
    }

    @Test
    fun `output mean is rounded half up to one decimal`() {
        val e = b7(series(1L to 78, 2L to 78, 3L to 78, 4L to 79))
        assertThat(e.mean).isEqualTo(78.25)
        assertThat(e.toBaseline().mean).isEqualTo(78.3)
    }

    @Test
    fun `sd is null with 13 days and present with 14`() {
        assertThat(b28(alternating(13)).sd).isNull()
        assertThat(b28(alternating(14)).sd).isNotNull()
    }

    @Test
    fun `sd is the sample SD (n-1), not the population SD`() {
        val e = b28(alternating(14))
        assertThat(e.sd).isCloseTo(Math.sqrt(14 * 25.0 / 13), within(1e-9))
        // population SD would be exactly 5.0
        assertThat(e.toBaseline().sd).isEqualTo(5.2)
    }

    @Test
    fun `sd of equal values is zero`() {
        assertThat(b28((1L..14L).associate { d.minusDays(it) to 7 }).sd).isEqualTo(0.0)
    }

    @Test
    fun `the day itself is excluded from the sd`() {
        val s = alternating(14) + (d to 1000)
        assertThat(b28(s).toBaseline().sd).isEqualTo(5.2)
    }

    @Test
    fun `sd is not computed for the 7 day window`() {
        assertThat(b7(alternating(7)).sd).isNull()
        assertThat(b7(alternating(7)).toBaseline().sd).isNull()
    }

    @Test
    fun `output sd is rounded half up to one decimal`() {
        // No integer series has an exact x.x5 SD (n-1 = 13 never divides into a tie), so the rounding is checked on the type.
        assertThat(ExactBaseline(78.0, 14, true, 0.25).toBaseline().sd).isEqualTo(0.3)
        assertThat(ExactBaseline(78.0, 14, true, 0.24).toBaseline().sd).isEqualTo(0.2)
    }
}
