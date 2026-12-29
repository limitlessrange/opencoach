package dev.opencoach.core.status

import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.insights.CardKind
import dev.opencoach.core.insights.CardStatus
import dev.opencoach.core.insights.Headline
import dev.opencoach.core.insights.InsightCard
import dev.opencoach.core.insights.InsightsEvaluation
import dev.opencoach.core.insights.InsightsResult
import dev.opencoach.core.workout.Intensity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0014 S12 with ADR 0008 amendment #337 point 5. */
class EffectOfTheDayRuleTest {
    private fun card(type: String, fixedDays: Boolean) = InsightCard(
        "TYPE:$type", CardKind.TYPE, type, CardStatus.OK, Strength.CLEAR, 9, 0, Headline(EffectMetric.HRV, 4.0, 1.0, Valence.BETTER), null, emptyList(), emptyList(), fixedDays,
    )

    private fun pick(vararg cards: InsightCard) = EffectOfTheDayRule.pick(
        InsightsEvaluation(InsightsResult(LocalDate.of(2026, 11, 20), 5, cards.toList()), { emptyList() }),
        cards.map { FitOk(it.typeKey, Intensity.LIGHT, 3) },
    )?.card?.id

    @Test
    fun `the first ranked card with fixed days is skipped for the next one that fits today`() {
        assertThat(pick(card("yoga", fixedDays = false), card("run", fixedDays = false))).isEqualTo("TYPE:yoga")
        assertThat(pick(card("yoga", fixedDays = true), card("run", fixedDays = false))).isEqualTo("TYPE:run")
        assertThat(pick(card("yoga", fixedDays = true))).isNull()
    }
}
