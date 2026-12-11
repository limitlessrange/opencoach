package dev.garmincoach.core.dashboard

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class RoundingTest {
    @Test
    fun `ties round half up and not to even`() {
        assertThat(Rounding.round(0.25, 1)).isEqualTo(0.3)
        assertThat(Rounding.round(0.35, 1)).isEqualTo(0.4)
        assertThat(Rounding.round(0.125, 2)).isEqualTo(0.13)
        assertThat(Rounding.roundToInt(BigDecimal("2.5"))).isEqualTo(3)
        assertThat(Rounding.roundToInt(BigDecimal("90.5"))).isEqualTo(91)
    }

    @Test
    fun `values just below a tie round down`() {
        assertThat(Rounding.round(0.2499, 1)).isEqualTo(0.2)
    }
}
