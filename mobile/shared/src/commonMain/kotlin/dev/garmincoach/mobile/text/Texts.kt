package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.BodyAnswer
import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.BodySeverity
import dev.garmincoach.mobile.api.CallLevel
import dev.garmincoach.mobile.api.CallReason
import dev.garmincoach.mobile.api.CallReasonCode
import dev.garmincoach.mobile.api.DataStatus
import dev.garmincoach.mobile.api.EffectMetric
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.FactorRange
import dev.garmincoach.mobile.api.InsightCard
import dev.garmincoach.mobile.api.InsightGroupKey
import dev.garmincoach.mobile.api.InsightKind
import dev.garmincoach.mobile.api.InsightStrength
import dev.garmincoach.mobile.api.JournalCard
import dev.garmincoach.mobile.api.JournalItem
import dev.garmincoach.mobile.api.RangeSource
import dev.garmincoach.mobile.api.RangeStatus
import dev.garmincoach.mobile.api.ReadinessBand
import dev.garmincoach.mobile.api.ReasonEffect
import dev.garmincoach.mobile.api.RecoveredBy
import dev.garmincoach.mobile.api.TodaysCall
import dev.garmincoach.mobile.api.Trend
import dev.garmincoach.mobile.api.TrendMetric
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.DASH
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.format.formatHoursMinutes
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.format.formatTypeKey
import dev.garmincoach.mobile.format.formatWeekdayShort
import dev.garmincoach.mobile.format.formatZoneTime
import dev.garmincoach.mobile.i18n.Lang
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

object CallText {
    private val KNOWN = setOf(
        CallReasonCode.SIGN_WORSE, CallReasonCode.COMPLAINT, CallReasonCode.LOAD_HIGH, CallReasonCode.ENERGY_LOW,
        CallReasonCode.HARD_YESTERDAY, CallReasonCode.READINESS, CallReasonCode.ALL_IN_LINE, CallReasonCode.REST_PAID_OFF,
        CallReasonCode.WEEK_CAREFUL, CallReasonCode.WEEK_FITTER,
    )

    private fun knownLevel(call: TodaysCall): CallLevel? =
        call.level?.takeIf { call.status == DataStatus.OK && it != CallLevel.UNKNOWN }

    /** The call as one line, or the "not enough data" line. */
    fun line(call: TodaysCall, lang: Lang): String {
        val c = lang.dict.day.call
        return knownLevel(call)?.let { c.line.levels[it] } ?: c.line.insufficient
    }

    /** A few words: "Rustige dag". */
    fun short(call: TodaysCall, lang: Lang): String {
        val c = lang.dict.day.call
        return knownLevel(call)?.let { c.short[it] } ?: c.shortNone
    }

    /** The reasons the app has copy for, as sentences; a code the API added later is skipped, never shown raw. */
    fun reasons(call: TodaysCall, today: String?, lang: Lang): List<String> =
        call.reasons.filter { it.code in KNOWN }.map { reason(it, call.level, today, lang) }

    fun reason(r: CallReason, level: CallLevel?, today: String?, lang: Lang): String {
        val c = lang.dict.day.call
        return when (r.code) {
            CallReasonCode.SIGN_WORSE -> sign(r, lang)
            CallReasonCode.COMPLAINT -> complaint(r, today, lang)
            CallReasonCode.LOAD_HIGH -> c.loadHigh + (r.ratio?.let { c.loadHighRest(formatNumber(it, lang, 2), formatNumber(1.3, lang, 1)) } ?: "")
            CallReasonCode.ENERGY_LOW -> c.energyLow + (r.energy?.let { c.energyLowRest(formatNumber(it, lang)) } ?: "")
            CallReasonCode.HARD_YESTERDAY -> {
                val what = r.typeKey?.let { formatTypeKey(it, lang).lowercase() } ?: c.session
                val parts = buildList {
                    r.aerobicTrainingEffect?.takeIf { it >= 4.0 }?.let { add(c.aerobic(formatNumber(it, lang, 1))) }
                    r.anaerobicTrainingEffect?.takeIf { it >= 3.0 }?.let { add(c.anaerobic(formatNumber(it, lang, 1))) }
                }
                c.hardLead(what) + if (parts.isEmpty()) "" else " (${parts.joinToString(", ")})"
            }
            CallReasonCode.READINESS -> {
                val band = r.band?.takeIf { it != ReadinessBand.UNKNOWN }
                val lead = c.readiness(band?.let { c.bandWord[it] }, r.score?.let { formatNumber(it, lang) })
                val easing = r.effect == ReasonEffect.SUPPORTS && band == ReadinessBand.READY && (level == CallLevel.EASY || level == CallLevel.NORMAL)
                lead + if (easing) c.readinessEasing else ""
            }
            CallReasonCode.ALL_IN_LINE -> c.allInLine
            CallReasonCode.REST_PAID_OFF -> c.restPaidOff + (r.score?.let { c.restPaidOffRest(formatNumber(it, lang)) } ?: "")
            CallReasonCode.WEEK_CAREFUL, CallReasonCode.WEEK_FITTER -> WeekText.reasonLine(r, lang) ?: ""
            CallReasonCode.UNKNOWN -> ""
        }
    }

    private fun sign(r: CallReason, lang: Lang): String {
        val c = lang.dict.day.call
        val value = r.value
        val usual = r.usual
        val delta = r.delta
        val known = value != null && usual != null && delta != null
        fun size(unit: String) = delta?.let { "${formatNumber(abs(it), lang)}$unit" }
        val below = (delta ?: 0.0) < 0
        val against = if (known) c.against(formatNumber(value, lang), formatNumber(usual, lang)) else ""
        return when (r.metric) {
            EffectMetric.SLEEP_DURATION ->
                c.sleepDuration(delta?.let { formatZoneTime(abs(it), lang) }, below) +
                    if (known) c.sleepAgainst(formatHoursMinutes(value), formatHoursMinutes(usual)) else ""
            EffectMetric.HRV -> c.hrv(size(" ms"), below) + against
            EffectMetric.RESTING_HR -> c.restingHr(size(" bpm"), below) + against
            EffectMetric.SLEEP_SCORE -> c.sleepScore(size(""), below) + against
            EffectMetric.BODY_BATTERY_AT_WAKE -> c.bodyBatteryAtWake(size(""), below) + against
            else -> c.recoverySign
        }
    }

    private fun complaint(r: CallReason, today: String?, lang: Lang): String {
        val c = lang.dict.day.call
        val part = r.part?.let { BodyParts.phrase(it, lang) } ?: c.part
        val severity = when (r.severity) { BodySeverity.BAD -> "BAD"; BodySeverity.MILD -> "MILD"; else -> "OTHER" }
        val isToday = r.since != null && today != null && r.since == today
        val kind = when (r.kind) { BodyKind.PAIN -> BodyKind.PAIN; BodyKind.STIFF -> BodyKind.STIFF; else -> BodyKind.SORE }
        val state = c.complaintState(kind, severity, !isToday)
        val since = r.since?.let { " (${c.since(if (isToday) c.sinceToday else sinceText(it, today, lang))})" } ?: ""
        return c.complaintLead(part, state, r.trend == BodyAnswer.WORSE) + since
    }

    /** A weekday within the last week, a date after that. */
    private fun sinceText(since: String, today: String?, lang: Lang): String {
        val s = CalendarDate.parse(since)
        val t = CalendarDate.parse(today)
        return if (s != null && t != null && t.epochDay - s.epochDay > 6) formatDayShort(since, lang) else formatWeekdayShort(since, lang)
    }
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
    private const val NO_EFFECT_SD = 0.2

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

    /** Clear, small or no effect (OK cards only); null while still waiting for data. */
    fun effectWord(status: DataStatus, strength: InsightStrength?, effectSd: Double?, lang: Lang): String? {
        val t = lang.dict.insights
        if (status != DataStatus.OK || effectSd == null) return null
        if (strength == InsightStrength.CLEAR) return t.effectClear
        return if (abs(effectSd) < NO_EFFECT_SD) t.effectNone else t.effectSmall
    }

    fun effectWord(card: InsightCard, lang: Lang): String? = effectWord(card.status, card.strength, card.headline?.effectSd, lang)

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
        return when (card.kind) {
            InsightKind.TYPE -> if (card.strength == InsightStrength.CLEAR) f.typeClear(type, metricChange(h.metric, h.delta, lang)) else f.typeUnclear(type, metricLabel(h.metric, lang))
            InsightKind.RECOVERY -> when (card.recoveredBy) {
                RecoveredBy.MORNING_1 -> f.recovery1(type)
                RecoveredBy.MORNING_2 -> f.recovery2(type, metricLabel(h.metric, lang))
                else -> f.recovery3(type)
            }
            InsightKind.TIME_OF_DAY -> f.timeOfDay(type, metricChange(h.metric, h.delta, lang))
            InsightKind.BACK_TO_BACK -> f.backToBack(type, metricChange(h.metric, h.delta, lang))
            InsightKind.UNKNOWN -> null
        }
    }
}

object JournalText {
    fun itemName(item: JournalItem, lang: Lang): String? = lang.dict.journal.items[item]?.name

    private val SAME_DAY = setOf(EffectMetric.DAY_STRESS, EffectMetric.DAY_RECHARGE)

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
