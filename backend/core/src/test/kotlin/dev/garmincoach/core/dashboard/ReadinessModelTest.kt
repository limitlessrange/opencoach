package dev.garmincoach.core.dashboard

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ReadinessModelTest {
    @Test
    fun `weights add up to one hundred hundredths`() {
        assertThat(FactorKey.entries.sumOf { ReadinessModel.weightOf(it) }).isEqualTo(100)
    }

    @Test
    fun `hrv at exactly balancedLow scores 100`() {
        assertThat(ReadinessModel.hrvSubScore(52, 45, 52)).isEqualTo(100.0)
        assertThat(ReadinessModel.hrvSubScore(90, 45, 52)).isEqualTo(100.0)
    }

    @Test
    fun `hrv between lowUpper and balancedLow interpolates from 60`() {
        assertThat(ReadinessModel.hrvSubScore(45, 45, 52)).isEqualTo(60.0)
        assertThat(ReadinessModel.hrvSubScore(49, 45, 52)).isEqualTo(60.0 + 40.0 * 4 / 7)
    }

    @Test
    fun `hrv below lowUpper scales linearly to zero`() {
        assertThat(ReadinessModel.hrvSubScore(30, 45, 52)).isEqualTo(40.0)
        assertThat(ReadinessModel.hrvSubScore(0, 45, 52)).isEqualTo(0.0)
    }

    @Test
    fun `resting hr delta zero or negative scores 100, plus one scores 90, plus ten or more scores 0`() {
        assertThat(ReadinessModel.restingHrSubScore(50, 50.0)).isEqualTo(100.0)
        assertThat(ReadinessModel.restingHrSubScore(45, 50.0)).isEqualTo(100.0)
        assertThat(ReadinessModel.restingHrSubScore(51, 50.0)).isEqualTo(90.0)
        assertThat(ReadinessModel.restingHrSubScore(60, 50.0)).isEqualTo(0.0)
        assertThat(ReadinessModel.restingHrSubScore(70, 50.0)).isEqualTo(0.0)
    }

    @Test
    fun `resting hr delta uses the unrounded baseline`() {
        // mean 50.04 rounds to 50.0, but delta 0.96 must give 90.4, not 90.0
        assertThat(ReadinessModel.restingHrSubScore(51, 50.04)).isEqualTo(100.0 - 10.0 * (51 - 50.04))
    }

    @Test
    fun `load ratio at exactly 1_3 scores 100 and above it drops 200 per unit down to zero`() {
        assertThat(ReadinessModel.loadSubScore(1.3)).isEqualTo(100.0)
        assertThat(ReadinessModel.loadSubScore(1.5)).isEqualTo(100.0 - 200.0 * (1.5 - 1.3))
        assertThat(ReadinessModel.loadSubScore(1.8)).isEqualTo(0.0)
        assertThat(ReadinessModel.loadSubScore(3.0)).isEqualTo(0.0)
    }

    private fun present(v: Double) = FactorEval.Present(v, null, v)
    private val missing = FactorEval.Missing(MissingReason.NO_DATA)
    private fun evals(vararg p: Pair<FactorKey, FactorEval>) =
        FactorKey.entries.associateWith { missing } + p.toMap()

    @Test
    fun `bands switch at 75 and 50`() {
        assertThat(ReadinessModel.bandOf(75)).isEqualTo(ReadinessBand.READY)
        assertThat(ReadinessModel.bandOf(74)).isEqualTo(ReadinessBand.MODERATE)
        assertThat(ReadinessModel.bandOf(50)).isEqualTo(ReadinessBand.MODERATE)
        assertThat(ReadinessModel.bandOf(49)).isEqualTo(ReadinessBand.TAKE_IT_EASY)
    }

    @Test
    fun `coverage of exactly 0_60 is sufficient`() {
        val r = ReadinessModel.assess(evals(FactorKey.SLEEP to present(80.0), FactorKey.HRV to present(80.0), FactorKey.LOAD to present(80.0)))
        assertThat(r.coverage).isEqualTo(0.65)
        val exact = ReadinessModel.assess(evals(FactorKey.SLEEP to present(80.0), FactorKey.RESTING_HR to present(80.0), FactorKey.LOAD to present(80.0)))
        assertThat(exact.coverage).isEqualTo(0.60)
        assertThat(exact.status).isEqualTo(ReadinessStatus.OK)
        assertThat(exact.score).isEqualTo(80)
    }

    @Test
    fun `coverage of 0_55 is insufficient but keeps the factor details`() {
        val r = ReadinessModel.assess(evals(FactorKey.SLEEP to present(80.0), FactorKey.HRV to present(80.0)))
        assertThat(r.coverage).isEqualTo(0.55)
        assertThat(r.status).isEqualTo(ReadinessStatus.INSUFFICIENT_DATA)
        assertThat(r.score).isNull()
        assertThat(r.band).isNull()
        val sleep = r.factors.first { it.key == FactorKey.SLEEP }
        assertThat(sleep.status).isEqualTo(FactorStatus.OK)
        assertThat(sleep.subScore).isEqualTo(80.0)
        assertThat(sleep.effectiveWeight).isEqualTo(0.55)
    }

    @Test
    fun `without sleep and hrv the readiness is insufficient even though other factors are present`() {
        // Absent SLEEP and HRV implies coverage <= 0.45 (the other three weigh 0.20 + 0.15 + 0.10), which is already below
        // the 0.60 minimum, so the "SLEEP or HRV required" rule cannot be observed on its own through the model.
        val r = ReadinessModel.assess(
            evals(FactorKey.RESTING_HR to present(90.0), FactorKey.BODY_BATTERY to present(90.0), FactorKey.LOAD to present(90.0)),
        )
        assertThat(r.coverage).isEqualTo(0.45)
        assertThat(r.status).isEqualTo(ReadinessStatus.INSUFFICIENT_DATA)
        assertThat(r.score).isNull()
    }

    @Test
    fun `factors are always five in fixed order and missing ones carry no values`() {
        val r = ReadinessModel.assess(evals(FactorKey.SLEEP to present(80.0), FactorKey.HRV to present(80.0), FactorKey.RESTING_HR to present(80.0)))
        assertThat(r.factors.map { it.key }).containsExactly(*FactorKey.entries.toTypedArray())
        val bb = r.factors.first { it.key == FactorKey.BODY_BATTERY }
        assertThat(bb.status).isEqualTo(FactorStatus.MISSING)
        assertThat(bb.missingReason).isEqualTo(MissingReason.NO_DATA)
        assertThat(bb.effectiveWeight).isEqualTo(0.0)
        assertThat(bb.value).isNull()
        assertThat(bb.subScore).isNull()
        assertThat(bb.contribution).isNull()
        assertThat(bb.weight).isEqualTo(0.15)
    }

    @Test
    fun `score is the rounded sum of the rounded contributions, not the rounded unrounded sum`() {
        // contributions: 85*.30=25.5, 100*.25=25.0, 100*.20=20.0, 73*.15=10.95->11.0, 100*.10=10.0
        // rounded sum 91.5 -> 92; unrounded sum 91.45 -> 91
        val r = ReadinessModel.assess(
            evals(
                FactorKey.SLEEP to present(85.0), FactorKey.HRV to present(100.0), FactorKey.RESTING_HR to present(100.0),
                FactorKey.BODY_BATTERY to present(73.0), FactorKey.LOAD to present(100.0),
            ),
        )
        assertThat(r.factors.map { it.contribution }).containsExactly(25.5, 25.0, 20.0, 11.0, 10.0)
        assertThat(r.score).isEqualTo(92)
        assertThat(r.band).isEqualTo(ReadinessBand.READY)
    }

    @Test
    fun `a sum of contributions ending in 5 rounds half up`() {
        val r = ReadinessModel.assess(
            evals(
                FactorKey.SLEEP to present(80.0), FactorKey.HRV to present(100.0), FactorKey.RESTING_HR to present(100.0),
                FactorKey.BODY_BATTERY to present(70.0), FactorKey.LOAD to present(100.0),
            ),
        )
        // 24.0 + 25.0 + 20.0 + 10.5 + 10.0 = 89.5 -> 90
        assertThat(r.score).isEqualTo(90)
        val odd = ReadinessModel.assess(
            evals(
                FactorKey.SLEEP to present(80.0), FactorKey.HRV to present(100.0), FactorKey.RESTING_HR to present(100.0),
                FactorKey.BODY_BATTERY to present(50.0), FactorKey.LOAD to present(100.0),
            ),
        )
        // 24 + 25 + 20 + 7.5 + 10 = 86.5 -> 87 (half-even: 86)
        assertThat(odd.score).isEqualTo(87)
    }

    @Test
    fun `weights are re-normalised over the present factors`() {
        val r = ReadinessModel.assess(evals(FactorKey.SLEEP to present(80.0), FactorKey.HRV to present(60.0), FactorKey.RESTING_HR to present(100.0)))
        // coverage 0.75: sleep 30/75=.40, hrv 25/75=.333.., rhr 20/75=.266..
        assertThat(r.factors.map { it.effectiveWeight }).containsExactly(0.4, 0.33, 0.27, 0.0, 0.0)
        assertThat(r.factors.map { it.contribution }).containsExactly(32.0, 20.0, 26.7, null, null)
        assertThat(r.score).isEqualTo(79)
    }
}
