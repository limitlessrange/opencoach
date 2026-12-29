package dev.opencoach.core.energy

import dev.opencoach.core.dashboard.Rounding
import dev.opencoach.core.effect.EffectSeries
import dev.opencoach.core.effect.EffectStats
import dev.opencoach.core.effect.Observation
import dev.opencoach.core.effect.PatternChance
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.MomentRules
import dev.opencoach.core.journal.port.StoredBbEvent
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

/** An OK card: a metric that passed the chance bar (ADR 0034 section 19), always CLEAR. [withDays] and [withoutDays] count the days with a reading of the headline metric in each group, so [sampleSize] is their minimum. */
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
    /** The logging days inside the last 56 days (`EnergyInsightRules.LIKE_TODAY_DAYS`): the old meaning, which a client on a phone still words as "8 weeks". */
    val loggingDays: Int,
    /** The logging days inside the 26 weeks the page looks at (ADR 0034 section 19.5 `lookback.loggingDays`). */
    val lookbackLoggingDays: Int,
    val since: LocalDate?,
    val cards: List<EnergyPatternCard>,
    val progress: List<PatternProgress>,
    /** Items logged on 5 or more logging days in the 26 weeks without a card, in catalogue order, never cut off (section 19.4). */
    val unclear: List<EnergyItem>,
    val momentEffects: List<MomentEffectMean>,
    /** The names of the person's own categories, archived ones included (D15 "patterns item name"): the web names an OWN item without a second request. */
    val ownCategoryNames: Map<Long, String> = emptyMap(),
    /** The scores against what the watch measured (section 21); null = the watch measured nothing in the 26 weeks. */
    val measured: MeasuredLinks? = null,
) {
    override fun toString(): String = "EnergyPatterns(redacted)"

    companion object {
        const val MIN_DAYS = EffectStats.MIN_OBSERVATIONS
        const val PROGRESS_MAX = 5

        /** From this rounded size a mean of `extra` is worth a sentence (section 19.10). */
        const val MOMENT_EFFECT_MIN_SIZE = 2

        /** Pure: [PatternsWorld] in, the cards out. The ADR 0010 section 3 arithmetic (`EffectStats`, `EffectSeries.observationOf`) plus the chance bar of ADR 0034 section 19 ([PatternChance]). */
        internal fun of(world: PatternsWorld): EnergyPatterns = PatternsComputation(world).run()

        /** For the tests of the invariants (EB7): the WITH and WITHOUT days of every item. Not part of the contract. */
        internal fun daySetsOf(world: PatternsWorld): Map<EnergyItem, DaySets> = PatternsComputation(world).daySets()

        /** For the tests of the invariants (EB7): the WITH and WITHOUT days `LOWEST_SAME` reads (ADR 0034 section 20.7). Not part of the contract. */
        internal fun lowestSameSetsOf(world: PatternsWorld): Map<EnergyItem, DaySets> = PatternsComputation(world).lowestSameSets()
    }
}

/** The two groups of one item: the days WITH it and the days WITHOUT it, both from the person's logging days (section 10.2). */
internal class DaySets(val with: Set<LocalDate>, val without: Set<LocalDate>)

/** The own categories' moments with the effect each has (null = no effect), for the per-item mean. */
internal class MomentWithEffect(val moment: EnergyMoment, val effect: MomentEffect?)

/**
 * Everything the patterns of one person read, already in memory. Dates: [today] is the request's one date; the days looked at are `from..today` (26 weeks,
 * `EnergyInsightRules.PATTERN_DAYS`: the logging days, the journal base, the cards, the progress and the moment effects). The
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
    /** ADR 0034 section 21: the length of the night and the day's average stress as Garmin reported them, over the whole series range. */
    val sleepSeconds: Map<LocalDate, Int> = emptyMap(),
    val stressAvg: Map<LocalDate, Int> = emptyMap(),
    /** The person uses something that changes the heart rate: stress is not compared (section 21.7). */
    val heartRateMedication: Boolean = false,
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

    /**
     * ADR 0034 section 20.7, for `LOWEST_SAME` only: a logging day there is a day with a moment that is NOT `asked`, a check or a battery day. An `asked`
     * moment was found because energy moved, so a day that was only logged because energy fell must not stand on the WITHOUT side of any item.
     */
    private val loggingLowest: Set<LocalDate> =
        (momentsInWindow.filter { !it.moment.asked }.map { it.moment.localDate } + w.checkDates.filter { it in window } + w.batteryDays.filter { it in window }).toSet()

    private val observations = HashMap<Pair<EnergyMetric, LocalDate>, Observation?>()

    private fun observation(metric: EnergyMetric, date: LocalDate): Observation? = observations.getOrPut(metric to date) {
        val day = if (metric.sameDay) date else date.plusDays(1)
        EffectSeries.observationOf(seriesOf.getValue(metric), day, metric.fallbackMargin)
    }

    /** A next-day metric counts D when D + 1 <= today; a same-day one when D <= today - 1 (ADR 0010 section 3). */
    private fun eligible(metric: EnergyMetric, date: LocalDate) = if (metric.sameDay) date <= w.today.minusDays(1) else date.plusDays(1) <= w.today

    /** [lowestBase] is [base] under the logging days of `LOWEST_SAME`; [allAsked] the dates whose moments of this item are all `asked` (section 20.7). */
    private class Candidate(
        val item: EnergyItem,
        val withDays: Set<LocalDate>,
        val base: Set<LocalDate>,
        val lowestBase: Set<LocalDate>,
        val allAsked: Set<LocalDate> = emptySet(),
    ) {
        /** The two day sets of `LOWEST_SAME`: a date whose moments of the item are all asked is left out of both groups. */
        val lowestWith: Set<LocalDate> get() = (withDays - allAsked).filter { it in lowestBase }.toSet()
        val lowestWithout: Set<LocalDate> get() = lowestBase - withDays
    }

    private fun allAskedDates(moments: List<MomentWithEffect>): Set<LocalDate> =
        moments.groupBy { it.moment.localDate }.filterValues { day -> day.all { it.moment.asked } }.keys

    private class Group(val dated: List<Pair<LocalDate, Observation>>) {
        val stats = EffectStats.aggregate(dated.map { it.second })
        val readings: List<PatternChance.Reading> get() = dated.map { PatternChance.Reading(it.first, it.second.z) }
    }

    private fun candidates(): List<Candidate> {
        val result = mutableListOf<Candidate>()
        for (c in FixedCategory.entries) {
            val own = momentsInWindow.filter { it.moment.category == c }
            result += Candidate(EnergyItem(ItemKind.CATEGORY, c.name, null), own.map { it.moment.localDate }.toSet(), logging, loggingLowest, allAskedDates(own))
        }
        for (c in w.ownCategories.sortedBy { it.id }) {
            val own = momentsInWindow.filter { it.moment.ownCategory == c.id }
            result += Candidate(EnergyItem(ItemKind.OWN, null, c.id), own.map { it.moment.localDate }.toSet(), logging, loggingLowest, allAskedDates(own))
        }
        val journalBase = journalStart?.let { start -> (logging + journalDates).filter { it >= start }.toSet() }.orEmpty()
        val journalBaseLowest = journalStart?.let { start -> (loggingLowest + journalDates).filter { it >= start }.toSet() }.orEmpty()
        for (item in JournalItem.entries) {
            val days = journalInWindow.filter { it.item == item }.map { it.date }.toSet()
            if (days.isNotEmpty()) result += Candidate(EnergyItem(ItemKind.JOURNAL, item.name, null), days, journalBase, journalBaseLowest)
        }
        for (item in GarminItem.entries) result += Candidate(EnergyItem(ItemKind.GARMIN, item.name, null), garminDays(item), logging, loggingLowest)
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
        Group(dates.sorted().filter { eligible(metric, it) }.mapNotNull { date -> observation(metric, date)?.let { date to it } })

    /** [withDays] is the number of logging days WITH the item in the window: what [EnergyPatterns.progress] and [EnergyPatterns.unclear] go by (section 19.4). */
    private class Evaluated(val item: EnergyItem, val card: EnergyPatternCard?, val withDays: Int)

    private fun evaluate(c: Candidate): Evaluated {
        val withDays = c.withDays.filter { it in c.base }
        val withoutDays = c.base - c.withDays
        // ADR 0034 section 20.7: LOWEST_SAME has its own day sets (no day that was only logged because energy fell); every other metric keeps the logging days
        val withGroup = EnergyMetric.entries.associateWith { group(it, if (it == EnergyMetric.LOWEST_SAME) c.lowestWith else withDays) }
        val withoutGroup = EnergyMetric.entries.associateWith { group(it, if (it == EnergyMetric.LOWEST_SAME) c.lowestWithout else withoutDays) }
        // ADR 0034 section 19.1 and 19.2: only a metric that passes the chance bar can head a card; of those the largest |d| (metric order breaks a tie)
        val usable = EnergyMetric.entries.filter {
            withGroup.getValue(it).stats.meanZ != null && withoutGroup.getValue(it).stats.meanZ != null &&
                PatternChance.passes(withGroup.getValue(it).readings, withoutGroup.getValue(it).readings)
        }
        fun diff(m: EnergyMetric) = (withGroup.getValue(m).stats.meanZ ?: 0.0) - (withoutGroup.getValue(m).stats.meanZ ?: 0.0)
        val best = EffectStats.bestMetric(usable, ::diff)
        if (best == null) return Evaluated(c.item, null, withDays.size)
        val wg = withGroup.getValue(best)
        val og = withoutGroup.getValue(best)
        val sd = diff(best)
        val delta = (wg.stats.delta ?: 0.0) - (og.stats.delta ?: 0.0)
        val size = minOf(wg.stats.sampleSize, og.stats.sampleSize)
        val card = EnergyPatternCard(
            c.item, Strength.CLEAR, // a passing metric has a rounded |d| of at least 0.5 (section 19.1)
            PatternHeadline(best, Rounding.round(delta, 1), Rounding.round(sd, 1), EffectStats.valence(best.betterWhenUp, sd)),
            size, wg.stats.sampleSize, og.stats.sampleSize,
        )
        return Evaluated(c.item, card, withDays.size)
    }

    fun run(): EnergyPatterns {
        val candidates = candidates()
        val order = candidates.withIndex().associate { (i, c) -> c.item to i }
        val evaluated = candidates.map { evaluate(it) }
        val okOrder = EffectStats.okOrder<EnergyPatternCard>({ it.headline.effectSd }, { it.sampleSize }, { order.getValue(it.item) })
        val ranked = evaluated.mapNotNull { it.card }.sortedWith(okOrder)
        // section 19.4: by the logging days WITH the item, for the items without a card: 1-4 days progress (D15: at most 5, the most days first), 5 or more unclear
        val progress = evaluated.filter { it.card == null && it.withDays in 1 until EnergyPatterns.MIN_DAYS }
            .sortedWith(compareBy<Evaluated>({ -it.withDays }, { order.getValue(it.item) }))
            .take(EnergyPatterns.PROGRESS_MAX).map { PatternProgress(it.item, it.withDays) }
        val unclear = evaluated.filter { it.card == null && it.withDays >= EnergyPatterns.MIN_DAYS }.map { it.item } // catalogue order, never cut off
        val recent = logging.filter { !it.isBefore(w.today.minusDays(EnergyInsightRules.LIKE_TODAY_DAYS - 1)) }.size
        return EnergyPatterns(
            recent, logging.size, w.firstLoggingDay ?: logging.minOrNull(), ranked, progress, unclear, momentEffectMeans(order),
            w.ownCategories.associate { it.id to it.name }, MeasuredLinks.of(w),
        )
    }

    /** For the tests of the invariants (EB7): the WITH and WITHOUT days of every item. Not part of the contract. */
    fun daySets(): Map<EnergyItem, DaySets> =
        candidates().associate { c -> c.item to DaySets(c.withDays.filter { it in c.base }.toSet(), c.base - c.withDays) }

    /** For the tests of the invariants (EB7): the WITH and WITHOUT days of every item for `LOWEST_SAME` (section 20.7). Not part of the contract. */
    fun lowestSameSets(): Map<EnergyItem, DaySets> = candidates().associate { c -> c.item to DaySets(c.lowestWith, c.lowestWithout) }

    /**
     * ADR 0034 section 20.7: an `asked` moment was found because energy moved, so it is no part of what an activity did to the line. Section 19.10: an item is
     * listed only when its size is worth a sentence and chance is unlikely, with the mean per date as one reading: five moments of one day are one proof.
     */
    private fun momentEffectMeans(order: Map<EnergyItem, Int>): List<MomentEffectMean> {
        val byItem = momentsInWindow.filter { !it.moment.asked }.groupBy { m ->
            m.moment.category?.let { EnergyItem(ItemKind.CATEGORY, it.name, null) } ?: EnergyItem(ItemKind.OWN, null, m.moment.ownCategory)
        }
        return byItem.mapNotNull { (item, moments) ->
            val extras = moments.mapNotNull { m -> m.effect?.extra?.let { m.moment.localDate to it } }
            val perDate = extras.groupBy({ it.first }, { it.second }).values.map { it.average() }
            if (!PatternChance.awayFromZero(perDate)) return@mapNotNull null
            val mean = Rounding.round(extras.sumOf { it.second }.toDouble() / extras.size, 0).toInt()
            val sameSide = (mean > 0) == (perDate.sum() > 0) // one date with many moments can pull the shown mean over to the other side
            if (abs(mean) < EnergyPatterns.MOMENT_EFFECT_MIN_SIZE || !sameSide) null else MomentEffectMean(item, mean, extras.size)
        }.sortedBy { order[it.item] ?: Int.MAX_VALUE }
    }
}
