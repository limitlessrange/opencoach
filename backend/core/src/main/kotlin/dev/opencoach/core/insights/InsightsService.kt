package dev.opencoach.core.insights

import dev.opencoach.core.effect.ChanceRule
import dev.opencoach.core.effect.Counts
import dev.opencoach.core.effect.EffectSeries
import dev.opencoach.core.effect.EffectStats
import dev.opencoach.core.effect.Observation
import dev.opencoach.core.effect.PatternChance.Reading
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.model.UserId
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.dashboard.Mornings
import dev.opencoach.core.effect.port.EffectDayQueries
import dev.opencoach.core.dashboard.Rounding
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.effect.port.InsightSession
import dev.opencoach.core.effect.port.InsightsQueries
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The effect cards of ADR 0008 §1. Pure computation: one read of the sessions, one of the daily values (only the
 * ones the cards use, [EffectDayQueries]) and one of the Body Battery samples per call (I9), then arithmetic in memory
 * with the same baselines as the dashboard.
 */
class InsightsService(
    private val queries: InsightsQueries,
    private val days: EffectDayQueries,
    private val inputs: DashboardInputs,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    fun insights(userId: UserId): InsightsResult = evaluateReadingFrom(userId, null).result

    /**
     * [evaluate] for today in the sync zone. The series is read from [start] when that is before the first session, so
     * that a caller with older dates of its own can use it too; the cards stay the same.
     */
    internal fun evaluateReadingFrom(userId: UserId, start: LocalDate?): InsightsEvaluation =
        evaluate(userId, LocalDate.now(clock.withZone(zone)), start)

    /**
     * The ranked cards of [today] (the caller's one request date, ADR 0009 B19) together with the per-session points
     * behind them (ADR 0014 S12a), from the same reads and the same observations the card means come from.
     */
    fun evaluate(userId: UserId, today: LocalDate): InsightsEvaluation = evaluate(userId, today, null)

    private fun evaluate(userId: UserId, today: LocalDate, start: LocalDate?): InsightsEvaluation {
        val sessions = queries.sessions(userId).sortedWith(compareBy({ it.startTime }, { it.id }))
        if (sessions.none { it.typeKey != null }) return InsightsEvaluation(InsightsResult(today, MIN_SESSIONS, emptyList()), { emptyList() })
        val earliest = sessions.minOf { it.startTime.atZone(zone).toLocalDate() }
        val series = loadSeries(userId, minOf(earliest, today, start ?: today).minusDays(BASELINE_SPAN_DAYS), today)
        val computation = Computation(sessions, series, today)
        return InsightsEvaluation(InsightsResult(today, MIN_SESSIONS, InsightRanking.rank(computation.cards())), computation::points, series)
    }

    /** The dashboard strip: ranked OK+CLEAR cards, distinct type first (I4). */
    fun topCards(result: InsightsResult): List<InsightCard> = InsightRanking.top(result.cards)

    fun dashboardCards(userId: UserId): List<InsightCard> = topCards(insights(userId))

    internal fun loadSeries(userId: UserId, from: LocalDate, to: LocalDate): EffectSeries =
        EffectSeries.load(days, inputs, userId, DateRange(from, to))

    private class Fact(
        val session: InsightSession,
        val typeKey: String?,
        val end: Instant,
        val localDate: LocalDate,
        val localTime: LocalTime,
        val morning1: LocalDate,
        val wake1: Instant,
        val morning2: LocalDate,
        val wake2: Instant,
    ) {
        var eligible1 = false
        var overlap1 = false
        var eligible2 = false
        var overlap2 = false
    }

    private class Agg(val metric: EffectMetric, val sampleSize: Int, val delta: Double?, val effectSd: Double?, val sameDirection: Int?) {
        fun toEffect() = MetricEffect(
            metric, sampleSize, delta?.let { Rounding.round(it, 1) }, effectSd?.let { Rounding.round(it, 1) }, sameDirection,
        )
    }

    private class Grp(val key: GroupKey, val facts: List<Fact>, val aggs: List<Agg>) {
        fun toGroup() = EffectGroup(key, facts.size, aggs.map { it.toEffect() })
        fun agg(m: EffectMetric) = aggs.first { it.metric == m }

        /** The metrics that meet the sample rule here, in metric order. */
        fun usable(): List<EffectMetric> = aggs.filter { it.effectSd != null }.map { it.metric }
        fun effectSd(m: EffectMetric): Double = agg(m).effectSd ?: 0.0
    }

    private inner class Computation(sessions: List<InsightSession>, private val series: EffectSeries, private val today: LocalDate) {
        private val starts = sessions.map { it.startTime }
        private val sleepEnds = series.sleepEnds
        private val facts: List<Fact> = sessions.map { fact(it) }
        private val typeDays: Set<Pair<String, LocalDate>> =
            facts.mapNotNull { f -> f.typeKey?.let { it to f.localDate } }.toSet()

        init {
            facts.forEachIndexed { i, f ->
                f.overlap1 = overlaps(i, f, f.wake1)
                f.eligible1 = f.morning1 <= today && !f.overlap1
                f.overlap2 = overlaps(i, f, f.wake2)
                f.eligible2 = f.morning2 <= today && !f.overlap2
            }
        }

        private fun fact(s: InsightSession): Fact {
            val end = Mornings.activityEnd(s.startTime, s.durationSeconds, s.lastHeartRate)
            val local = s.startTime.atZone(zone)
            val endDate = end.atZone(zone).toLocalDate()
            val m1 = Mornings.firstMorning(end, zone, sleepEnds[endDate])
            val m2 = m1.plusDays(1)
            return Fact(
                s, s.typeKey, end, local.toLocalDate(), local.toLocalTime(),
                m1, Mornings.wake(m1, sleepEnds[m1], zone), m2, Mornings.wake(m2, sleepEnds[m2], zone),
            )
        }

        /** Another activity (typed or not) starts in `[end, wake)`. [starts] is ascending, so a binary search finds the first candidate. */
        private fun overlaps(index: Int, f: Fact, wake: Instant): Boolean {
            var lo = 0
            var hi = starts.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (starts[mid].isBefore(f.end)) lo = mid + 1 else hi = mid
            }
            var i = lo
            while (i < starts.size && starts[i].isBefore(wake)) {
                if (i != index) return true
                i++
            }
            return false
        }

        fun cards(): List<InsightCard> {
            val result = mutableListOf<InsightCard>()
            for ((type, group) in facts.mapNotNull { f -> f.typeKey?.let { it to f } }.groupBy({ it.first }, { it.second })) {
                typeCard(type, group)?.let { result += it }
                recoveryCard(type, group)?.let { result += it }
                timeOfDayCard(type, group)?.let { result += it }
                backToBackCard(type, group)?.let { result += it }
            }
            return result
        }

        /**
         * ADR 0014 S12a: one point per eligible session with an observation of the card's headline metric, in each of
         * the card's groups (TYPE: ALL at morning 1; TIME_OF_DAY: MORNING and EVENING). The groups are selected exactly
         * as [typeCard] and [timeOfDayCard] select them, so the count per group is that group's sampleSize.
         */
        fun points(card: InsightCard): List<EffectPoint> {
            val metric = card.headline?.metric ?: return emptyList()
            val ofType = facts.filter { it.typeKey == card.typeKey && it.eligible1 }
            val groups: List<Pair<GroupKey, List<Fact>>> = when (card.kind) {
                CardKind.TYPE -> listOf(GroupKey.ALL to ofType)
                CardKind.TIME_OF_DAY -> listOf(
                    GroupKey.MORNING to ofType.filter { it.localTime < NOON },
                    GroupKey.EVENING to ofType.filter { it.localTime >= EVENING_START },
                )
                else -> emptyList()
            }
            return groups.flatMap { (key, members) ->
                members.mapNotNull { f ->
                    observation(metric, f.morning1)?.let { o ->
                        EffectPoint(
                            activityId = f.session.id,
                            startTimeLocal = f.session.startTimeLocal ?: f.session.startTime.atZone(zone).toLocalDateTime(),
                            morning = f.morning1,
                            group = key,
                            delta = Rounding.round(o.delta, 1),
                            z = Rounding.round(o.z, 2),
                            exactDelta = o.delta,
                            exactZ = o.z,
                        ) to f.session
                    }
                }
            }.sortedWith(compareBy({ it.second.startTime }, { it.second.id })).map { it.first }
        }

        // --- aggregation ---

        private val observationCache = HashMap<Pair<EffectMetric, LocalDate>, Observation?>()

        private fun observation(metric: EffectMetric, morning: LocalDate): Observation? =
            observationCache.getOrPut(metric to morning) { series.observation(metric, morning) }

        private fun group(key: GroupKey, facts: List<Fact>, morning: (Fact) -> LocalDate): Grp =
            Grp(key, facts, EffectMetric.entries.map { aggregate(it, facts.map { f -> observation(it, morning(f)) }) })

        private fun aggregate(metric: EffectMetric, observations: List<Observation?>): Agg {
            val stats = EffectStats.aggregate(observations.filterNotNull())
            return Agg(metric, stats.sampleSize, stats.delta, stats.meanZ, stats.sameDirection)
        }

        private fun valence(metric: EffectMetric, effectSd: Double): Valence? = EffectStats.valence(metric.betterWhenUp, effectSd)

        /**
         * What a card says of its groups (ADR 0008 amendment #337 point 2): [metric] is the counting one with the largest shown effect and the card is CLEAR,
         * or none counts and it is the one the card always named, without a valence.
         */
        private inner class Finding(val metric: EffectMetric, counting: Map<EffectMetric, Counts>) {
            val clear = metric in counting
            val strength = if (clear) Strength.CLEAR else Strength.SMALL
            val fixedDays = counting[metric] == Counts.ON_FIXED_DAYS

            fun headline(delta: Double?, effectSd: Double) = Headline(
                metric, Rounding.round(delta ?: 0.0, 1), Rounding.round(effectSd, 1), if (clear) valence(metric, effectSd) else null,
            )

            fun headline(agg: Agg) = headline(agg.delta, agg.effectSd ?: 0.0)
        }

        /** The finding of the metrics in [usable], those that meet the card's sample rule; null when there are none. */
        private fun finding(
            usable: List<EffectMetric>, shown: (EffectMetric) -> Double, with: Collection<LocalDate>, without: Collection<LocalDate>,
        ): Finding? {
            val counting = ChanceRule.counting(usable, shown, { readings(it, with) }, { readings(it, without) })
            return EffectStats.bestMetric(counting.keys.toList().ifEmpty { usable }, shown)?.let { Finding(it, counting) }
        }

        /** One reading per morning, also when two sessions share it. */
        private fun readings(metric: EffectMetric, mornings: Collection<LocalDate>): List<Reading> =
            mornings.distinct().mapNotNull { morning -> observation(metric, morning)?.let { Reading(morning, it.z) } }

        /** The mornings a type is compared with: from its first one to today, without the first morning of any session of the type, eligible or not. */
        private fun otherMornings(all: List<Fact>): List<LocalDate> {
            val own = all.map { it.morning1 }.toSet()
            return generateSequence(own.min()) { it.plusDays(1) }.takeWhile { it <= today }.filter { it !in own }.toList()
        }

        private fun cardSessions(listed: List<Pair<Fact, GroupKey?>>) =
            listed.sortedWith(compareByDescending<Pair<Fact, GroupKey?>> { it.first.session.startTime }.thenByDescending { it.first.session.id })
                .map { (f, g) -> CardSession(f.session.id, f.session.startTimeLocal ?: f.session.startTime.atZone(zone).toLocalDateTime(), g) }

        private fun notEnough(kind: CardKind, type: String, excluded: Int, groups: List<Grp>, sessions: List<CardSession>) =
            InsightCard(
                "$kind:$type", kind, type, CardStatus.NOT_ENOUGH_DATA, null,
                EffectMetric.entries.maxOf { m -> groups.minOf { it.agg(m).sampleSize } },
                excluded, null, null, groups.map { it.toGroup() }, sessions, fixedDays = false,
            )

        // --- cards ---

        private fun typeCard(type: String, all: List<Fact>): InsightCard? {
            val eligible = all.filter { it.eligible1 }
            if (eligible.isEmpty()) return null
            val g = group(GroupKey.ALL, eligible) { it.morning1 }
            val sessions = cardSessions(eligible.map { it to null })
            val excluded = all.count { it.morning1 <= today && it.overlap1 }
            val finding = finding(g.usable(), { g.effectSd(it) }, eligible.map { it.morning1 }, otherMornings(all))
                ?: return notEnough(CardKind.TYPE, type, excluded, listOf(g), sessions)
            val agg = g.agg(finding.metric)
            return InsightCard(
                "${CardKind.TYPE}:$type", CardKind.TYPE, type, CardStatus.OK, finding.strength, agg.sampleSize,
                excluded, finding.headline(agg), null, listOf(g.toGroup()), sessions, finding.fixedDays,
            )
        }

        private fun recoveryCard(type: String, all: List<Fact>): InsightCard? {
            val eligible = all.filter { it.eligible2 }
            if (eligible.isEmpty()) return null
            val g1 = group(GroupKey.MORNING_1, eligible) { it.morning1 }
            val g2 = group(GroupKey.MORNING_2, eligible) { it.morning2 }
            val sessions = cardSessions(eligible.map { it to null })
            val excluded = all.count { it.morning2 <= today && it.overlap2 }
            // I11: only metrics meeting the RECOVERY sample rule (>= 5 at both mornings) count, like the headline.
            val usable = g1.usable().filter { it in g2.usable() }
            if (usable.isEmpty()) return notEnough(CardKind.RECOVERY, type, excluded, listOf(g1, g2), sessions)
            val dips = usable.filter { belowNormal(g1, it) }
            val mornings = eligible.map { it.morning1 }
            val others = otherMornings(all)
            val counting = ChanceRule.counting(dips, { g1.effectSd(it) }, { readings(it, mornings) }, { readings(it, others) })
            val finding = Finding(counting.keys.ifEmpty { usable }.minBy { signed(it, g1.effectSd(it)) }, counting)
            // Point 4: a metric that never proved a dip at morning 1 says nothing about morning 2.
            val recovered = when {
                counting.isEmpty() -> RecoveredBy.MORNING_1
                counting.keys.none { belowNormal(g2, it) } -> RecoveredBy.MORNING_2
                else -> RecoveredBy.NOT_WITHIN_2
            }
            return InsightCard(
                "${CardKind.RECOVERY}:$type", CardKind.RECOVERY, type, CardStatus.OK, finding.strength,
                minOf(g1.agg(finding.metric).sampleSize, g2.agg(finding.metric).sampleSize), excluded,
                finding.headline(g1.agg(finding.metric)), recovered, listOf(g1.toGroup(), g2.toGroup()), sessions, finding.fixedDays,
            )
        }

        /** Better direction positive; `+ 0.0` turns -0.0 into 0.0 so ties compare equal. */
        private fun signed(metric: EffectMetric, effectSd: Double) = (if (metric.betterWhenUp) effectSd else -effectSd) + 0.0

        private fun belowNormal(g: Grp, metric: EffectMetric): Boolean = valence(metric, g.effectSd(metric)) == Valence.WORSE

        private fun timeOfDayCard(type: String, all: List<Fact>): InsightCard? {
            val morning = all.filter { it.eligible1 && it.localTime < NOON }
            val evening = all.filter { it.eligible1 && it.localTime >= EVENING_START }
            if (morning.isEmpty() || evening.isEmpty()) return null
            val gm = group(GroupKey.MORNING, morning) { it.morning1 }
            val ge = group(GroupKey.EVENING, evening) { it.morning1 }
            val sessions = cardSessions(morning.map { it to GroupKey.MORNING } + evening.map { it to GroupKey.EVENING })
            val excluded = all.count { it.morning1 <= today && it.overlap1 && (it.localTime < NOON || it.localTime >= EVENING_START) }
            fun diff(m: EffectMetric) = ge.effectSd(m) - gm.effectSd(m)
            val finding = finding(gm.usable().filter { it in ge.usable() }, ::diff, evening.map { it.morning1 }, morning.map { it.morning1 })
                ?: return notEnough(CardKind.TIME_OF_DAY, type, excluded, listOf(gm, ge), sessions)
            val best = finding.metric
            val delta = (ge.agg(best).delta ?: 0.0) - (gm.agg(best).delta ?: 0.0)
            return InsightCard(
                "${CardKind.TIME_OF_DAY}:$type", CardKind.TIME_OF_DAY, type, CardStatus.OK, finding.strength,
                minOf(gm.agg(best).sampleSize, ge.agg(best).sampleSize), excluded,
                finding.headline(delta, diff(best)), null, listOf(gm.toGroup(), ge.toGroup()), sessions, finding.fixedDays,
            )
        }

        private fun backToBackCard(type: String, all: List<Fact>): InsightCard? {
            val eligible = all.filter { it.eligible1 }
            val (b2b, single) = eligible.partition { (type to it.localDate.minusDays(1)) in typeDays }
            if (b2b.isEmpty()) return null
            val gb = group(GroupKey.BACK_TO_BACK, b2b) { it.morning1 }
            val gs = group(GroupKey.SINGLE, single) { it.morning1 }
            val sessions = cardSessions(b2b.map { it to GroupKey.BACK_TO_BACK } + single.map { it to GroupKey.SINGLE })
            val excluded = all.count { it.morning1 <= today && it.overlap1 }
            val finding = finding(gb.usable(), { gb.effectSd(it) }, b2b.map { it.morning1 }, single.map { it.morning1 })
                ?: return InsightCard(
                    "${CardKind.BACK_TO_BACK}:$type", CardKind.BACK_TO_BACK, type, CardStatus.NOT_ENOUGH_DATA, null,
                    gb.aggs.maxOf { it.sampleSize }, excluded, null, null, listOf(gb.toGroup(), gs.toGroup()), sessions, fixedDays = false,
                )
            val agg = gb.agg(finding.metric)
            return InsightCard(
                "${CardKind.BACK_TO_BACK}:$type", CardKind.BACK_TO_BACK, type, CardStatus.OK, finding.strength,
                agg.sampleSize, excluded, finding.headline(agg), null, listOf(gb.toGroup(), gs.toGroup()), sessions, finding.fixedDays,
            )
        }
    }

    companion object {
        const val MIN_SESSIONS = EffectStats.MIN_OBSERVATIONS
        private const val BASELINE_SPAN_DAYS = EffectStats.BASELINE_SPAN_DAYS
        private val NOON: LocalTime = LocalTime.NOON
        private val EVENING_START: LocalTime = LocalTime.of(17, 0)
    }
}
