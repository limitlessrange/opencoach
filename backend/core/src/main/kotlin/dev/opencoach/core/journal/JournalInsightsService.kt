package dev.opencoach.core.journal

import dev.opencoach.core.model.UserId
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.Rounding
import dev.opencoach.core.insights.CardStatus
import dev.opencoach.core.effect.ChanceRule
import dev.opencoach.core.effect.Counts
import dev.opencoach.core.effect.EffectStats
import dev.opencoach.core.effect.EffectSeries
import dev.opencoach.core.effect.Observation
import dev.opencoach.core.effect.PatternChance.Reading
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.port.EffectDayQueries
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.effect.port.InsightsQueries
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.journal.port.JournalRepository
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * The journal effect cards of ADR 0010 section 3: WITH vs WITHOUT days per item, over the metrics of ADR 0008 plus
 * the same-day stress and recharge. Batched reads only: entries, daily series, Body Battery samples/events, sessions.
 */
class JournalInsightsService(
    private val repo: JournalRepository,
    private val queries: JournalQueries,
    private val insights: InsightsQueries,
    private val days: EffectDayQueries,
    private val inputs: DashboardInputs,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    fun insights(userId: UserId): JournalInsights = insights(userId, LocalDate.now(clock.withZone(zone)))

    /** For a caller that already fixed its `today` (ADR 0009 B19). */
    fun insights(userId: UserId, today: LocalDate): JournalInsights = insights(userId, today, entries(userId), null)

    internal fun entries(userId: UserId): List<JournalEntry> = repo.all(userId)

    /**
     * The cards of [entries], all that the user has. With a [shared] series (the insights' own read) that covers the whole
     * range `[from, today]` it reads no days and no samples; without one, or with less, the journal reads its own.
     */
    internal fun insights(userId: UserId, today: LocalDate, entries: List<JournalEntry>, shared: EffectSeries?): JournalInsights {
        if (entries.isEmpty()) return JournalInsights(MIN_DAYS, null, emptyList())
        val start = entries.minOf { it.date }
        val from = minOf(start, today).minusDays(BASELINE_SPAN_DAYS)
        val range = DateRange(from, today)

        val effectSeries = shared?.takeIf { it.covers(range) } ?: EffectSeries.load(days, inputs, userId, range)
        val stress = effectSeries.stress
        val recharge = rechargeSeries(userId, from, today)
        val workoutDates = insights.sessions(userId)
            .filter { it.typeKey != null }
            .map { it.startTime.atZone(zone).toLocalDate() }
            .toSet()

        val observations = HashMap<Pair<JournalMetric, LocalDate>, Observation?>()
        fun observation(metric: JournalMetric, date: LocalDate): Observation? = observations.getOrPut(metric to date) {
            when (metric) {
                JournalMetric.DAY_STRESS -> EffectSeries.observationOf(stress, date, metric.fallbackMargin)
                JournalMetric.DAY_RECHARGE -> EffectSeries.observationOf(recharge, date, metric.fallbackMargin)
                else -> metric.effectMetric?.let { effectSeries.observation(it, date.plusDays(1)) }
            }
        }

        // D counts for a next-morning metric when D + 1 <= today, for a same-day one when D <= today - 1.
        fun eligible(metric: JournalMetric, date: LocalDate) =
            if (metric.sameDay) date <= today.minusDays(1) else date.plusDays(1) <= today

        val allDates = generateSequence(start) { it.plusDays(1) }.takeWhile { it <= today }.toList()
        val byItem = entries.groupBy { it.item }
        val cards = byItem.map { (item, itemEntries) ->
            val entryByDate = itemEntries.associateBy { it.date }
            val withDates = allDates.filter { it in entryByDate }
            val withoutDates = allDates.filter { it !in entryByDate }

            fun group(key: JournalGroupKey, dates: List<LocalDate>): Group {
                val effects = JournalMetric.entries.map { metric ->
                    val present = dates
                        .filter { eligible(metric, it) }
                        .filter { !(key == JournalGroupKey.WITH && metric == JournalMetric.DAY_RECHARGE && entryByDate[it]?.source == EntrySource.AUTO_CONFIRMED) }
                        .mapNotNull { date -> observation(metric, date)?.let { date to it } }
                    aggregate(metric, present)
                }
                val dayCount = dates.count { d -> JournalMetric.entries.any { eligible(it, d) } }
                return Group(key, dayCount, effects)
            }

            val with = group(JournalGroupKey.WITH, withDates)
            val without = group(JournalGroupKey.WITHOUT, withoutDates)
            // ADR 0010 section 3: `days` and `alsoWorkoutDays` cover every WITH date, including a day not yet evaluable.
            card(item, with, without, withDates.count { it in workoutDates }, withDates.sortedDescending())
        }
        return JournalInsights(MIN_DAYS, start, rank(cards))
    }

    /**
     * Sum of the impact of RECOVERY and NAP events per day; a null impact counts as 0 (ADR 0010 J12); 0 for a day with a
     * `body_battery` row but no such event.
     */
    private fun rechargeSeries(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, Int> {
        val sums = queries.bodyBatteryEvents(userId, from, to)
            .filter { it.type == "RECOVERY" || it.type == "NAP" }
            .groupBy { it.date }
            .mapValues { (_, events) -> events.sumOf { it.impact ?: 0 } }
        return queries.bodyBatteryDays(userId, from, to).associateWith { sums[it] ?: 0 }
    }

    private class Agg(
        val metric: JournalMetric, val sampleSize: Int, val delta: Double?, val effectSd: Double?, val sameDirection: Int?, val readings: List<Reading>,
    )

    private class Group(val key: JournalGroupKey, val dayCount: Int, val aggs: List<Agg>) {
        fun agg(metric: JournalMetric) = aggs.first { it.metric == metric }

        fun toGroup() = JournalEffectGroup(
            key, dayCount,
            aggs.map { JournalMetricEffect(it.metric, it.sampleSize, it.delta?.let { d -> Rounding.round(d, 1) }, it.effectSd?.let { z -> Rounding.round(z, 1) }, it.sameDirection) },
        )
    }

    /** [present] by the date of the item, one per date. */
    private fun aggregate(metric: JournalMetric, present: List<Pair<LocalDate, Observation>>): Agg {
        val stats = EffectStats.aggregate(present.map { it.second })
        return Agg(metric, stats.sampleSize, stats.delta, stats.meanZ, stats.sameDirection, present.map { (date, observation) -> Reading(date, observation.z) })
    }

    private fun card(item: JournalItem, with: Group, without: Group, alsoWorkoutDays: Int, days: List<LocalDate>): JournalCard {
        val groups = listOf(with.toGroup(), without.toGroup())
        val usable = JournalMetric.entries.filter { with.agg(it).effectSd != null && without.agg(it).effectSd != null }
        fun diff(m: JournalMetric) = (with.agg(m).effectSd ?: 0.0) - (without.agg(m).effectSd ?: 0.0)
        // ADR 0008 amendment #337: CLEAR only when a metric comes through the chance bar and the weekday; that metric is then the headline.
        val counting = ChanceRule.counting(usable, ::diff, { with.agg(it).readings }, { without.agg(it).readings })
        val best = EffectStats.bestMetric(counting.keys.toList().ifEmpty { usable }, ::diff) // JournalMetric order; strictly greater keeps the first on ties
        val id = "JOURNAL:$item"
        if (best == null) {
            val size = JournalMetric.entries.maxOf { minOf(with.agg(it).sampleSize, without.agg(it).sampleSize) }
            return JournalCard(id, item, CardStatus.NOT_ENOUGH_DATA, null, size, alsoWorkoutDays, null, groups, days, fixedDays = false)
        }
        val sd = diff(best)
        val delta = (with.agg(best).delta ?: 0.0) - (without.agg(best).delta ?: 0.0)
        val clear = best in counting
        val valence = if (clear) EffectStats.valence(best.betterWhenUp, sd) else null
        return JournalCard(
            id, item, CardStatus.OK, if (clear) Strength.CLEAR else Strength.SMALL,
            minOf(with.agg(best).sampleSize, without.agg(best).sampleSize), alsoWorkoutDays,
            JournalHeadline(best, Rounding.round(delta, 1), Rounding.round(sd, 1), valence), groups, days, counting[best] == Counts.ON_FIXED_DAYS,
        )
    }

    /** OK+CLEAR by |effectSd| desc, sampleSize desc, catalogue order; then OK+SMALL likewise; then NOT_ENOUGH_DATA. */
    private fun rank(cards: List<JournalCard>): List<JournalCard> {
        val okOrder = EffectStats.okOrder<JournalCard>({ it.headline?.effectSd ?: 0.0 }, { it.sampleSize }, { it.item.ordinal })
        val restOrder = compareBy<JournalCard>({ -it.sampleSize }, { it.item.ordinal })
        val clear = cards.filter { it.status == CardStatus.OK && it.strength == Strength.CLEAR }
        val small = cards.filter { it.status == CardStatus.OK && it.strength != Strength.CLEAR }
        val rest = cards.filter { it.status != CardStatus.OK }
        return clear.sortedWith(okOrder) + small.sortedWith(okOrder) + rest.sortedWith(restOrder)
    }

    companion object {
        const val MIN_DAYS = EffectStats.MIN_OBSERVATIONS
        private const val BASELINE_SPAN_DAYS = EffectStats.BASELINE_SPAN_DAYS
    }
}
