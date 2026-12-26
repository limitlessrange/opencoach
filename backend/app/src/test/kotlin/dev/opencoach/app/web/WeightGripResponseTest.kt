package dev.opencoach.app.web

import dev.opencoach.core.weight.WeightGrip
import dev.opencoach.core.weight.WeightSlope
import dev.opencoach.core.weight.WeightSlopes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0048 R16: `weightGrip.reason` is the F24.10 value of `NoTrend` for SPARSE and null in every other state. */
class WeightGripResponseTest {
    private val today = LocalDate.of(2026, 12, 20)
    private fun weights(vararg daysAgoAndKg: Pair<Long, Double>) = daysAgoAndKg.associate { (d, kg) -> today.minusDays(d) to kg }

    @Test
    fun `too few weigh-ins say FEW`() {
        val slope = WeightSlopes.before(today, weights(3L to 90.0, 10L to 90.0, 20L to 90.0))

        assertThat(slope.grip).isEqualTo(WeightGrip.SPARSE)
        assertThat(slope.toGripResponse()).isEqualTo(WeightGripResponse("SPARSE", 3, "FEW"))
        assertThat(WeightSlopes.before(today, emptyMap()).toGripResponse()).isEqualTo(WeightGripResponse("SPARSE", 0, "FEW"))
    }

    @Test
    fun `enough weigh-ins over too short a period say SHORT`() {
        val slope = WeightSlopes.before(today, weights(1L to 90.0, 3L to 90.0, 5L to 90.0, 7L to 90.0))

        assertThat(slope.grip).isEqualTo(WeightGrip.SPARSE)
        assertThat(slope.toGripResponse()).isEqualTo(WeightGripResponse("SPARSE", 4, "SHORT"))
    }

    @Test
    fun `a weekly weigher is OK and a scattered series is NOISY, both without a reason`() {
        val ok = WeightSlopes.before(today, weights(1L to 90.0, 8L to 90.0, 15L to 90.0, 22L to 90.0))
        val noisy = WeightSlopes.before(today, (0 until 10).associate { today.minusDays(1L + 2 * it) to if (it % 2 == 0) 92.25 else 87.75 })

        assertThat(ok.toGripResponse()).isEqualTo(WeightGripResponse("OK", 4, null))
        assertThat(noisy.grip).isEqualTo(WeightGrip.NOISY)
        assertThat(noisy.toGripResponse()).isEqualTo(WeightGripResponse("NOISY", 10, null))
    }

    @Test
    fun `a SPARSE grip that NoTrend would call NOISY has no reason and so keeps the old sentence`() {
        // Cannot come out of WeightSlopes with the weight's own limits (ADR 0048 R16 check); the mapping holds should it ever.
        val odd = WeightSlope(kgPerDay = 0.0, seKgPerDay = 0.1, grip = WeightGrip.SPARSE, weighIns = 6, floorSeKgPerDay = 0.001)

        assertThat(odd.toGripResponse()).isEqualTo(WeightGripResponse("SPARSE", 6, null))
    }
}
