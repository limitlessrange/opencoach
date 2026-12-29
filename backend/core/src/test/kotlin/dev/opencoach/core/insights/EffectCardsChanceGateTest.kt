package dev.opencoach.core.insights

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.dashboard.FakeDashboardInputs
import dev.opencoach.core.dashboard.emptyDay
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.effect.port.InsightSession
import dev.opencoach.core.journal.EntrySource
import dev.opencoach.core.journal.FakeJournalQueries
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.journal.JournalCard
import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.JournalInsightsService
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.port.StoredBbEvent
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.owner.*
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * ADR 0008 "Amendment 2026-12-28 (#337)" point 7: what the cards say of made-up people over 26 weeks, through the services. The people are generated here;
 * where the test judges the old rule it has its own arithmetic ([z], [oldRuleIsClear]) and calls none of production's.
 */
@Tag("scenario")
class EffectCardsChanceGateTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val today = LocalDate.of(2026, 11, 20)
    private val clock = Clock.fixed(today.atTime(12, 0).atZone(zone).toInstant(), zone)
    private val firstSession = today.minusDays(26L * 7)
    private val allDays = generateSequence(firstSession.minusDays(28)) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
    private val trainable = allDays.filter { it >= firstSession && it < today }

    /** One made-up person: a value per series and date (some missing), the training days, which of them were in the evening, and the logged days. */
    private class Person(
        val series: Map<Measure, Map<LocalDate, Int>>, val sessions: Set<LocalDate>, val evenings: Set<LocalDate>, val logged: Set<LocalDate>,
    )

    private enum class Measure(val base: Double, val scale: Double) {
        HRV(60.0, 10.0), RHR(55.0, 5.0), SCORE(60.0, 10.0), SLEEP(25_000.0, 3_000.0), BATTERY(55.0, 12.0), STRESS(35.0, 8.0), RECHARGE(40.0, 10.0);

        val nextMorning get() = this <= BATTERY
    }

    /** An AR(1) path with unit variance and lag-1 correlation [phi]. */
    private fun path(r: Random, phi: Double): DoubleArray {
        val x = DoubleArray(allDays.size)
        x[0] = r.nextGaussian()
        for (t in 1 until x.size) x[t] = phi * x[t - 1] + sqrt(1 - phi * phi) * r.nextGaussian()
        return x
    }

    /**
     * [fixedDays]: the sessions and the logged days fall on two weekdays of the person (nine weeks in ten); else on any day, two a week. [weekend] is how much
     * Saturday and Sunday differ in SD, [effect] what a session does to the HRV of the next morning in SD. Half of every series is shared, so they correlate.
     */
    private fun person(r: Random, fixedDays: Boolean = false, weekend: Double = 0.0, effect: Double = 0.0): Person {
        val phi = listOf(0.2, 0.5, 0.7, 0.9)[r.nextInt(4)]
        fun twoAWeek(): Set<LocalDate> {
            val mine = DayOfWeek.entries.shuffled(r).take(2)
            return trainable.filter { if (fixedDays) it.dayOfWeek in mine && r.nextDouble() < 0.9 else r.nextDouble() < 2.0 / 7 }.toSet()
        }
        val sessions = twoAWeek()
        val common = path(r, phi)
        val series = Measure.entries.associateWith { m ->
            val own = path(r, phi)
            allDays.withIndex().filter { r.nextDouble() >= 0.06 }.associate { (t, date) ->
                val weekendPart = if (date.dayOfWeek >= DayOfWeek.SATURDAY) weekend * 5 / 7 else -weekend * 2 / 7
                val sessionPart = if (m == Measure.HRV && date.minusDays(1) in sessions) effect else 0.0
                date to maxOf(0, (m.base + m.scale * (sqrt(0.5) * (own[t] + common[t]) + weekendPart + sessionPart)).roundToInt())
            }
        }
        return Person(series, sessions, sessions.filter { r.nextBoolean() }.toSet(), twoAWeek())
    }

    private class Cards(val sessions: List<InsightCard>, val journal: JournalCard)

    private fun cardsOf(p: Person): Cards {
        val inputs = FakeDashboardInputs()
        val journal = FakeJournalRepository()
        val journalQueries = FakeJournalQueries()
        val queries = FakeInsightsQueries()
        for (d in allDays) {
            fun value(m: Measure) = p.series.getValue(m)[d]
            val wake = d.atTime(6, 30).atZone(zone).toInstant()
            inputs.put(
                emptyDay(d).copy(
                    hrvLastNight = value(Measure.HRV), restingHeartRate = value(Measure.RHR), sleepScore = value(Measure.SCORE), sleepSeconds = value(Measure.SLEEP),
                    sleepEnd = wake, stressAvg = value(Measure.STRESS),
                ),
            )
            value(Measure.BATTERY)?.let { inputs.samples += BodyBatterySample(wake, it) }
            value(Measure.RECHARGE)?.let { journalQueries.events += StoredBbEvent(d, "RECOVERY", d.atTime(15, 0).atZone(zone).toInstant(), 1800, it) }
        }
        p.sessions.sorted().forEachIndexed { i, d ->
            val local = d.atTime(if (d in p.evenings) 19 else 7, 0)
            queries.all += InsightSession(i + 1L, "yoga", local.atZone(zone).toInstant(), local, 3600.0, null)
        }
        for (d in p.logged) journal.upsert(TEST_USER, JournalEntry(d, JournalItem.ALCOHOL, null, emptyList(), EntrySource.USER, null, Instant.EPOCH, Instant.EPOCH))
        val days = inputs.effectDays()
        return Cards(
            InsightsService(queries, days, inputs, clock, zone).insights().cards,
            JournalInsightsService(journal, journalQueries, queries, days, inputs, clock, zone).insights(TEST_USER).cards.single(),
        )
    }

    /** The value of [date] against the mean of the 7 days before it, in SDs of the 28 days before it (ADR 0004 R4). */
    private fun z(series: Map<LocalDate, Int>, date: LocalDate): Double? {
        val value = series[date] ?: return null
        val week = (1L..7L).mapNotNull { series[date.minusDays(it)] }
        val month = (1L..28L).mapNotNull { series[date.minusDays(it)] }
        if (week.size < 4 || month.size < 14) return null
        val sd = sqrt(month.sumOf { (it - month.average()) * (it - month.average()) } / (month.size - 1))
        return if (sd > 0) (value - week.average()) / sd else null
    }

    /** The bar until #337: the largest of the five measures is half an SD or more, over five or more sessions a group. [minus]: against that group, else on its own. */
    private fun oldRuleIsClear(p: Person, of: Set<LocalDate>, minus: Set<LocalDate>?): Boolean {
        fun mean(m: Measure, days: Set<LocalDate>) = days.mapNotNull { z(p.series.getValue(m), it.plusDays(1)) }.takeIf { it.size >= 5 }?.average()
        return Measure.entries.filter { it.nextMorning }.mapNotNull { m ->
            val own = mean(m, of) ?: return@mapNotNull null
            if (minus == null) own else mean(m, minus)?.let { own - it }
        }.any { abs((it * 10).roundToInt()) >= 5 }
    }

    private fun InsightCard.clear() = status == CardStatus.OK && strength == Strength.CLEAR
    private fun JournalCard.clear() = status == CardStatus.OK && strength == Strength.CLEAR

    @Test
    fun `people without any link get a CLEAR card in at most 2 percent of the cards of each kind, where the old rule gave a quarter of two kinds`() {
        val people = 400
        val ok = mutableMapOf<String, Int>()
        val clear = mutableMapOf<String, Int>()
        var oldJudged = 0
        var oldClear = 0
        repeat(people) { i ->
            val p = person(Random(33_700L + i))
            val cards = cardsOf(p)
            for (card in cards.sessions.filter { it.status == CardStatus.OK }) {
                ok.merge(card.kind.name, 1, Int::plus)
                if (card.clear()) clear.merge(card.kind.name, 1, Int::plus)
                if (card.kind == CardKind.TIME_OF_DAY || card.kind == CardKind.BACK_TO_BACK) {
                    oldJudged++
                    val second = p.sessions.filter { it.minusDays(1) in p.sessions }.toSet()
                    if (if (card.kind == CardKind.TIME_OF_DAY) oldRuleIsClear(p, p.evenings, p.sessions - p.evenings) else oldRuleIsClear(p, second, null)) oldClear++
                }
            }
            if (cards.journal.status == CardStatus.OK) ok.merge("JOURNAL", 1, Int::plus)
            if (cards.journal.clear()) clear.merge("JOURNAL", 1, Int::plus)
        }
        println("#337 chance gate: people=$people ok=$ok clear=$clear oldRule=$oldClear of $oldJudged")

        assertThat(ok.keys).containsExactlyInAnyOrder("TYPE", "RECOVERY", "TIME_OF_DAY", "BACK_TO_BACK", "JOURNAL")
        for ((kind, cards) in ok) {
            assertThat(cards).describedAs("non-vacuity: OK cards of $kind").isGreaterThanOrEqualTo(people * 9 / 10)
            assertThat(clear[kind] ?: 0).describedAs("CLEAR of $cards cards of $kind").isLessThanOrEqualTo(cards / 50)
        }
        assertThat(oldClear).describedAs("non-vacuity: the old rule calls more than a quarter of the $oldJudged cards of two kinds clear").isGreaterThan(oldJudged / 4)
    }

    @Test
    fun `with fixed days and a weekend that differs anyway every CLEAR card that compares days says that it may be those days`() {
        // TIME_OF_DAY is left out: morning or evening is a coin per session here, so the weekday does not tell those two groups apart.
        val people = 400
        val clear = mutableMapOf<String, MutableList<Boolean>>()
        repeat(people) { i ->
            val cards = cardsOf(person(Random(7_000L + i), fixedDays = true, weekend = 0.7))
            cards.sessions.filter { it.kind != CardKind.TIME_OF_DAY && it.clear() }.forEach { clear.getOrPut(it.kind.name) { mutableListOf() } += it.fixedDays }
            if (cards.journal.clear()) clear.getOrPut("JOURNAL") { mutableListOf() } += cards.journal.fixedDays
        }
        println("#337 fixed days: people=$people " + clear.map { (kind, fixed) -> "$kind clear=${fixed.size} withFixedDays=${fixed.count { it }}" })

        for (kind in listOf("TYPE", "RECOVERY", "BACK_TO_BACK", "JOURNAL")) {
            val fixed = clear[kind].orEmpty()
            assertThat(fixed.size).describedAs("non-vacuity: CLEAR cards of $kind").isGreaterThanOrEqualTo(5)
            assertThat(fixed).describedAs("CLEAR cards of $kind without fixedDays").doesNotContain(false)
        }
    }

    @Test
    fun `a true effect of 1,2 SD, twice a week for 26 weeks, is found on the right metric in at least 85 percent of the people`() {
        val people = 200
        var found = 0
        repeat(people) { i ->
            val card = cardsOf(person(Random(12_000L + i), effect = -1.2)).sessions.single { it.kind == CardKind.TYPE }
            if (card.clear() && card.headline?.metric == EffectMetric.HRV && card.headline.valence == Valence.WORSE) found++
        }
        println("#337 liveness: people=$people found=$found")

        assertThat(found).describedAs("people whose TYPE card is CLEAR and WORSE for HRV").isGreaterThanOrEqualTo(people * 85 / 100)
    }
}
