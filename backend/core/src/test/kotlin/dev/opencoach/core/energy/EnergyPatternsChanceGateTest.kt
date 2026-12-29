package dev.opencoach.core.energy

import dev.opencoach.core.effect.EffectSeries
import dev.opencoach.core.effect.EffectStats
import dev.opencoach.core.effect.Valence
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Random
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * ADR 0034 section 19.7, the chance gate and the liveness of the bar over 26 weeks, on seeded made-up series. The series and the items are generated here
 * and call no production arithmetic; only the old rule's reference (the non-vacuity) reads the ADR 0010 engine, which is that rule.
 */
class EnergyPatternsChanceGateTest {
    private val today = LocalDate.parse("2026-12-07")
    private val from = today.minusDays(181)
    private val far = today.minusDays(210)
    private val allDays = generateSequence(far) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
    private val window = allDays.filter { it >= from }

    /** The seven daily series of the 11 metrics, by date; some days missing. */
    private class Series(
        val body: Map<LocalDate, Int>, val feeling: Map<LocalDate, Int>, val mind: Map<LocalDate, Int>, val wake: Map<LocalDate, Int>,
        val over: Map<LocalDate, Int>, val fatigue: Map<LocalDate, Int>, val lowest: Map<LocalDate, Int>,
    )

    /** An AR(1) path with unit variance and lag-1 correlation [phi]. */
    private fun ar1(r: Random, phi: Double): DoubleArray {
        val x = DoubleArray(allDays.size)
        x[0] = r.nextGaussian()
        for (t in 1 until x.size) x[t] = phi * x[t - 1] + sqrt(1 - phi * phi) * r.nextGaussian()
        return x
    }

    /** Seven series that share half their variance (so they correlate with each other) and each with itself at lag 1 = [phi]; [fatigueEffect] is added to the check the given days. */
    private fun series(r: Random, phi: Double, fatigueEffect: Set<LocalDate> = emptySet()): Series {
        val common = ar1(r, phi)
        val paths = List(7) { k ->
            val own = ar1(r, phi)
            DoubleArray(allDays.size) { t -> sqrt(0.5) * common[t] + sqrt(0.5) * own[t] + (if (k == 5 && allDays[t] in fatigueEffect) 1.0 else 0.0) }
        }
        fun make(k: Int, map: (Double) -> Int?): Map<LocalDate, Int> =
            allDays.indices.filter { r.nextInt(100) >= 8 }.mapNotNull { t -> map(paths[k][t])?.let { allDays[t] to it } }.toMap()
        fun clamp(v: Double, lo: Int, hi: Int) = v.roundToInt().coerceIn(lo, hi)
        return Series(
            body = make(0) { clamp(50 + 25 * it, 0, 100) }, feeling = make(1) { clamp(50 + 25 * it, 0, 100) }, mind = make(2) { clamp(50 + 25 * it, 0, 100) },
            wake = make(3) { clamp(60 + 12 * it, 0, 100) }, over = make(4) { if (it > 0.3) 1 else 0 }, fatigue = make(5) { clamp(3 + it, 1, 5) },
            lowest = make(6) { clamp(40 + 12 * it, 0, 100) }.filterKeys { it < today },
        )
    }

    private fun moment(date: LocalDate, category: FixedCategory?, own: Long?) = EnergyMoment(
        UUID.nameUUIDFromBytes("$date/$category/$own".toByteArray()), category, own, date.atTime(10, 0).toInstant(ZoneOffset.UTC), date, null,
    )

    private val ownCategories = (1L..6L).map { OwnCategory(it, "own$it", CategoryIcon.STAR, archived = it % 2 == 0L) }

    private fun worldOf(s: Series, itemDays: Map<EnergyItem, Set<LocalDate>>): PatternsWorld {
        val moments = itemDays.flatMap { (item, dates) ->
            dates.map { d -> moment(d, item.code?.let { FixedCategory.valueOf(it) }, item.ownCategory) }
        }
        val scores = mapOf(Battery.BODY to s.body, Battery.FEELING to s.feeling, Battery.MIND to s.mind)
        return PatternsWorld(
            today, from, moments.map { MomentWithEffect(it, null) }, ownCategories, emptySet(), s.fatigue, emptyMap(), s.wake, s.lowest, emptyList(), emptyList(), emptySet(),
            null, allDays.toSet(), scores, s.over,
        )
    }

    private fun item(c: FixedCategory) = EnergyItem(ItemKind.CATEGORY, c.name, null)
    private fun own(id: Long) = EnergyItem(ItemKind.OWN, null, id)

    /** [blocks] runs of 3 to 10 days at random places of the window. */
    private fun blockDays(r: Random, blocks: Int): Set<LocalDate> {
        val days = mutableSetOf<LocalDate>()
        repeat(blocks) {
            val length = 3 + r.nextInt(8)
            val start = r.nextInt(window.size - length)
            for (i in 0 until length) days += window[start + i]
        }
        return days
    }

    /** The old rule (ADR 0010 section 3), for the non-vacuity only: the usable metric with the largest |d| shows when its d rounds to 0.5. */
    private fun oldRuleCard(s: Series, with: Set<LocalDate>, without: Set<LocalDate>): Boolean {
        val series = mapOf(
            EnergyMetric.BODY_NEXT to s.body, EnergyMetric.FEELING_NEXT to s.feeling, EnergyMetric.MIND_NEXT to s.mind, EnergyMetric.BB_WAKE_NEXT to s.wake,
            EnergyMetric.OVER_LIMIT_NEXT to s.over, EnergyMetric.FATIGUE_NEXT to s.fatigue, EnergyMetric.LOWEST_SAME to s.lowest, EnergyMetric.BODY_SAME to s.body,
            EnergyMetric.FEELING_SAME to s.feeling, EnergyMetric.MIND_SAME to s.mind, EnergyMetric.FATIGUE_SAME to s.fatigue,
        )
        fun meanZ(m: EnergyMetric, group: Set<LocalDate>): Double? {
            val present = group.filter { if (m.sameDay) it <= today.minusDays(1) else it.plusDays(1) <= today }
                .mapNotNull { EffectSeries.observationOf(series.getValue(m), if (m.sameDay) it else it.plusDays(1), m.fallbackMargin) }
            return EffectStats.aggregate(present).meanZ
        }
        var best = 0.0
        var found = false
        for (m in EnergyMetric.entries) {
            val a = meanZ(m, with) ?: continue
            val c = meanZ(m, without) ?: continue
            if (!found || abs(a - c) > abs(best)) best = a - c
            found = true
        }
        return found && abs(best) >= 0.45
    }

    /** Student's t at 0.2% by the closed expansion of section 19.1, written again here (the gate calls no production arithmetic). */
    private fun tBar(df: Int): Double {
        val z = 3.090232
        val d = df.toDouble()
        return z + (z * z * z + z) / (4 * d) + (5 * Math.pow(z, 5.0) + 16 * z * z * z + 3 * z) / (96 * d * d) +
            (3 * Math.pow(z, 7.0) + 19 * Math.pow(z, 5.0) + 17 * z * z * z - 15 * z) / (384 * d * d * d)
    }

    /**
     * Section 19.7's second non-vacuity: with single days as proofs, i.e. `se1` only and `df = n1 + n2 - 2`, does some metric of the item pass? The other
     * conditions of the bar stay (5 observations and 5 stretches per group, a rounded |d| of 0.5), so the stretch-based error is the only thing taken out.
     */
    private fun singleDayCard(s: Series, with: Set<LocalDate>, without: Set<LocalDate>): Boolean {
        val series = mapOf(
            EnergyMetric.BODY_NEXT to s.body, EnergyMetric.FEELING_NEXT to s.feeling, EnergyMetric.MIND_NEXT to s.mind, EnergyMetric.BB_WAKE_NEXT to s.wake,
            EnergyMetric.OVER_LIMIT_NEXT to s.over, EnergyMetric.FATIGUE_NEXT to s.fatigue, EnergyMetric.LOWEST_SAME to s.lowest, EnergyMetric.BODY_SAME to s.body,
            EnergyMetric.FEELING_SAME to s.feeling, EnergyMetric.MIND_SAME to s.mind, EnergyMetric.FATIGUE_SAME to s.fatigue,
        )
        return EnergyMetric.entries.any { m ->
            fun zs(group: Set<LocalDate>) = group.sorted().filter { if (m.sameDay) it <= today.minusDays(1) else it.plusDays(1) <= today }.mapNotNull { date ->
                EffectSeries.observationOf(series.getValue(m), if (m.sameDay) date else date.plusDays(1), m.fallbackMargin)?.let { date to it.z }
            }
            val a = zs(with)
            val c = zs(without)
            if (a.size < 5 || c.size < 5) return@any false
            val rows = mutableListOf<Boolean>()
            for ((isWith, _) in (a.map { true to it } + c.map { false to it }).sortedBy { it.second.first }) if (rows.lastOrNull() != isWith) rows += isWith
            if (rows.count { it } < 5 || rows.count { !it } < 5) return@any false
            val m1 = a.sumOf { it.second } / a.size
            val m2 = c.sumOf { it.second } / c.size
            val d = m1 - m2
            val pooled = sqrt((a.sumOf { (it.second - m1) * (it.second - m1) } + c.sumOf { (it.second - m2) * (it.second - m2) }) / (a.size + c.size - 2))
            val se1 = pooled * sqrt(1.0 / a.size + 1.0 / c.size)
            abs(d) >= 0.45 && se1 > 1e-9 && abs(d) / se1 >= tBar(a.size + c.size - 2)
        }
    }

    /** The block item has at least 5 stretches in both groups, counted on the days of the window. */
    private fun fiveStretches(days: Set<LocalDate>): Boolean {
        val rows = mutableListOf<Boolean>()
        for (d in window) { val w = d in days; if (rows.lastOrNull() != w) rows += w }
        return rows.count { it } >= 5 && rows.count { !it } >= 5
    }

    @Test
    fun `EB7 chance gate - pages without any link give a card to at most 3 percent of the items and 4 percent of the block items`() {
        val phis = listOf(0.2, 0.7, 0.95)
        val blockItems = listOf(item(FixedCategory.VISIT), item(FixedCategory.GROCERIES), item(FixedCategory.THERAPY), item(FixedCategory.NAP))
        val dayItems = listOf(item(FixedCategory.REST), item(FixedCategory.SCREEN)) + (1L..6L).map { own(it) }
        var items = 0
        var cards = 0
        var blockCount = 0
        var blockCards = 0
        var oldRuleCards = 0
        var stretchBlockItems = 0
        var singleDayCards = 0
        val pages = 66
        repeat(pages) { page ->
            val r = Random(336L + page)
            val s = series(r, phis[page % 3])
            val itemDays = blockItems.associateWith { blockDays(r, 2 + r.nextInt(7)) } +
                dayItems.withIndex().associate { (i, item) -> item to window.filter { r.nextInt(100) < 10 + 5 * i }.toSet() } // from 10 to 45% of the days
            val world = worldOf(s, itemDays)
            val patterns = EnergyPatterns.of(world)
            val cardItems = patterns.cards.map { it.item }.toSet()
            for ((it, days) in itemDays) {
                items++
                if (it in cardItems) cards++
                if (it in blockItems) {
                    blockCount++
                    if (fiveStretches(days)) { // with fewer an item never gets a card, so it would only water the share down
                        stretchBlockItems++
                        if (it in cardItems) blockCards++
                        if (singleDayCard(s, days.toSet(), window.toSet() - days)) singleDayCards++
                    } else {
                        assertThat(it in cardItems).describedAs("page $page: no card for a block item with fewer than 5 stretches ($it)").isFalse()
                    }
                }
                if (oldRuleCard(s, days.toSet(), window.toSet() - days)) oldRuleCards++
            }
        }
        println("EB7 chance gate: pages=$pages items=$items cards=$cards blockItems=$blockCount blockCards=$blockCards oldRuleCards=$oldRuleCards stretchBlockItems=$stretchBlockItems singleDayCards=$singleDayCards")

        assertThat(pages).isGreaterThanOrEqualTo(60)
        assertThat(cards).describedAs("cards of $items items").isLessThanOrEqualTo((items * 0.03).toInt())
        // never widen this one: without the stretch-based error these seeds give 6 cards of 119, so 4% (4 cards) is what turns the gate red
        assertThat(blockCards).describedAs("cards of $stretchBlockItems block items with at least 5 stretches").isLessThanOrEqualTo((stretchBlockItems * 0.04).toInt())
        assertThat(oldRuleCards).describedAs("non-vacuity: the old rule gives a card to more than a quarter of these items").isGreaterThan(items / 4)
        assertThat(stretchBlockItems).describedAs("non-vacuity: block items with at least 5 stretches in both groups").isGreaterThanOrEqualTo(60)
        assertThat(singleDayCards).describedAs("non-vacuity: with single days as proofs more than 4% of $stretchBlockItems block items get a card")
            .isGreaterThan((stretchBlockItems * 0.04).toInt())
    }

    @Test
    fun `EB7 liveness - a weekly activity with a true 1 SD effect the next day gets a WORSE card in at least 65 percent of 100 worlds over 26 weeks`() {
        val phis = listOf(0.2, 0.7, 0.95)
        val visit = item(FixedCategory.VISIT)
        var worse = 0
        val worlds = 100
        repeat(worlds) { w ->
            val r = Random(9000L + w)
            val weekly = window.filterIndexed { i, _ -> i % 7 == w % 7 && i < 180 }.toSet()
            val s = series(r, phis[w % 3], fatigueEffect = weekly.map { it.plusDays(1) }.toSet())
            val card = EnergyPatterns.of(worldOf(s, mapOf(visit to weekly))).cards.singleOrNull { it.item == visit }
            if (card != null && card.headline.valence == Valence.WORSE) worse++
        }
        println("EB7 liveness: worlds=$worlds worseCards=$worse")

        assertThat(worlds).isGreaterThanOrEqualTo(100)
        assertThat(worse.toDouble() / worlds).describedAs("worlds with a WORSE card: $worse of $worlds").isGreaterThanOrEqualTo(0.65)
    }
}
