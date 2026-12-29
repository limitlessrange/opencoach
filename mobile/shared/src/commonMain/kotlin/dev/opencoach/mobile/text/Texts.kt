package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.CallReason
import dev.opencoach.mobile.api.CallReasonCode
import dev.opencoach.mobile.api.DataStatus
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.api.FactorKey
import dev.opencoach.mobile.api.FactorRange
import dev.opencoach.mobile.api.InsightCard
import dev.opencoach.mobile.api.InsightGroupKey
import dev.opencoach.mobile.api.InsightKind
import dev.opencoach.mobile.api.InsightStrength
import dev.opencoach.mobile.api.JournalCard
import dev.opencoach.mobile.api.JournalItem
import dev.opencoach.mobile.api.RangeSource
import dev.opencoach.mobile.api.RangeStatus
import dev.opencoach.mobile.api.RecoveredBy
import dev.opencoach.mobile.api.Trend
import dev.opencoach.mobile.api.TrendMetric
import dev.opencoach.mobile.format.DASH
import dev.opencoach.mobile.format.formatHoursMinutes
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.format.formatTypeKey
import dev.opencoach.mobile.format.formatZoneTime
import dev.opencoach.mobile.i18n.Lang
import kotlin.math.abs

// Sentences built from the structured API fields, ported from frontend/lib/{bodyParts,call,range,insights,
// journalInsights}.ts. The backend sends codes only; every word is chosen here. Unknown codes give no text.

/** Body-part labels of the ADR 0009 catalogue ids ("knee-left" -> "Linkerknie" / "Left knee"). */
object BodyParts {
    private fun split(id: String): Pair<String, Boolean?> = when {
        id.endsWith("-left") -> id.removeSuffix("-left") to true
        id.endsWith("-right") -> id.removeSuffix("-right") to false
        else -> id to null
    }

    /** The name without alias ("Linker bovenste kuit"); an id outside the catalogue reads as its words. */
    fun name(id: String, lang: Lang): String? {
        val parts = lang.dict.home.parts
        val (base, left) = split(id)
        val muscle = parts.muscles[base] ?: return null
        return if (left == null) muscle.name else parts.sideName(left, muscle.name)
    }

    /** In running text: "linkerknie" / "left knee". */
    fun phrase(id: String, lang: Lang): String = name(id, lang)?.let(lang.dict.home.parts.phrase) ?: id.replace('-', ' ')

    /** As a sentence start: "Linkerknie" / "Left knee". */
    fun label(id: String, lang: Lang): String = lang.dict.home.parts.label(phrase(id, lang))
}

object RangeText {
    /** Where a value sits against its range in one neutral word; null when there is nothing to say. */
    fun word(range: FactorRange, lang: Lang): String? {
        val w = lang.dict.day.bands
        val safe = range.source == RangeSource.SAFE_RANGE
        return when (range.status) {
            RangeStatus.IN_RANGE -> if (safe) w.loadWithin else w.within
            RangeStatus.BELOW -> if (safe) w.loadBelow else w.lower
            RangeStatus.ABOVE -> if (safe) w.loadAbove else w.higher
            RangeStatus.WARMING_UP -> w.warming(range.nightsNeeded ?: 1)
            RangeStatus.NO_DATA, RangeStatus.UNKNOWN -> null
        }
    }

    private val SIGN_FACTOR = mapOf(
        EffectMetric.SLEEP_SCORE to FactorKey.SLEEP,
        EffectMetric.HRV to FactorKey.HRV,
        EffectMetric.RESTING_HR to FactorKey.RESTING_HR,
        EffectMetric.BODY_BATTERY_AT_WAKE to FactorKey.BODY_BATTERY,
    )

    /**
     * The one line under the call: out-of-range contributors first ("HRV lager dan normaal, slaap binnen je normaal"),
     * leaving out a metric the reasons already name; null = nothing worth a line (frontend/lib/range.ts rangeLine).
     */
    fun line(ranges: List<FactorRange>, reasons: List<CallReason>, lang: Lang): String? {
        val t = lang.dict.day
        val known = ranges.filter { it.key != FactorKey.UNKNOWN && it.status != RangeStatus.UNKNOWN }
        if (known.isEmpty()) return null
        val named = reasons.filter { it.code == CallReasonCode.SIGN_WORSE }.mapNotNull { r -> r.metric?.let { SIGN_FACTOR[it] } }.toSet()
        val usable = known.filter { it.status != RangeStatus.NO_DATA }
        val warming = usable.filter { it.status == RangeStatus.WARMING_UP }
        if (usable.isNotEmpty() && warming.size == usable.size) return t.bands.warmingLine(warming.maxOf { it.nightsNeeded ?: 1 })
        val judged = usable.filter { it.status != RangeStatus.WARMING_UP && it.key !in named }
        val out = judged.filter { it.status != RangeStatus.IN_RANGE }
        if (out.isEmpty()) return if (judged.size == usable.size && judged.size >= 3) t.bands.allWithin else null
        val ins = judged.filter { it.status == RangeStatus.IN_RANGE }
        val text = (out + ins).take(3).joinToString(", ") { "${t.rangeName[it.key]} ${word(it, lang)}" }
        return text.replaceFirstChar { it.uppercaseChar() }
    }
}

object TrendText {
    /** "Rusthartslag: stabiel (49,8 tegen 50,1)" or "...: nog te weinig gegevens (3 van 14 dagen)". */
    fun line(trend: Trend, lang: Lang, minDays: Int = 14): String? {
        val t = lang.dict.day.trends
        val label = t.label[trend.metric] ?: return null
        if (trend.status != DataStatus.OK) return "$label: ${t.notEnough(trend.recent.n, minDays)}"
        val direction = trend.direction?.let { t.direction[it] } ?: return null
        val value: (Double?) -> String = { v -> if (trend.metric == TrendMetric.SLEEP_DURATION) formatHoursMinutes(v) else formatNumber(v, lang, 1) }
        return "$label: $direction (${t.numbers(value(trend.recent.mean), value(trend.longTerm.mean))})"
    }
}

object InsightText {
    fun metricLabel(metric: EffectMetric, lang: Lang): String = lang.dict.insights.metrics[metric] ?: ""

    /** "6,2 ms", "5 min", "2,0 punten". */
    fun effectDelta(metric: EffectMetric, delta: Double?, lang: Lang): String {
        if (delta == null || !delta.isFinite()) return DASH
        val size = abs(delta)
        return when (metric) {
            EffectMetric.HRV -> "${formatNumber(size, lang, 1)} ms"
            EffectMetric.RESTING_HR -> "${formatNumber(size, lang, 1)} bpm"
            EffectMetric.SLEEP_DURATION -> formatZoneTime(size, lang)
            else -> lang.dict.insights.points(formatNumber(size, lang, 1))
        }
    }

    private fun isZero(metric: EffectMetric, delta: Double): Boolean =
        if (metric == EffectMetric.SLEEP_DURATION) kotlin.math.round(abs(delta)) == 0.0 else abs(delta) < 0.05

    fun directionWord(metric: EffectMetric, delta: Double, lang: Lang): String {
        val d = lang.dict.insights
        return when {
            isZero(metric, delta) -> d.same
            metric == EffectMetric.SLEEP_DURATION -> if (delta > 0) d.longer else d.shorter
            else -> if (delta > 0) d.higher else d.lower
        }
    }

    /** "HRV 6,2 ms hoger" / "slaapscore ongeveer gelijk". */
    fun metricChange(metric: EffectMetric, delta: Double, lang: Lang): String {
        val t = lang.dict.insights
        val word = directionWord(metric, delta, lang)
        return if (isZero(metric, delta)) t.changeSame(metricLabel(metric, lang), word) else t.change(metricLabel(metric, lang), effectDelta(metric, delta, lang), word)
    }

    /** The sentence under the finding of a CLEAR card on fixed days of the week; null for every other card (the flag only counts together with CLEAR). */
    fun fixedDaysNote(card: InsightCard, lang: Lang): String? = lang.dict.insights.fixedDays.takeIf { card.fixedDays && card.strength == InsightStrength.CLEAR }

    /** The group that holds a NOT_ENOUGH_DATA card back; null for one-group kinds. */
    private fun shortGroup(card: InsightCard): InsightGroupKey? = when (card.kind) {
        InsightKind.TYPE, InsightKind.UNKNOWN -> null
        InsightKind.BACK_TO_BACK -> InsightGroupKey.BACK_TO_BACK
        else -> card.groups.filter { it.key != InsightGroupKey.ALL }.minByOrNull { g -> g.effects.maxOfOrNull { it.sampleSize } ?: 0 }?.key
    }

    private fun typeInSentence(card: InsightCard, lang: Lang): String {
        val name = formatTypeKey(card.typeKey, lang)
        return if (lang == Lang.NL) name.lowercase() else name
    }

    /** The headline of a card in words (frontend/lib/insights.ts findingText); null for a kind the app does not know. */
    fun finding(card: InsightCard, min: Int, lang: Lang): String? {
        val t = lang.dict.insights
        val type = typeInSentence(card, lang)
        val h = card.headline
        if (card.status != DataStatus.OK || h == null) {
            val short = shortGroup(card)
            val subject = if (short == null) type else "$type, ${t.groups[short]}"
            return t.finding.notEnough(subject, card.sampleSize, min)
        }
        val f = t.finding
        // A card that is not clear claims nothing: no number and no direction in its sentence, for every kind (ADR 0008 amendment 2026-12-28 point 2).
        val clear = card.strength == InsightStrength.CLEAR
        val metric = metricLabel(h.metric, lang)
        return when (card.kind) {
            InsightKind.TYPE -> if (clear) f.typeClear(type, metricChange(h.metric, h.delta, lang)) else f.typeUnclear(type, metric)
            InsightKind.RECOVERY -> when {
                !clear || card.recoveredBy == RecoveredBy.MORNING_1 -> f.recovery1(type)
                card.recoveredBy == RecoveredBy.MORNING_2 -> f.recovery2(type, metric)
                else -> f.recovery3(type)
            }
            InsightKind.TIME_OF_DAY -> if (clear) f.timeOfDay(type, metricChange(h.metric, h.delta, lang)) else f.timeOfDayUnclear(type, metric)
            InsightKind.BACK_TO_BACK -> if (clear) f.backToBack(type, metricChange(h.metric, h.delta, lang)) else f.backToBackUnclear(type, metric)
            InsightKind.UNKNOWN -> null
        }
    }
}

object JournalText {
    fun itemName(item: JournalItem, lang: Lang): String? = lang.dict.journal.items[item]?.name

    private val SAME_DAY = setOf(EffectMetric.DAY_STRESS, EffectMetric.DAY_RECHARGE)

    /** As [InsightText.fixedDaysNote]: only a CLEAR card says it. */
    fun fixedDaysNote(card: JournalCard, lang: Lang): String? = lang.dict.insights.fixedDays.takeIf { card.fixedDays && card.strength == InsightStrength.CLEAR }

    /** A journal card with data as one sentence; null while waiting or for an unknown item. */
    fun finding(card: JournalCard, lang: Lang): String? {
        val h = card.headline ?: return null
        if (card.status != DataStatus.OK) return null
        val info = lang.dict.journal.items[card.item] ?: return null
        val j = lang.dict.insights.journal
        if (card.strength != InsightStrength.CLEAR) return j.noClear(info.name)
        val change = InsightText.metricChange(h.metric, h.delta, lang)
        if (h.metric in SAME_DAY) return j.sameDay(j.sameDayPhrase[card.item] ?: j.sameDayFallback(info.inline), change)
        return j.afterNext(info.inline, change)
    }
}
