package dev.garmincoach.core.energy

import dev.garmincoach.core.dashboard.Rounding
import dev.garmincoach.core.insights.EffectSeries
import dev.garmincoach.core.insights.EffectStats
import dev.garmincoach.core.insights.Observation
import dev.garmincoach.core.insights.Strength
import dev.garmincoach.core.insights.Valence
import dev.garmincoach.core.journal.JournalEntry
import dev.garmincoach.core.journal.JournalItem
import dev.garmincoach.core.journal.MomentRules
import dev.garmincoach.core.port.StoredBbEvent
import java.time.LocalDate
import kotlin.math.abs

/**
 * ADR 0034 section 10.2 and ADR 0035 section 6.1: the metrics of "what goes with what", in output order (the order is the tie-break of
 * `EffectStats.bestMetric`). Next-day ones look at D + 1, same-day ones at D. The six part metrics read the part's score (higher = fuller) with the fixed
 * margin [BATTERY_MARGIN] until the 28-day spread is valid; `FATIGUE_*` retire in place and keep reading `fatigue_check`.
 */
enum class EnergyMetric(val betterWhenUp: Boolean, val fallbackMargin: Double, val sameDay: Boolean) {
    BODY_NEXT(true, BATTERY_MARGIN, false),
    FEELING_NEXT(true, BATTERY_MARGIN, false),
    MIND_NEXT(true, BATTERY_MARGIN, false),
    BB_WAKE_NEXT(true, 5.0, false),
    OVER_LIMIT_NEXT(false, 0.5, false),
    FATIGUE_NEXT(false, 1.0, false),
    LOWEST_SAME(true, 5.0, true),
    BODY_SAME(true, BATTERY_MARGIN, true),
    FEELING_SAME(true, BATTERY_MARGIN, true),
    MIND_SAME(true, BATTERY_MARGIN, true),
    FATIGUE_SAME(false, 1.0, true),
}

/** One answer step on every statement, in score points (ADR 0035 section 6.1). */
private const val BATTERY_MARGIN = BatteryRules.SCALE.toDouble()

enum class ItemKind { CATEGORY, OWN, JOURNAL, GARMIN }

/** The four Garmin items that need no logging (section 10.2). */
enum class GarminItem { GARMIN_NAP, GARMIN_RELAX, GARMIN_STRESS, WORKOUT }

/** One item of a card: [code] is the fixed category, journal item or Garmin item name; [ownCategory] the id of an own category. */
data class EnergyItem(val kind: ItemKind, val code: String?, val ownCategory: Long?)

data class PatternHeadline(val metric: EnergyMetric, val delta: Double, val effectSd: Double, val valence: Valence?)

/** An OK card. [withDays] and [withoutDays] count the days with a reading of the headline metric in each group, so [sampleSize] is their minimum. */
data class EnergyPatternCard(
    val item: EnergyItem,
    val strength: Strength,
    val headline: PatternHeadline,
    val sampleSize: Int,
    val withDays: Int,
    val withoutDays: Int,
)

/** An item without a card that the person has logged on 1 to 4 logging days; [sampleSize] is that number of days WITH it, "{n} van 5" (ADR 0034 D15). */
data class PatternProgress(val item: EnergyItem, val sampleSize: Int)

/** The rounded mean of `extra` over the item's moments that have one. */
data class MomentEffectMean(val item: EnergyItem, val extraMean: Int, val n: Int)

/** The answer of `GET /api/energy/patterns` for a person with consent. Health data: [toString] says nothing of it. */
class EnergyPatterns internal constructor(
    val loggingDays: Int,
    val since: LocalDate?,
    val cards: List<EnergyPatternCard>,
    val progress: List<PatternProgress>,
    val momentEffects: List<MomentEffectMean>,
    /** The names of the person's own categories, archived ones included (D15 "patterns item name"): the web names an OWN item without a second request. */
    val ownCategoryNames: Map<Long, String> = emptyMap(),
) {
    override fun toString(): String = "EnergyPatterns(redacted)"

    companion object {
        const val MIN_DAYS = EffectStats.MIN_OBSERVATIONS
        const val PROGRESS_MAX = 5
        const val MOMENT_EFFECT_MIN_N = 3

        /** Pure: [PatternsWorld] in, the cards out. Reuses the ADR 0010 section 3 arithmetic (`EffectStats`, `EffectSeries.observationOf`) unchanged. */
        internal fun of(world: PatternsWorld): EnergyPatterns = PatternsComputation(world).run()

        /** For the tests of the invariants (EB7): the WITH and WITHOUT days of every item. Not part of the contract. */
        internal fun daySetsOf(world: PatternsWorld): Map<EnergyItem, DaySets> = PatternsComputation(world).daySets()
    }
}

/** The two groups of one item: the days WITH it and the days WITHOUT it, both from the person's logging days (section 10.2). */
internal class DaySets(val with: Set<LocalDate>, val without: Set<LocalDate>)

/** The own categories' moments with the effect each has (null = no effect), for the per-item mean. */
internal class MomentWithEffect(val moment: EnergyMoment, val effect: MomentEffect?)

/**
 * Everything the patterns of one person read, already in memory. Dates: [today] is the request's one date; the days looked at are `from..today`. The
 * series reach further back (for the 28-day baselines). [fatigue], [overLimit], [bodyBatteryAtWake] and [lowest] are daily series by local date;
 * [lowest] only has days with a line point at least every 2 hours between 08:00 and 20:00.
 */
internal class PatternsWorld(
    val today: LocalDate,
    val from: LocalDate,
    val moments: List<MomentWithEffect>,
    val ownCategories: List<OwnCategory>,
    val checkDates: Set<LocalDate>,
    val fatigue: Map<LocalDate, Int>,
    val overLimit: Map<LocalDate, Int>,
    val bodyBatteryAtWake: Map<LocalDate, Int>,
    val lowest: Map<LocalDate, Int>,
    val journal: List<JournalEntry>,
    val garminEvents: List<StoredBbEvent>,
    val workoutDates: Set<LocalDate>,
    /** The first logging day ever (a moment, a check or a battery day, any age); `since` of the answer (ADR 0034 D15). Null falls back to the first inside the window. */
    val firstLoggingDay: LocalDate? = null,
    /** ADR 0035 section 6: the dates with an `energy_battery_day` row (a logging day inside the window; over-limit source for the whole series range). */
    val batteryDays: Set<LocalDate> = emptySet(),
    /** The score of each part by date (days with a null score are absent), over the whole series range. */
    val batteryScores: Map<Battery, Map<LocalDate, Int>> = emptyMap(),
    /** `energy_battery_day.over_limit` by date (1 = yes, 0 = no; a day row with no answer is absent). Only dates of [batteryDays]; it wins over [overLimit] there. */
    val batteryOverLimit: Map<LocalDate, Int> = emptyMap(),
)

private class PatternsComputation(private val w: PatternsWorld) {
    /** ADR 0035 section 6.1: the battery day's answer where the day row exists, else the old check's. */
    private val overLimitSeries: Map<LocalDate, Int> = w.overLimit.filterKeys { it !in w.batteryDays } + w.batteryOverLimit

    private fun score(part: Battery): Map<LocalDate, Int> = w.batteryScores[part].orEmpty()

    private val seriesOf: Map<EnergyMetric, Map<LocalDate, Int>> = mapOf(
        EnergyMetric.BODY_NEXT to score(Battery.BODY),
        EnergyMetric.FEELING_NEXT to score(Battery.FEELING),
        EnergyMetric.MIND_NEXT to score(Battery.MIND),
        EnergyMetric.BB_WAKE_NEXT to w.bodyBatteryAtWake,
        EnergyMetric.OVER_LIMIT_NEXT to overLimitSeries,
        EnergyMetric.FATIGUE_NEXT to w.fatigue,
        EnergyMetric.LOWEST_SAME to w.lowest,
        EnergyMetric.BODY_SAME to score(Battery.BODY),
        EnergyMetric.FEELING_SAME to score(Battery.FEELING),
        EnergyMetric.MIND_SAME to score(Battery.MIND),
        EnergyMetric.FATIGUE_SAME to w.fatigue,
    )
    private val window = generateSequence(w.from) { it.plusDays(1) }.takeWhile { !it.isAfter(w.today) }.toList().toSet()
    private val momentsInWindow = w.moments.filter { it.moment.localDate in window }
    private val journalInWindow = w.journal.filter { it.date in window }

    /** Logging days (ADR 0035 section 6.2): a day with a moment, an old check or a battery day. */
    private val logging: Set<LocalDate> =
        (momentsInWindow.map { it.moment.localDate } + w.checkDates.filter { it in window } + w.batteryDays.filter { it in window }).toSet()
    private val journalDates = journalInWindow.map { it.date }.toSet()
    private val journalStart: LocalDate? = journalDates.minOrNull()

    private val observations = HashMap<Pair<EnergyMetric, LocalDate>, Observation?>()

    private fun observation(metric: EnergyMetric, date: LocalDate): Observation? = observations.getOrPut(metric to date) {
        val day = if (metric.sameDay) date else date.plusDays(1)
        EffectSeries.observationOf(seriesOf.getValue(metric), day, metric.fallbackMargin)
    }

    /** A next-day metric counts D when D + 1 <= today; a same-day one when D <= today - 1 (ADR 0010 section 3). */
    private fun eligible(metric: EnergyMetric, date: LocalDate) = if (metric.sameDay) date <= w.today.minusDays(1) else date.plusDays(1) <= w.today

    private class Candidate(val item: EnergyItem, val withDays: Set<LocalDate>, val base: Set<LocalDate>)

    private class Group(val present: List<Observation>) {
        val stats = EffectStats.aggregate(present)
    }

    private fun candidates(): List<Candidate> {
        val result = mutableListOf<Candidate>()
        for (c in FixedCategory.entries) {
            val days = momentsInWindow.filter { it.moment.category == c }.map { it.moment.localDate }.toSet()
            result += Candidate(EnergyItem(ItemKind.CATEGORY, c.name, null), days, logging)
        }
        for (c in w.ownCategories.sortedBy { it.id }) {
            val days = momentsInWindow.filter { it.moment.ownCategory == c.id }.map { it.moment.localDate }.toSet()
            result += Candidate(EnergyItem(ItemKind.OWN, null, c.id), days, logging)
        }
        val journalBase = journalStart?.let { start -> (logging + journalDates).filter { it >= start }.toSet() }.orEmpty()
        for (item in JournalItem.entries) {
            val days = journalInWindow.filter { it.item == item }.map { it.date }.toSet()
            if (days.isNotEmpty()) result += Candidate(EnergyItem(ItemKind.JOURNAL, item.name, null), days, journalBase)
        }
        for (item in GarminItem.entries) result += Candidate(EnergyItem(ItemKind.GARMIN, item.name, null), garminDays(item), logging)
        return result
    }

    /** Days of [window] with the Garmin item; thresholds of ADR 0010 section 5 (`MomentRules`). */
    private fun garminDays(item: GarminItem): Set<LocalDate> = when (item) {
        GarminItem.WORKOUT -> w.workoutDates.filter { it in window }.toSet()
        else -> w.garminEvents.filter { it.date in window && qualifies(item, it) }.map { it.date }.toSet()
    }

    private fun qualifies(item: GarminItem, event: StoredBbEvent): Boolean {
        val seconds = event.durationSeconds ?: return false
        return when (item) {
            GarminItem.GARMIN_NAP -> event.type == "NAP" && seconds >= MomentRules.NAP_MIN_SECONDS
            GarminItem.GARMIN_RELAX ->
                event.type == "RECOVERY" && seconds >= MomentRules.RECOVERY_MIN_SECONDS && (event.impact ?: Int.MIN_VALUE) >= MomentRules.RECOVERY_MIN_IMPACT
            GarminItem.GARMIN_STRESS ->
                event.type == "STRESS" && seconds >= MomentRules.STRESS_MIN_SECONDS && (event.impact ?: Int.MAX_VALUE) <= MomentRules.STRESS_MAX_IMPACT
            GarminItem.WORKOUT -> false
        }
    }

    private fun group(metric: EnergyMetric, dates: Collection<LocalDate>): Group =
        Group(dates.sorted().filter { eligible(metric, it) }.mapNotNull { observation(metric, it) })

    private class Evaluated(val item: EnergyItem, val card: EnergyPatternCard?, val sampleSize: Int)

    private fun evaluate(c: Candidate): Evaluated {
        val withDays = c.withDays.filter { it in c.base }
        val withoutDays = c.base - c.withDays
        val withGroup = EnergyMetric.entries.associateWith { group(it, withDays) }
        val withoutGroup = EnergyMetric.entries.associateWith { group(it, withoutDays) }
        val usable = EnergyMetric.entries.filter { withGroup.getValue(it).stats.meanZ != null && withoutGroup.getValue(it).stats.meanZ != null }
        fun diff(m: EnergyMetric) = (withGroup.getValue(m).stats.meanZ ?: 0.0) - (withoutGroup.getValue(m).stats.meanZ ?: 0.0)
        val best = EffectStats.bestMetric(usable, ::diff) // metric order; the same selection as the ADR 0010 journal cards
        if (best == null) return Evaluated(c.item, null, withDays.size)
        val wg = withGroup.getValue(best)
        val og = withoutGroup.getValue(best)
        val sd = diff(best)
        val delta = (wg.stats.delta ?: 0.0) - (og.stats.delta ?: 0.0)
        val size = minOf(wg.stats.sampleSize, og.stats.sampleSize)
        val card = EnergyPatternCard(
            c.item, if (EffectStats.isClear(sd)) Strength.CLEAR else Strength.SMALL,
            PatternHeadline(best, Rounding.round(delta, 1), Rounding.round(sd, 1), EffectStats.valence(best.betterWhenUp, sd)),
            size, wg.stats.sampleSize, og.stats.sampleSize,
        )
        return Evaluated(c.item, card, size)
    }

    fun run(): EnergyPatterns {
        val candidates = candidates()
        val order = candidates.withIndex().associate { (i, c) -> c.item to i }
        val evaluated = candidates.map { evaluate(it) }
        val okOrder = EffectStats.okOrder<EnergyPatternCard>({ it.headline.effectSd }, { it.sampleSize }, { order.getValue(it.item) })
        // D15: only CLEAR cards (a WORSE or BETTER word); a SMALL result is not shown
        val ranked = evaluated.mapNotNull { it.card }.filter { it.strength == Strength.CLEAR }.sortedWith(okOrder)
        // D15: progress = the logging days WITH the item, from the first logged day, for the items without a card yet; at most 5, the largest first
        val progress = evaluated.filter { it.card == null && it.sampleSize in 1 until EnergyPatterns.MIN_DAYS }
            .sortedWith(compareBy<Evaluated>({ -it.sampleSize }, { order.getValue(it.item) }))
            .take(EnergyPatterns.PROGRESS_MAX).map { PatternProgress(it.item, it.sampleSize) }
        return EnergyPatterns(logging.size, w.firstLoggingDay ?: logging.minOrNull(), ranked, progress, momentEffectMeans(order), w.ownCategories.associate { it.id to it.name })
    }

    /** For the tests of the invariants (EB7): the WITH and WITHOUT days of every item. Not part of the contract. */
    fun daySets(): Map<EnergyItem, DaySets> =
        candidates().associate { c -> c.item to DaySets(c.withDays.filter { it in c.base }.toSet(), c.base - c.withDays) }

    private fun momentEffectMeans(order: Map<EnergyItem, Int>): List<MomentEffectMean> {
        val byItem = momentsInWindow.groupBy { m ->
            m.moment.category?.let { EnergyItem(ItemKind.CATEGORY, it.name, null) } ?: EnergyItem(ItemKind.OWN, null, m.moment.ownCategory)
        }
        return byItem.mapNotNull { (item, moments) ->
            val extras = moments.mapNotNull { it.effect?.extra }
            if (extras.size < EnergyPatterns.MOMENT_EFFECT_MIN_N) null
            else MomentEffectMean(item, Rounding.round(extras.sum().toDouble() / extras.size, 0).toInt(), extras.size)
        }.sortedBy { order[it.item] ?: Int.MAX_VALUE }
    }
}
