package dev.garmincoach.core.food

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/** ADR 0042 section 1 and ruling N1: `Nova.of` is the one cleaner; a bad NOVA is unknown, never an error. */
class NovaTest {
    @Test
    fun `an integral number 1 to 4 in any JSON number type becomes a Nova with the given source`() {
        for (group in 1..4) {
            for (value in listOf<Any>(group, group.toLong(), group.toDouble(), BigDecimal(group), BigDecimal("$group.0"))) {
                assertThat(Nova.of(value, NovaSource.OFF)).describedAs("$value (${value::class.simpleName})").isEqualTo(Nova(group, NovaSource.OFF))
            }
        }
        assertThat(Nova.of(3, NovaSource.USER)).isEqualTo(Nova(3, NovaSource.USER))
        assertThat(Nova.of(3, NovaSource.ESTIMATE)?.source).isEqualTo(NovaSource.ESTIMATE)
    }

    @Test
    fun `the strings 1 to 4 are read too, as Open Food Facts sometimes sends them`() {
        for (group in 1..4) assertThat(Nova.of("$group", NovaSource.OFF)).isEqualTo(Nova(group, NovaSource.OFF))
    }

    @Test
    fun `0, 5, a fraction, other text, a boolean, a list and null are unknown`() {
        val bad = listOf<Any?>(0, 5, -1, 7L, 0.0, 5.0, 2.5, BigDecimal("2.5"), Double.NaN, Double.POSITIVE_INFINITY, "x", "", "0", "5", "04", " 4", "4.0", true, listOf(4), mapOf("group" to 4), null)
        for (value in bad) assertThat(Nova.of(value, NovaSource.OFF)).describedAs("$value").isNull()
    }

    @Test
    fun `a Nova outside 1 to 4 cannot be built, so group and source are never half set`() {
        assertThatThrownBy { Nova(0, NovaSource.USER) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { Nova(5, NovaSource.USER) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { NovaEdit(5) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThat(NovaEdit(null).group).isNull()
    }
}
