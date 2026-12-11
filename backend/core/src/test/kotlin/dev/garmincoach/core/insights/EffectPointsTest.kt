package dev.garmincoach.core.insights

import dev.garmincoach.core.dashboard.Rounding
import dev.garmincoach.core.owner.*
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0014 S12a: the dots and the card summary can never disagree. */
class EffectPointsTest {
    private val w = InsightsWorld()
    private val first = LocalDate.of(2025, 3, 1)

    private fun assertConsistent(evaluation: InsightsEvaluation, card: InsightCard) {
        val metric = checkNotNull(card.headline).metric
        val points = evaluation.sessionPoints(card)
        for (group in card.groups) {
            val mine = points.filter { it.group == group.key }
            val effect = group.effects.first { it.metric == metric }
            assertThat(mine).describedAs("points of ${group.key}").hasSize(effect.sampleSize)
            assertThat(Rounding.round(mine.sumOf { it.exactZ } / mine.size, 1)).isEqualTo(effect.effectSd)
            assertThat(Rounding.round(mine.sumOf { it.exactDelta } / mine.size, 1)).isEqualTo(effect.delta)
        }
        assertThat(points.map { it.startTimeLocal }).isSorted()
        assertThat(points).allSatisfy {
            assertThat(it.delta).isEqualTo(Rounding.round(it.exactDelta, 1))
            assertThat(it.z).isEqualTo(Rounding.round(it.exactZ, 2))
        }
    }

    @Test
    fun `a TYPE card has one ALL point per session with a value, matching its sample size and mean`() {
        val days = w.series("yoga", first, count = 6, hrv = 6)
        w.edit(days[2].plusDays(1)) { it.copy(hrvLastNight = it.hrvLastNight?.plus(3)) }
        w.edit(days[4].plusDays(1)) { it.copy(hrvLastNight = null) } // no value: no point, and not in the sample size
        val evaluation = w.service().evaluate(w.today)
        val card = evaluation.result.cards.first { it.kind == CardKind.TYPE && it.typeKey == "yoga" }
        val points = evaluation.sessionPoints(card)
        assertThat(points).hasSize(5).allMatch { it.group == GroupKey.ALL }
        assertThat(points.map { it.morning }).containsExactlyElementsOf(days.filterIndexed { i, _ -> i != 4 }.map { it.plusDays(1) })
        assertConsistent(evaluation, card)
    }

    @Test
    fun `a TIME_OF_DAY card has MORNING and EVENING points`() {
        w.series("running", first, count = 5, hour = 7, hrv = 2)
        w.series("running", first.plusDays(15), count = 5, hour = 19, hrv = 8)
        val evaluation = w.service().evaluate(w.today)
        val card = evaluation.result.cards.first { it.kind == CardKind.TIME_OF_DAY && it.typeKey == "running" }
        val points = evaluation.sessionPoints(card)
        assertThat(points.count { it.group == GroupKey.MORNING }).isEqualTo(5)
        assertThat(points.count { it.group == GroupKey.EVENING }).isEqualTo(5)
        assertConsistent(evaluation, card)
    }

    @Test
    fun `cards without a session group of their own have no points`() {
        w.series("yoga", first, count = 5, hrv = 6)
        val evaluation = w.service().evaluate(w.today)
        val recovery = evaluation.result.cards.first { it.kind == CardKind.RECOVERY }
        assertThat(evaluation.sessionPoints(recovery)).isEmpty()
    }
}
