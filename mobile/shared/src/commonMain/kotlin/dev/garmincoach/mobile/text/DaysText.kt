package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.Agreement
import dev.garmincoach.mobile.api.DashboardDay
import dev.garmincoach.mobile.api.DataStatus
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.FactorRange
import dev.garmincoach.mobile.api.FactorStatus
import dev.garmincoach.mobile.api.History
import dev.garmincoach.mobile.api.HistoryDay
import dev.garmincoach.mobile.api.HistoryRange
import dev.garmincoach.mobile.api.Metric
import dev.garmincoach.mobile.api.RangeSource
import dev.garmincoach.mobile.api.RangeStatus
import dev.garmincoach.mobile.api.Readiness
import dev.garmincoach.mobile.api.ReadinessBand
import dev.garmincoach.mobile.api.ReadinessFactor
import dev.garmincoach.mobile.api.SleepFeedback
import dev.garmincoach.mobile.api.Trend
import dev.garmincoach.mobile.api.TrendDirection
import dev.garmincoach.mobile.api.TrendMetric
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.formatDayHeading
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.format.formatHoursMinutes
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.format.formatWeekdayShort
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.SleepLength
import dev.garmincoach.mobile.i18n.days
import kotlin.math.abs

// Dagen in design v2 form (system.md §7 ReadinessReceipt, BandRow, ExplainedChart; §8 chart grammar; the `day` mock).
// Structured API fields in (GET /api/dashboard?date=, GET /api/history), words out. Template text only, no free text.

/** One row of the day list: "zo 22 nov", the score and the band word (ADR 0013 days). */
data class DayRow(val date: String, val label: String, val score: String?, val band: String?, val a11y: String)

/** One factor of the readiness receipt (ADR 0004 factor + ADR 0011 range), ready to show. */
data class FactorLine(
    val key: FactorKey,
    val name: String,
    val value: Double?,
    val valueText: String,
    val unit: String?,
    /** Neutral word against the band and its arrow; null while the band warms up or without a value. */
    val place: BandPlace?,
    val points: Double?,
    val max: Double,
    val pointsText: String,
    /** "Deelscore 64 × 30% = 19,2 punten" (ADR 0004 arithmetic), shown on tap. */
    val arithmetic: String?,
    /** Why the factor has no value (MISSING). */
    val missing: String?,
    val range: FactorRange?,
)

/** The receipt's warming-up state: a sentence and, when the API gives the days, "8 van 14 dagen" ([have] of [of]). */
data class WarmingLine(val sentence: String, val count: String?, val have: Int, val of: Int)

/** One small-multiple row (14 nights). */
data class NightsRow(val key: FactorKey, val name: String, val values: List<Double?>, val valueText: String?, val unit: String?, val place: Int?, val range: FactorRange?)

object DaysText {
    /** The receipt and the multiples always show the factors in this order (fixed order, §1.7). */
    val FACTORS = listOf(FactorKey.SLEEP, FactorKey.HRV, FactorKey.RESTING_HR, FactorKey.BODY_BATTERY, FactorKey.LOAD)

    /** The metrics with a nightly series in /api/history that the explained chart can show. */
    val CHART_METRICS = listOf(FactorKey.HRV, FactorKey.SLEEP, FactorKey.RESTING_HR, FactorKey.BODY_BATTERY)

    /** The rows of the 14-night small multiples (HRV has the big chart above). */
    val NIGHTS = listOf(FactorKey.SLEEP, FactorKey.RESTING_HR, FactorKey.BODY_BATTERY)

    /** "zondag 22 nov" (the mock's day header). */
    fun heading(date: String, lang: Lang): String {
        val weekday = formatDayHeading(date, lang).substringBefore(' ')
        return "$weekday ${formatDayShort(date, lang)}"
    }

    /** "zo 22 nov". */
    fun shortLabel(date: String, lang: Lang): String = "${formatWeekdayShort(date, lang)} ${formatDayShort(date, lang)}"

    /** The day list, newest first; a day without a score still shows (with "geen score"). */
    fun listRows(history: History, lang: Lang): List<DayRow> {
        val d = lang.days
        return history.days.reversed().map { h ->
            val score = h.readinessScore?.takeIf { h.readinessStatus == null || h.readinessStatus == DataStatus.OK }?.let { formatNumber(it, lang) }
            val band = h.readinessBand?.takeIf { score != null && it != ReadinessBand.UNKNOWN }?.let { lang.dict.day.band[it] }
            val label = shortLabel(h.date, lang)
            DayRow(h.date, label, score, band, d.dayRowA11y(heading(h.date, lang), score, band))
        }
    }

    /** "19,2" or "10": one decimal unless it is whole. */
    fun points(value: Double?, lang: Lang): String =
        if (value != null && abs(value - kotlin.math.round(value)) < 0.05) formatNumber(value, lang) else formatNumber(value, lang, 1)

    /** A factor's value as the receipt shows it: load with 2 decimals, the rest whole. */
    fun factorValue(key: FactorKey, value: Double?, lang: Lang): String = formatNumber(value, lang, if (key == FactorKey.LOAD) 2 else 0)

    private fun factorUnit(key: FactorKey, lang: Lang): String? = when (key) {
        FactorKey.SLEEP -> lang.dict.v2.unitScore
        FactorKey.HRV -> "ms"
        FactorKey.RESTING_HR -> "bpm"
        else -> null
    }

    /** Where a value sits: the v2 neutral words; load against its safe range in its own words. */
    fun place(key: FactorKey, value: Double?, range: FactorRange?, lang: Lang): BandPlace? {
        val p = TodayText.place(value, range, lang) ?: return null
        if (key != FactorKey.LOAD && range?.source != RangeSource.SAFE_RANGE) return p
        val d = lang.days
        return BandPlace(when { p.direction < 0 -> d.loadBelow; p.direction > 0 -> d.loadAbove; else -> d.loadWithin }, p.direction)
    }

    private fun factor(r: Readiness, key: FactorKey): ReadinessFactor? = r.factors.firstOrNull { it.key == key }

    fun factorLines(r: Readiness, lang: Lang): List<FactorLine> = FACTORS.mapNotNull { key ->
        val f = factor(r, key) ?: return@mapNotNull null
        val name = lang.dict.day.factorShort[key] ?: return@mapNotNull null
        val ok = f.status == FactorStatus.OK
        // ADR 0004: a MISSING factor's weight is re-normalised over the others, so the day's maxima are the effective
        // weights (they add up to 100). A MISSING factor has no maximum that day: no slot, "telt niet mee".
        val max = if (ok) f.effectiveWeight * 100 else 0.0
        FactorLine(
            key = key,
            name = name,
            value = f.value.takeIf { ok },
            valueText = if (ok) factorValue(key, f.value, lang) else "—",
            unit = factorUnit(key, lang),
            place = if (ok) place(key, f.value, f.range, lang) else null,
            points = f.contribution.takeIf { ok },
            max = max,
            pointsText = if (ok) lang.dict.v2.pointsOf(points(f.contribution, lang), points(max, lang)) else lang.days.notCounted,
            arithmetic = if (ok && f.subScore != null && f.contribution != null) {
                lang.days.arithmetic(formatNumber(f.subScore, lang, 1), "${formatNumber(f.effectiveWeight * 100, lang)}%", points(f.contribution, lang))
            } else null,
            missing = if (ok) null else f.missingReason?.let { lang.dict.day.missing[it] } ?: lang.dict.day.missing.values.firstOrNull(),
            range = f.range,
        )
    }

    /** True when the readiness has a score to show (status OK with a known band). */
    fun hasScore(r: Readiness): Boolean = r.status == DataStatus.OK && r.score != null && r.band != null && r.band != ReadinessBand.UNKNOWN

    /**
     * "66 van 100: matig. Slaap en HRV kosten de meeste punten; je belasting is in orde." The two factors that lose the
     * most points (at least 1) are named; factors with all their points are "in orde".
     */
    fun receiptTakeaway(r: Readiness, lang: Lang): String {
        val d = lang.days
        if (!hasScore(r)) return d.noReadiness
        val band = r.band?.let { lang.dict.day.band[it] } ?: ""
        val ok = FACTORS.mapNotNull { k -> factor(r, k)?.takeIf { it.status == FactorStatus.OK && it.contribution != null } }
        val lost = ok.map { it to (it.effectiveWeight * 100 - (it.contribution ?: 0.0)) }
        val costly = lost.filter { it.second >= 1.0 }.sortedByDescending { it.second }.take(2).map { it.first.key }
        val fine = lost.filter { it.second < 0.05 }.map { it.first.key }
        fun names(keys: List<FactorKey>) = keys.mapNotNull { d.factorInText[it] }
        return d.receiptTakeaway(formatNumber(r.score, lang), band, names(costly), names(fine))
    }

    /** "66 = 19,2 + 16,4 + … (65,8, afgerond)", numbers only; the parenthesis only when the exact sum differs. */
    fun writtenSum(r: Readiness, lang: Lang): String? {
        if (!hasScore(r)) return null
        val d = lang.days
        val parts = FACTORS.mapNotNull { k -> factor(r, k)?.takeIf { it.status == FactorStatus.OK && it.contribution != null } }
        if (parts.isEmpty()) return null
        val exact = parts.sumOf { it.contribution ?: 0.0 }
        // V5-2 §15.4: the formula line carries numbers only; the names live in the legend under the bar ([legend]).
        val text = parts.joinToString(" + ") { points(it.contribution, lang) }
        val score = r.score ?: return null
        val differs = abs(exact - score) >= 0.05
        return d.writtenSum(formatNumber(score, lang), text, if (differs) formatNumber(exact, lang, 1) else null)
    }

    /** One legend item under the slot bar (V5-2 §15.4): the factor's shape (by [key]), its name and its value, "Slaap 19,2". */
    data class LegendItem(val key: FactorKey, val name: String, val valueText: String, val spoken: String)

    /**
     * The legend under the slot bar, in bar order (the factors that have a slot): name + value for each, one wrapping row on screen.
     * [LegendItem.spoken] is one sentence per item ("Slaap: 19,2 van 30 punten."); a screen reader reads them in bar order.
     */
    fun legend(r: Readiness, lang: Lang): List<LegendItem> {
        val d = lang.dict.v2
        return factorLines(r, lang).filter { it.max > 0 }.map { l ->
            val name = capitalise(lang.days.factorInText[l.key] ?: l.name)
            val value = points(l.points ?: 0.0, lang)
            LegendItem(l.key, name, value, "$name: ${d.pointsOf(value, points(l.max, lang))}.")
        }
    }

    private fun capitalise(s: String) = if (s.isEmpty()) s else s[0].uppercaseChar() + s.substring(1)

    /** The load's safe range for the receipt foot ("0,8", "1,3"). */
    fun loadRange(r: Readiness, lang: Lang): Pair<String, String> {
        val range = factor(r, FactorKey.LOAD)?.range
        return formatNumber(range?.low ?: 0.8, lang, 1) to formatNumber(range?.high ?: 1.3, lang, 1)
    }

    /** ADR 0011 U5: an SD28-derived band needs 14 nights in its 28-day baseline (`nightsNeeded = 14 - sampleDays`). */
    const val BASELINE_NIGHTS = 14

    /** ADR 0004 R6 / ADR 0011: the load ratio needs 27 days of history. */
    const val LOAD_DAYS = 27

    /**
     * The warming-up line when any factor's band warms up (ADR 0011); null when all bands are known. The factor that
     * needs the longest sets it: an SD28-derived band counts to 14 nights, the load to 27 days. When the API gives no
     * `nightsNeeded` for a warming band there is no number and no count (nothing invented).
     */
    fun warming(r: Readiness, lang: Lang): WarmingLine? {
        val warming = r.factors.filter { it.range?.status == RangeStatus.WARMING_UP }
        if (warming.isEmpty()) return null
        val d = lang.days
        val unknown = WarmingLine(d.warmingUnknown, null, 0, 0)
        if (warming.any { it.range?.nightsNeeded == null }) return unknown
        val f = warming.maxBy { it.range?.nightsNeeded ?: 0 }
        val n = f.range?.nightsNeeded ?: return unknown
        return if (f.key == FactorKey.LOAD) {
            val have = (LOAD_DAYS - n).coerceIn(0, LOAD_DAYS)
            WarmingLine(d.warmingDays(n), d.warmingDaysCount(have, LOAD_DAYS), have, LOAD_DAYS)
        } else {
            val have = (BASELINE_NIGHTS - n).coerceIn(0, BASELINE_NIGHTS)
            WarmingLine(lang.dict.v2.warming(n), lang.dict.v2.warmingCount(have, BASELINE_NIGHTS), have, BASELINE_NIGHTS)
        }
    }

    // ---- history windows (ADR 0013: a series always ends at the server's today) ----

    /** The fixed range to ask for so that a window of [range] ending at [date] is inside it; today = no extra days. */
    fun fetchRange(range: HistoryRange, today: String?, date: String?): HistoryRange {
        val t = CalendarDate.parse(today)
        val d = CalendarDate.parse(date)
        val back = if (t != null && d != null) (t.epochDay - d.epochDay).coerceAtLeast(0) else 0
        val need = range.days + back
        return HistoryRange.entries.firstOrNull { it.days >= need } ?: HistoryRange.YEAR
    }

    /** The [n] calendar days ending at [end] (oldest first), missing days left out. */
    fun window(days: List<HistoryDay>, end: String, n: Int): List<HistoryDay> {
        val e = CalendarDate.parse(end) ?: return days.takeLast(n)
        val from = e.epochDay - n + 1
        return days.filter { h -> CalendarDate.parse(h.date)?.epochDay?.let { it in from..e.epochDay } == true }
    }

    fun value(h: HistoryDay, key: FactorKey): Double? = when (key) {
        FactorKey.SLEEP -> h.sleepScore
        FactorKey.HRV -> h.hrv
        FactorKey.RESTING_HR -> h.restingHr
        FactorKey.BODY_BATTERY -> h.bodyBatteryAtWake
        FactorKey.LOAD -> h.loadRatio
        FactorKey.UNKNOWN -> null
    }

    /** "46 ms", "55 bpm", "64". */
    fun valueWithUnit(key: FactorKey, value: Double?, lang: Lang): String = when (key) {
        FactorKey.HRV -> "${formatNumber(value, lang)} ms"
        FactorKey.RESTING_HR -> "${formatNumber(value, lang)} bpm"
        else -> factorValue(key, value, lang)
    }

    /** Direction against the band (−1, 0, +1), or null without a usable band (warming up: no band, no word, §10). */
    fun direction(value: Double?, range: FactorRange?, lang: Lang): Int? = TodayText.place(value, range, lang)?.direction

    private fun usableBand(range: FactorRange?): Boolean =
        range?.low != null && range.high != null && range.status != RangeStatus.WARMING_UP && range.status != RangeStatus.UNKNOWN

    /**
     * The explained chart's takeaway: "HRV zakte vandaag naar 46 ms: onder je normaal en je laagste in 4 weken."
     * Direction = against the night before (a change under 0,5 is "bleef"); the superlative only with ≥ 5 nights.
     */
    fun chartTakeaway(key: FactorKey, values: List<Double?>, range: FactorRange?, window: HistoryRange, today: Boolean, lang: Lang): String {
        val d = lang.days
        val last = values.lastOrNull() ?: return d.chartNoValue(today)
        val before = values.dropLast(1).filterNotNull()
        val prev = before.lastOrNull()
        val change = prev?.let { last - it } ?: 0.0
        val dir = when { abs(change) < 0.5 -> 0; change < 0 -> -1; else -> 1 }
        val clauses = buildList {
            direction(last, range, lang)?.let { add(d.placeClause(it)) }
            if (before.size >= 4) {
                if (before.all { last < it }) add(d.superlative(true, window))
                else if (before.all { last > it }) add(d.superlative(false, window))
            }
        }
        return d.chartTakeaway(d.chartSubject[key] ?: "", dir, today, valueWithUnit(key, last, lang), clauses)
    }

    /** "Wat zie je?": what the marks are, what the band is (how many earlier nights sat in it), what to notice today. */
    fun chartWatZieJe(values: List<Double?>, range: FactorRange?, today: Boolean, lang: Lang): String {
        val d = lang.days
        val s2 = if (!usableBand(range)) d.chartNoBand else {
            val low = range?.low ?: 0.0
            val high = range?.high ?: 0.0
            val earlier = values.dropLast(1).filterNotNull()
            val inBand = earlier.count { it in low..high }
            if (earlier.isEmpty()) null else if (inBand == earlier.size) d.chartAllIn else d.chartSomeIn(inBand, earlier.size)
        }
        val s3 = if (usableBand(range)) direction(values.lastOrNull(), range, lang)?.let { d.chartToday(it, today) } else null
        return listOfNotNull(d.chartWatZieJe1, s2, s3).joinToString(" ")
    }

    /** VoiceOver label of a chart: takeaway facts as plain words (§12: no abbreviations). */
    fun chartA11y(key: FactorKey, values: List<Double?>, range: FactorRange?, window: HistoryRange, today: Boolean, lang: Lang): String {
        val d = lang.days
        val band = usableBand(range)
        return d.chartA11y(
            d.nightsName[key] ?: "", window.days,
            if (band) formatNumber(range?.low, lang) else null, if (band) formatNumber(range?.high, lang) else null,
            d.unitLong[key] ?: "", values.lastOrNull()?.let { formatNumber(it, lang) }, today,
        )
    }

    /** The rows under the explained chart: every chart metric except the one it shows (tap a row to show it there). */
    fun nightsKeys(charted: FactorKey): List<FactorKey> = if (charted == FactorKey.HRV) NIGHTS else CHART_METRICS.filter { it != charted }

    /** A day value against its own 28-day mean ± 1 SD (stress, steps): the neutral v2 word; null without a baseline. */
    fun usualPlace(m: Metric, lang: Lang): BandPlace? {
        val b = m.baseline28d?.takeIf { it.valid } ?: return null
        val mean = b.mean ?: return null
        val sd = b.sd ?: return null
        return TodayText.place(m.value, FactorRange(FactorKey.UNKNOWN, RangeStatus.IN_RANGE, mean - sd, mean + sd), lang)
    }

    /** The small multiples: one row per metric with its 14 values, today's value and its short place word. */
    fun nightsRows(window: List<HistoryDay>, bands: Map<FactorKey, FactorRange>, lang: Lang, keys: List<FactorKey> = NIGHTS): List<NightsRow> = keys.map { key ->
        val values = window.map { value(it, key) }
        val range = bands[key]
        val last = values.lastOrNull()
        NightsRow(
            key = key,
            name = lang.days.nightsName[key] ?: "",
            values = values,
            valueText = last?.let { factorValue(key, it, lang) },
            unit = when (key) { FactorKey.RESTING_HR -> "bpm"; FactorKey.HRV -> "ms"; else -> null },
            place = direction(last, range, lang),
            range = range,
        )
    }

    /** "Vandaag lagen slaap en Body Battery onder je normaal, en lag rusthartslag erboven." */
    fun nightsTakeaway(rows: List<NightsRow>, today: Boolean, lang: Lang): String? {
        val d = lang.days
        val placed = rows.filter { it.place != null }
        if (placed.isEmpty()) return null
        fun names(p: (Int) -> Boolean) = placed.filter { p(it.place ?: 0) }.mapNotNull { d.factorInText[it.key] }
        return d.nightsTakeaway(names { it < 0 }, names { it > 0 }, names { it == 0 }, today)
    }

    // ---- Jouw ochtend (ADR 0008 you vs. Garmin) ----

    /** The check-in energy of [day] (1..5), from the day itself or its you-vs-Garmin entry. */
    fun energy(day: DashboardDay): Int? =
        day.checkin?.takeIf { it.date == day.date }?.energy ?: day.youVsGarmin.firstOrNull { it.date == day.date }?.energy

    fun energyWord(energy: Int?, lang: Lang): String? = energy?.let { lang.dict.v2.energyWords.getOrNull(it - 1) }

    fun agreementSentence(day: DashboardDay, lang: Lang): String? =
        day.youVsGarmin.firstOrNull { it.date == day.date }?.agreement?.takeIf { it != Agreement.UNKNOWN }?.let { lang.days.agreement[it] }

    // ---- trends (ADR 0004 §trends: last 30 days against 6 months) ----

    fun trendSentence(t: Trend, lang: Lang, minDays: Int = 14): String? {
        val d = lang.days
        val subject = d.trendSubject[t.metric] ?: return null
        if (t.status != DataStatus.OK) return d.trendNotEnough(subject, t.recent.n, minDays)
        val direction = t.direction?.takeIf { it != TrendDirection.UNKNOWN } ?: return null
        val fmt: (Double?) -> String = { v -> if (t.metric == TrendMetric.SLEEP_DURATION) formatHoursMinutes(v) else formatNumber(v, lang, 1) }
        return d.trendSentence(subject, direction, fmt(t.recent.mean), fmt(t.longTerm.mean))
    }

    // ---- sleep feedback (ADR 0011 §4; frontend/lib/sleepFeedback.ts) ----

    private val PREFIX = Regex("^(POSITIVE|NEGATIVE)_(?:(LONG_AND|LONG_BUT|SHORT_BUT|SHORT_AND)_)?(.+)$")

    fun sleepScoreText(code: String?, lang: Lang): String? {
        val m = code?.let { PREFIX.matchEntire(it) } ?: return null
        val quality = lang.days.sleepQuality[m.groupValues[3]] ?: return null
        val length = m.groupValues[2].takeIf { it.isNotEmpty() }?.let { SleepLength.valueOf(it) }
        return lang.days.sleepFeedbackSentence(length, quality)
    }

    /** The score feedback, then the insight; codes without copy show nothing; null = no line. */
    fun sleepFeedback(feedback: SleepFeedback?, lang: Lang): String? {
        if (feedback == null) return null
        val parts = listOfNotNull(sleepScoreText(feedback.score, lang), feedback.insight?.let { lang.days.sleepInsight[it] })
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }
}
