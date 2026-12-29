package dev.opencoach.core.insights

import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.effect.Strength
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class InsightRankingTest {
    private fun ok(kind: CardKind, type: String, sd: Double, n: Int = 5, strength: Strength = Strength.CLEAR, fixedDays: Boolean = false) = InsightCard(
        "$kind:$type", kind, type, CardStatus.OK, strength, n, 0,
        Headline(EffectMetric.HRV, 1.0, sd, null), null, emptyList(), emptyList(), fixedDays,
    )

    private fun nd(kind: CardKind, type: String, n: Int) = InsightCard(
        "$kind:$type", kind, type, CardStatus.NOT_ENOUGH_DATA, null, n, 0, null, null, emptyList(), emptyList(), fixedDays = false,
    )

    private fun ids(cards: List<InsightCard>) = cards.map { it.id }

    @Test
    fun `ranks CLEAR by absolute effect then SMALL then NOT_ENOUGH_DATA`() {
        val ranked = InsightRanking.rank(
            listOf(
                nd(CardKind.TYPE, "a", 4),
                ok(CardKind.TYPE, "small", 0.4, strength = Strength.SMALL),
                ok(CardKind.TYPE, "mild", 0.8),
                ok(CardKind.TYPE, "negative", -1.5),
                nd(CardKind.TYPE, "b", 2),
            ),
        )
        assertThat(ids(ranked)).containsExactly("TYPE:negative", "TYPE:mild", "TYPE:small", "TYPE:a", "TYPE:b")
    }

    @Test
    fun `ties break by sample size then kind order then type key`() {
        val ranked = InsightRanking.rank(
            listOf(
                ok(CardKind.BACK_TO_BACK, "a", 1.0, n = 9),
                ok(CardKind.TYPE, "z", 1.0, n = 6),
                ok(CardKind.RECOVERY, "b", 1.0, n = 6),
                ok(CardKind.TYPE, "a", 1.0, n = 6),
                ok(CardKind.TIME_OF_DAY, "a", 1.0, n = 6),
            ),
        )
        assertThat(ids(ranked)).containsExactly("BACK_TO_BACK:a", "TYPE:a", "TYPE:z", "RECOVERY:b", "TIME_OF_DAY:a")
    }

    @Test
    fun `NOT_ENOUGH_DATA tail is ordered by sample size then kind then type key`() {
        val ranked = InsightRanking.rank(
            listOf(nd(CardKind.TYPE, "b", 3), nd(CardKind.RECOVERY, "a", 4), nd(CardKind.TYPE, "a", 3)),
        )
        assertThat(ids(ranked)).containsExactly("RECOVERY:a", "TYPE:a", "TYPE:b")
    }

    @Test
    fun `top three takes chooses distinct types first then fills and returns rank order`() {
        val ranked = InsightRanking.rank(
            listOf(
                ok(CardKind.TYPE, "yoga", 2.0),
                ok(CardKind.RECOVERY, "yoga", 1.5),
                ok(CardKind.BACK_TO_BACK, "yoga", 1.2),
                ok(CardKind.TYPE, "run", 1.0),
            ),
        )
        assertThat(ids(InsightRanking.top(ranked))).containsExactly("TYPE:yoga", "RECOVERY:yoga", "TYPE:run")
    }

    @Test
    fun `top three skips SMALL and NOT_ENOUGH_DATA and is empty when none is clear`() {
        val ranked = InsightRanking.rank(listOf(ok(CardKind.TYPE, "a", 0.3, strength = Strength.SMALL), nd(CardKind.TYPE, "b", 2)))
        assertThat(InsightRanking.top(ranked)).isEmpty()
        assertThat(InsightRanking.top(emptyList())).isEmpty()
    }

    @Test
    fun `a card with fixed days keeps its place in the ranking but is never in the top three (ADR 0008 amendment 337)`() {
        val ranked = InsightRanking.rank(
            listOf(
                ok(CardKind.TYPE, "fixed", 2.0, fixedDays = true),
                ok(CardKind.TYPE, "yoga", 1.5),
                ok(CardKind.RECOVERY, "fixed", 1.2, fixedDays = true),
                ok(CardKind.TYPE, "run", 1.0),
            ),
        )
        assertThat(ids(ranked)).containsExactly("TYPE:fixed", "TYPE:yoga", "RECOVERY:fixed", "TYPE:run")
        assertThat(ids(InsightRanking.top(ranked))).containsExactly("TYPE:yoga", "TYPE:run")
    }

    @Test
    fun `top three is capped at three`() {
        val ranked = InsightRanking.rank((1..5).map { ok(CardKind.TYPE, "t$it", it.toDouble()) })
        assertThat(InsightRanking.top(ranked)).hasSize(3)
    }
}
