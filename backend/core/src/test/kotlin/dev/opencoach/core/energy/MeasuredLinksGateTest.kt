package dev.opencoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Random

/** ADR 0034 section 21.10 (EB7): when there is a card, how often chance makes one, and whether a real link is found. Seeded, made-up people. */
class MeasuredLinksGateTest {
    private val phis = listOf(0.2, 0.7, 0.95)

    private fun linksOf(world: PatternsWorld): MeasuredLinks = checkNotNull(MeasuredLinks.of(world))

    @Test
    fun `EB7 predicate - a card exists exactly when a pair passes, with the part, the direction and the counts of the largest difference`() {
        var withCard = 0
        var without = 0
        var highDaysNamed = 0
        var undecided = 0
        var chosen = 0 // values with two or three parts that pass
        for (seed in 0 until 120) {
            val r = Random(21_000L + seed)
            val world = MeasuredWorlds.page(
                r, phis[seed % 3], link = listOf(0.0, 0.5, 0.8, -0.8)[seed % 4], weekend = seed % 2 * 1.0, filledIn = listOf(0.3, 0.6, 0.9)[seed / 3 % 3],
                linkOfMind = listOf(0.0, -0.9, 0.6)[seed / 4 % 3],
            ).let { if (seed % 5 == 0) swapSleepAndStress(it) else it }
            val links = linksOf(world)
            for (value in MeasuredValue.entries) {
                val pairs = MeasuredOracle.pairs(world, value)
                if (pairs.any { it.verdict == MeasuredOracle.Verdict.UNDECIDED }) {
                    undecided++
                    continue
                }
                if (pairs.count { it.verdict == MeasuredOracle.Verdict.PASSES } > 1) chosen++
                val best = pairs.filter { it.verdict == MeasuredOracle.Verdict.PASSES }.maxByOrNull { Math.abs(it.d) }
                val card = links.cards.singleOrNull { it.value == value }
                val at = "seed $seed, $value"
                if (best == null) {
                    without++
                    assertThat(card == null).describedAs("$at: no card").isTrue()
                    continue
                }
                withCard++
                if (value == MeasuredValue.STRESS) highDaysNamed++
                assertThat(card != null).describedAs("$at: a card").isTrue()
                checkNotNull(card)
                assertThat(card.part).describedAs(at).isEqualTo(best.part)
                // d = low days minus high days: on the days the sentence names the score is lower when d < 0, for stress (the high days) when d > 0
                val lower = if (value == MeasuredValue.STRESS) best.d > 0 else best.d < 0
                assertThat(card.direction).describedAs(at).isEqualTo(if (lower) MeasuredDirection.LOWER else MeasuredDirection.HIGHER)
                assertThat(listOf(card.lowDays, card.highDays)).describedAs(at).isEqualTo(listOf(best.lowDays, best.highDays))
            }
        }
        println("EB7 measured predicate: withCard=$withCard without=$without highDaysNamed=$highDaysNamed chosen=$chosen undecided=$undecided")

        assertThat(undecided).describedAs("values left out because the bar is too near").isLessThanOrEqualTo(24)
        assertThat(chosen).describedAs("non-vacuity: values with more than one part that passes").isGreaterThanOrEqualTo(10)
        assertThat(withCard).describedAs("non-vacuity: values with a card").isGreaterThanOrEqualTo(20)
        assertThat(without).describedAs("non-vacuity: values without one").isGreaterThanOrEqualTo(20)
        assertThat(highDaysNamed).describedAs("non-vacuity: cards about the high days").isGreaterThanOrEqualTo(3)
    }

    /** The same person with the linked series as stress instead of as sleep. */
    private fun swapSleepAndStress(w: PatternsWorld): PatternsWorld =
        MeasuredWorlds.world(w.batteryScores, w.stressAvg, w.bodyBatteryAtWake, w.sleepSeconds, w.lowest)

    /** Pages without any link: the values with a card, and those with one when the weekday is not taken off. */
    private fun cardsWithoutLink(pages: Int, seed: Long, weekend: Double): Pair<Int, Int> {
        var cards = 0
        var uncorrected = 0
        for (page in 0 until pages) {
            val world = MeasuredWorlds.page(Random(seed + page), phis[page % 3], weekend = weekend)
            cards += linksOf(world).cards.size
            uncorrected += MeasuredValue.entries.count { value ->
                MeasuredOracle.pairs(world, value, takeWeekdayOff = false).any { it.verdict == MeasuredOracle.Verdict.PASSES }
            }
        }
        return cards to uncorrected
    }

    @Test
    fun `EB7 chance gate - without any link at most 3 percent of the measured values get a card`() {
        val pages = 180
        val (cards, _) = cardsWithoutLink(pages, 35_300L, weekend = 0.0)
        println("EB7 measured chance gate: values=${pages * 4} cards=$cards")

        assertThat(cards).describedAs("cards of ${pages * 4} values").isLessThanOrEqualTo((pages * 4 * 0.03).toInt())
    }

    @Test
    fun `EB7 chance gate - also in the first weeks and with two days a week filled in at most 3 percent get a card`() {
        var cards = 0
        var firstWeeks = 0 // values that were really compared
        var sparseWeeks = 0
        for (page in 0 until 240) {
            val sparse = page % 2 == 1
            val world = MeasuredWorlds.page(Random(37_300L + page), phis[page % 3], weekend = page / 2 % 2 * 1.0, filledIn = if (sparse) 2.0 / 7 else 6.0 / 7)
            // the first 6 to 9 weeks of somebody: nothing was filled in before
            val start = MeasuredWorlds.TODAY.minusDays(7L * (6 + page / 4 % 4) - 1)
            val shown = if (sparse) world else withScores(world, world.batteryScores.mapValues { (_, s) -> s.filterKeys { it >= start } })
            val compared = MeasuredValue.entries.count { MeasuredOracle.isCompared(shown, it) }
            if (sparse) sparseWeeks += compared else firstWeeks += compared
            cards += linksOf(shown).cards.size
        }
        println("EB7 measured chance gate, first weeks and sparse: compared=$firstWeeks and $sparseWeeks of 480 each, cards=$cards")

        assertThat(cards).describedAs("cards of the values that were compared").isLessThanOrEqualTo(((firstWeeks + sparseWeeks) * 0.03).toInt())
        assertThat(firstWeeks).describedAs("non-vacuity: values compared in the first weeks").isGreaterThanOrEqualTo(200)
        assertThat(sparseWeeks).describedAs("non-vacuity: values compared with two days a week").isGreaterThanOrEqualTo(200)
    }

    private fun withScores(w: PatternsWorld, scores: Map<Battery, Map<java.time.LocalDate, Int>>) =
        MeasuredWorlds.world(scores, w.sleepSeconds, w.bodyBatteryAtWake, w.stressAvg, w.lowest)

    @Test
    fun `EB7 weekday gate - an ordinary weekend makes no links, and it would when the weekday stayed in`() {
        val pages = 120
        val (cards, uncorrected) = cardsWithoutLink(pages, 34_300L, weekend = 1.0)
        println("EB7 measured weekday gate: values=${pages * 4} cards=$cards uncorrected=$uncorrected")

        assertThat(cards).describedAs("cards of ${pages * 4} values").isLessThanOrEqualTo((pages * 4 * 0.03).toInt())
        assertThat(uncorrected).describedAs("non-vacuity: with the weekday left in, more than 15% of the values").isGreaterThan((pages * 4 * 0.15).toInt())
    }

    @Test
    fun `EB7 liveness - a link that is really there is found in at least 45 percent of the worlds, the right way round`() {
        val worlds = 120
        val found = found(worlds, 53_000L, filledIn = 6.0 / 7)
        println("EB7 measured liveness: worlds=$worlds found=$found")

        assertThat(found.toDouble() / worlds).describedAs("worlds with the card: $found of $worlds").isGreaterThanOrEqualTo(0.45)
    }

    @Test
    fun `EB7 liveness - with three days a week filled in a real link is still found in at least 12 percent of the worlds`() {
        val worlds = 240
        val found = found(worlds, 54_000L, filledIn = 3.0 / 7)
        println("EB7 measured liveness at 3 of 7 days: worlds=$worlds found=$found")

        assertThat(found.toDouble() / worlds).describedAs("worlds with the card: $found of $worlds").isGreaterThanOrEqualTo(0.12)
    }

    /** The worlds in which a true link of 0.5 between the night and Lichaam gets its own card. */
    private fun found(worlds: Int, seed: Long, filledIn: Double): Int = (0 until worlds).count { w ->
        linksOf(MeasuredWorlds.page(Random(seed + w), phis[w % 3], link = 0.5, filledIn = filledIn)).cards
            .any { it.value == MeasuredValue.SLEEP && it.part == Battery.BODY && it.direction == MeasuredDirection.LOWER }
    }
}
