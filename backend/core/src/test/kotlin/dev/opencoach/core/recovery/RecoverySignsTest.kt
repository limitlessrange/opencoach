package dev.opencoach.core.recovery

import dev.opencoach.core.call.dashboard
import dev.opencoach.core.call.metric
import dev.opencoach.core.call.noData
import dev.opencoach.core.call.worseMetric
import dev.opencoach.core.dashboard.HrvBand
import dev.opencoach.core.dashboard.EffectMetric
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.DynamicTest
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.nio.file.Files
import java.nio.file.Path

class RecoverySignsTest {
    private val cases: JsonNode = ObjectMapper().readTree(Files.readString(Path.of("../../docs/adr/0009-verdict-cases.json")))

    private fun JsonNode.intOrNull() = if (isNull) null else asInt()
    private fun JsonNode.doubleOrNull() = if (isNull) null else asDouble()

    @TestFactory
    fun `every shared parity case gets its expected verdict`(): List<DynamicTest> {
        val list = cases["cases"].toList()
        // Whatever the architect adds to the shared file is picked up; an empty file would silently test nothing.
        assertThat(list).isNotEmpty()
        return list.mapIndexed { i, c ->
            DynamicTest.dynamicTest("case $i: ${c["metric"].asString()} ${c["why"].asString()}") {
                val band = c["hrvBand"].let { b ->
                    if (b.isNull) null else HrvBand(null, b["balancedLow"].asInt(), b["balancedUpper"].asInt())
                }
                val valid = c["baseline7dValid"].asBoolean()
                val m = metric(
                    value = c["value"].intOrNull(),
                    mean = 60.0,
                    delta = c["deltaVs7d"].doubleOrNull(),
                    valid = valid,
                    sd = c["sd"].doubleOrNull(),
                )
                val verdict = RecoverySigns.verdict(EffectMetric.valueOf(c["metric"].asString()), m, band)
                assertThat(verdict.name).isEqualTo(c["expected"].asString())
            }
        }
    }

    @Test
    fun `fixed margins of the parity file equal the effect metric fallbacks`() {
        cases["fixedMargins"].properties().forEach { (name, v) ->
            assertThat(EffectMetric.valueOf(name).fallbackMargin).isEqualTo(v.asDouble())
        }
    }

    @Test
    fun `signs are always five in effect metric order with null numbers on no data`() {
        val d = dashboard(sleepScore = noData(), sleepDuration = worseMetric(EffectMetric.SLEEP_DURATION))
        val signs = RecoverySigns.of(d)
        assertThat(signs.map { it.metric }).containsExactlyElementsOf(EffectMetric.entries)
        val score = signs.first { it.metric == EffectMetric.SLEEP_SCORE }
        assertThat(score).isEqualTo(RecoverySign(EffectMetric.SLEEP_SCORE, SignVerdict.NO_DATA, null, null, null))
        val dur = signs.first { it.metric == EffectMetric.SLEEP_DURATION }
        assertThat(dur).isEqualTo(RecoverySign(EffectMetric.SLEEP_DURATION, SignVerdict.WORSE, 22320, 28800.0, -6480.0))
    }

    @Test
    fun `hrv balanced band applies to hrv only`() {
        val band = HrvBand(40, 50, 70)
        val d = dashboard(hrv = metric(52, 58.0, -6.0, sd = 4.0), restingHr = metric(55, 50.0, 5.0), hrvBand = band)
        val signs = RecoverySigns.of(d).associateBy { it.metric }
        assertThat(signs.getValue(EffectMetric.HRV).verdict).isEqualTo(SignVerdict.IN_LINE)
        assertThat(signs.getValue(EffectMetric.RESTING_HR).verdict).isEqualTo(SignVerdict.WORSE)
    }
}
