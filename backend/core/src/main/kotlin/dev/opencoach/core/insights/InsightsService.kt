package dev.opencoach.core.insights

import dev.opencoach.core.model.UserId
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.dashboard.MetricSeries
import dev.opencoach.core.dashboard.Mornings
import dev.opencoach.core.insights.port.EffectDay
import dev.opencoach.core.insights.port.EffectDayQueries
import dev.opencoach.core.dashboard.Rounding
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.insights.port.InsightSession
import dev.opencoach.core.insights.port.InsightsQueries
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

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

        private fun headlineOf(agg: Agg): Headline {
            val sd = agg.effectSd ?: 0.0
            return Headline(agg.metric, Rounding.round(agg.delta ?: 0.0, 1), Rounding.round(sd, 1), valence(agg.metric, sd))
        }

        private fun strengthOf(effectSd: Double) = if (EffectStats.isClear(effectSd)) Strength.CLEAR else Strength.SMALL

        private fun largestFirst(candidates: List<Pair<EffectMetric, Double>>): EffectMetric? {
            var best: Pair<EffectMetric, Double>? = null
            for (c in candidates.sortedBy { it.first.ordinal }) {
                if (best == null || c.second > best.second) best = c
            }
            return best?.first
        }

        /** The metric with the largest |effectSd| among those with one; the first in metric order on a tie. */
        private fun bestByAbsSd(g: Grp): EffectMetric? =
            largestFirst(g.aggs.filter { it.effectSd != null }.map { it.metric to abs(it.effectSd ?: 0.0) })

        private fun cardSessions(listed: List<Pair<Fact, GroupKey?>>) =
            listed.sortedWith(compareByDescending<Pair<Fact, GroupKey?>> { it.first.session.startTime }.thenByDescending { it.first.session.id })
                .map { (f, g) -> CardSession(f.session.id, f.session.startTimeLocal ?: f.session.startTime.atZone(zone).toLocalDateTime(), g) }

        private fun notEnough(kind: CardKind, type: String, excluded: Int, groups: List<Grp>, sessions: List<CardSession>) =
            InsightCard(
                "$kind:$type", kind, type, CardStatus.NOT_ENOUGH_DATA, null,
                EffectMetric.entries.maxOf { m -> groups.minOf { it.agg(m).sampleSize } },
                excluded, null, null, groups.map { it.toGroup() }, sessions,
            )

        // --- cards ---

        private fun typeCard(type: String, all: List<Fact>): InsightCard? {
            val eligible = all.filter { it.eligible1 }
            if (eligible.isEmpty()) return null
            val g = group(GroupKey.ALL, eligible) { it.morning1 }
            val sessions = cardSessions(eligible.map { it to null })
            val excluded = all.count { it.morning1 <= today && it.overlap1 }
            val best = bestByAbsSd(g)
                ?: return notEnough(CardKind.TYPE, type, excluded, listOf(g), sessions)
            val agg = g.agg(best)
            return InsightCard(
                "${CardKind.TYPE}:$type", CardKind.TYPE, type, CardStatus.OK, strengthOf(agg.effectSd ?: 0.0), agg.sampleSize,
                excluded, headlineOf(agg), null, listOf(g.toGroup()), sessions,
            )
        }

        private fun recoveryCard(type: String, all: List<Fact>): InsightCard? {
            val eligible = all.filter { it.eligible2 }
            if (eligible.isEmpty()) return null
            val g1 = group(GroupKey.MORNING_1, eligible) { it.morning1 }
            val g2 = group(GroupKey.MORNING_2, eligible) { it.morning2 }
            val sessions = cardSessions(eligible.map { it to null })
            val excluded = all.count { it.morning2 <= today && it.overlap2 }
            val usable = EffectMetric.entries.filter { g1.agg(it).effectSd != null && g2.agg(it).effectSd != null }
            if (usable.isEmpty()) return notEnough(CardKind.RECOVERY, type, excluded, listOf(g1, g2), sessions)
            val worst = usable.minBy { signed(it, g1.agg(it).effectSd ?: 0.0) }
            // I11: only metrics meeting the RECOVERY sample rule (>= 5 at both mornings) count, like the headline.
            val recovered = when {
                !belowNormal(g1, usable) -> RecoveredBy.MORNING_1
                !belowNormal(g2, usable) -> RecoveredBy.MORNING_2
                else -> RecoveredBy.NOT_WITHIN_2
            }
            return InsightCard(
                "${CardKind.RECOVERY}:$type", CardKind.RECOVERY, type, CardStatus.OK,
                if (recovered == RecoveredBy.MORNING_1) Strength.SMALL else Strength.CLEAR,
                minOf(g1.agg(worst).sampleSize, g2.agg(worst).sampleSize), excluded,
                headlineOf(g1.agg(worst)), recovered, listOf(g1.toGroup(), g2.toGroup()), sessions,
            )
        }

        /** Better direction positive; `+ 0.0` turns -0.0 into 0.0 so ties compare equal. */
        private fun signed(metric: EffectMetric, effectSd: Double) = (if (metric.betterWhenUp) effectSd else -effectSd) + 0.0

        private fun belowNormal(g: Grp, metrics: List<EffectMetric>): Boolean =
            metrics.any { m -> g.agg(m).effectSd?.let { valence(m, it) == Valence.WORSE } == true }

        private fun timeOfDayCard(type: String, all: List<Fact>): InsightCard? {
            val morning = all.filter { it.eligible1 && it.localTime < NOON }
            val evening = all.filter { it.eligible1 && it.localTime >= EVENING_START }
            if (morning.isEmpty() || evening.isEmpty()) return null
            val gm = group(GroupKey.MORNING, morning) { it.morning1 }
            val ge = group(GroupKey.EVENING, evening) { it.morning1 }
            val sessions = cardSessions(morning.map { it to GroupKey.MORNING } + evening.map { it to GroupKey.EVENING })
            val excluded = all.count { it.morning1 <= today && it.overlap1 && (it.localTime < NOON || it.localTime >= EVENING_START) }
            val usable = EffectMetric.entries.filter { gm.agg(it).effectSd != null && ge.agg(it).effectSd != null }
            fun diff(m: EffectMetric) = (ge.agg(m).effectSd ?: 0.0) - (gm.agg(m).effectSd ?: 0.0)
            val best = largestFirst(usable.map { it to abs(diff(it)) })
                ?: return notEnough(CardKind.TIME_OF_DAY, type, excluded, listOf(gm, ge), sessions)
            val sd = diff(best)
            val delta = (ge.agg(best).delta ?: 0.0) - (gm.agg(best).delta ?: 0.0)
            return InsightCard(
                "${CardKind.TIME_OF_DAY}:$type", CardKind.TIME_OF_DAY, type, CardStatus.OK, strengthOf(sd),
                minOf(gm.agg(best).sampleSize, ge.agg(best).sampleSize), excluded,
                Headline(best, Rounding.round(delta, 1), Rounding.round(sd, 1), valence(best, sd)),
                null, listOf(gm.toGroup(), ge.toGroup()), sessions,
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
            val best = bestByAbsSd(gb)
                ?: return InsightCard(
                    "${CardKind.BACK_TO_BACK}:$type", CardKind.BACK_TO_BACK, type, CardStatus.NOT_ENOUGH_DATA, null,
                    gb.aggs.maxOf { it.sampleSize }, excluded, null, null, listOf(gb.toGroup(), gs.toGroup()), sessions,
                )
            val agg = gb.agg(best)
            return InsightCard(
                "${CardKind.BACK_TO_BACK}:$type", CardKind.BACK_TO_BACK, type, CardStatus.OK, strengthOf(agg.effectSd ?: 0.0),
                agg.sampleSize, excluded, headlineOf(agg), null, listOf(gb.toGroup(), gs.toGroup()), sessions,
            )
        }
    }

    companion object {
        const val MIN_SESSIONS = EffectStats.MIN_OBSERVATIONS
        const val CLEAR_THRESHOLD = EffectStats.CLEAR_THRESHOLD
        private const val BASELINE_SPAN_DAYS = EffectStats.BASELINE_SPAN_DAYS
        private val NOON: LocalTime = LocalTime.NOON
        private val EVENING_START: LocalTime = LocalTime.of(17, 0)
    }
}

/** Per-session, per-morning value of one metric: unrounded delta vs the 7d mean, the margin it is measured in, and z. */
internal class Observation(val delta: Double, val margin: Double) {
    val z: Double get() = delta / margin
}

/**
 * The five daily series and the stress series, read once for [range]; computes observations with the dashboard's
 * baselines. The insights and the journal cards both load it here.
 */
internal class EffectSeries private constructor(
    private val series: Map<EffectMetric, Map<LocalDate, Int>>,
    val stress: Map<LocalDate, Int>,
    val sleepEnds: Map<LocalDate, Instant>,
    val range: DateRange,
) {
    /** True when this series was read for all of [other]; a series read for less cannot stand in for it. */
    fun covers(other: DateRange): Boolean = !range.start.isAfter(other.start) && !range.end.isBefore(other.end)

    fun observation(metric: EffectMetric, morning: LocalDate): Observation? =
        observationOf(series.getValue(metric), morning, metric.fallbackMargin)

    companion object {
        /** delta vs the 7-day baseline; margin = the 28-day SD when valid and > 0, else [fallbackMargin] (ADR 0008 §1). */
        fun observationOf(series: Map<LocalDate, Int>, date: LocalDate, fallbackMargin: Double): Observation? {
            val stats = MetricSeries.stats(series, date)
            val delta = stats.delta ?: return null
            val sd = stats.baseline28d.sd
            val margin = if (sd != null && sd > 0.0) sd else fallbackMargin
            return Observation(delta, margin)
        }

        /** Reads the days and the Body Battery samples of [range] once and builds the series. */
        fun load(days: EffectDayQueries, inputs: DashboardInputs, userId: UserId, range: DateRange): EffectSeries {
            val rows = days.days(userId, range)
            val sleepEnds = rows.mapNotNull { d -> d.sleepEnd?.let { d.date to it } }.toMap()
            return of(rows, MetricSeries.bodyBatteryAtWake(sleepEnds) { inputs.bodyBatterySamples(userId, it) }, range)
        }

        fun of(days: List<EffectDay>, bodyBatteryAtWake: Map<LocalDate, Int>, range: DateRange): EffectSeries = EffectSeries(
            mapOf(
                EffectMetric.HRV to values(days) { it.hrvLastNight },
                EffectMetric.RESTING_HR to values(days) { it.restingHeartRate },
                EffectMetric.SLEEP_SCORE to values(days) { it.sleepScore },
                EffectMetric.SLEEP_DURATION to values(days) { it.sleepSeconds },
                EffectMetric.BODY_BATTERY_AT_WAKE to bodyBatteryAtWake,
            ),
            values(days) { it.stressAvg },
            days.mapNotNull { d -> d.sleepEnd?.let { d.date to it } }.toMap(),
            range,
        )

        private fun values(days: List<EffectDay>, select: (EffectDay) -> Int?): Map<LocalDate, Int> =
            days.mapNotNull { d -> select(d)?.let { d.date to it } }.toMap()
    }
}
