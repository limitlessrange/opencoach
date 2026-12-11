package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.BodySeverity
import dev.garmincoach.mobile.api.CallLevel
import dev.garmincoach.mobile.api.CallReason
import dev.garmincoach.mobile.api.CallReasonCode
import dev.garmincoach.mobile.api.DataStatus
import dev.garmincoach.mobile.api.EffectMetric
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.FactorRange
import dev.garmincoach.mobile.api.Moment
import dev.garmincoach.mobile.api.MomentKind
import dev.garmincoach.mobile.api.RangeStatus
import dev.garmincoach.mobile.api.TodaysCall
import dev.garmincoach.mobile.format.formatHoursMinutes
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.format.formatTime
import dev.garmincoach.mobile.format.formatTypeKey
import dev.garmincoach.mobile.i18n.Lang
import kotlin.math.abs

// Today in design v2 form (system.md §7 CallPanel, ReadoutPanel; the `today` mock). Structured API fields in, words out.

/** A reason line: what leads it (a factor's mark, the body glyph, or nothing), the bold fact, the quieter rest. */
data class V2Reason(val factor: FactorKey?, val body: Boolean, val bold: String, val rest: String)

/** Where a value sits against its band, in the neutral v2 words, with an arrow direction (−1, 0, +1). */
data class BandPlace(val word: String, val direction: Int)

object TodayText {
    private val SIGN_FACTOR = mapOf(
        EffectMetric.SLEEP_SCORE to FactorKey.SLEEP,
        EffectMetric.SLEEP_DURATION to FactorKey.SLEEP,
        EffectMetric.HRV to FactorKey.HRV,
        EffectMetric.RESTING_HR to FactorKey.RESTING_HR,
        EffectMetric.BODY_BATTERY_AT_WAKE to FactorKey.BODY_BATTERY,
    )

    /** The step of the call on the 4-word scale (0 = Rustdag … 3 = Goed om te gaan); null without a call. */
    fun step(call: TodaysCall, lang: Lang): Int? {
        val level = call.level?.takeIf { call.status == DataStatus.OK && it != CallLevel.UNKNOWN } ?: return null
        return lang.dict.v2.wordScale.indexOf(level).takeIf { it >= 0 }
    }

    /**
     * Where [value] sits against [range]: outside the band by less than a quarter of its width is "iets"; a band that
     * is still warming up, or no value, gives no word (§10).
     */
    fun place(value: Double?, range: FactorRange?, lang: Lang): BandPlace? {
        val w = lang.dict.v2.bands
        if (value == null || range == null) return null
        val low = range.low ?: return null
        val high = range.high ?: return null
        if (range.status == RangeStatus.WARMING_UP || range.status == RangeStatus.UNKNOWN) return null
        val slack = (high - low) / 4
        return when {
            value < low -> if (low - value < slack) BandPlace(w.slightlyBelow, -1) else BandPlace(w.below, -1)
            value > high -> if (value - high < slack) BandPlace(w.slightlyAbove, 1) else BandPlace(w.above, 1)
            else -> BandPlace(w.within, 0)
        }
    }

    /** At most three reasons in v2 form; unknown codes are skipped (never shown raw). */
    fun reasons(call: TodaysCall, ranges: List<FactorRange>, today: String?, lang: Lang): List<V2Reason> =
        call.reasons.filter { it.code != CallReasonCode.UNKNOWN }.take(3).map { reason(it, call.level, ranges, today, lang) }

    fun reason(r: CallReason, level: CallLevel?, ranges: List<FactorRange>, today: String?, lang: Lang): V2Reason {
        val v2 = lang.dict.v2
        return when (r.code) {
            CallReasonCode.SIGN_WORSE -> {
                val factor = r.metric?.let { SIGN_FACTOR[it] }
                val range = ranges.firstOrNull { it.key == factor }
                val value = r.value
                val shown = when (r.metric) {
                    EffectMetric.SLEEP_DURATION -> formatHoursMinutes(value)
                    EffectMetric.HRV -> "${formatNumber(value, lang)} ms"
                    EffectMetric.RESTING_HR -> "${formatNumber(value, lang)} bpm"
                    else -> formatNumber(value, lang)
                }
                val name = when (r.metric) {
                    EffectMetric.HRV -> v2.readoutHrv
                    EffectMetric.RESTING_HR -> v2.readoutRhr
                    EffectMetric.BODY_BATTERY_AT_WAKE -> v2.readoutBb
                    else -> v2.readoutSleep
                }
                val place = place(if (r.metric == EffectMetric.SLEEP_DURATION) null else value, range, lang)
                if (place != null && range?.low != null && range.high != null) {
                    V2Reason(factor, false, "$name $shown", ", ${place.word} (${formatNumber(range.low, lang)}–${formatNumber(range.high, lang)})")
                } else {
                    V2Reason(factor, false, "", CallText.reason(r, level, today, lang))
                }
            }
            CallReasonCode.COMPLAINT -> {
                val c = lang.dict.day.call
                val sentence = CallText.reason(r, level, today, lang)
                val part = r.part?.let { BodyParts.label(it, lang) } ?: c.part
                val state = c.complaintState(
                    when (r.kind) { BodyKind.PAIN -> BodyKind.PAIN; BodyKind.STIFF -> BodyKind.STIFF; else -> BodyKind.SORE },
                    when (r.severity) { BodySeverity.BAD -> "BAD"; BodySeverity.MILD -> "MILD"; else -> "OTHER" },
                    r.since != today,
                )
                // "**Rechterkuit** is nog een beetje stijf (sinds do)": the web's words, the part as the bold fact.
                val since = sentence.substringAfterLast(" (", "").let { if (it.isEmpty()) "" else " ($it" }
                V2Reason(null, true, part, " $state$since")
            }
            CallReasonCode.HARD_YESTERDAY -> {
                val type = formatTypeKey(r.typeKey, lang)
                val full = CallText.reason(r, level, today, lang)
                val detail = full.substringAfter("(", "").let { if (it.isEmpty()) "" else " ($it" }
                V2Reason(FactorKey.LOAD, false, v2.hardBold(type), v2.hardRest + detail)
            }
            CallReasonCode.LOAD_HIGH -> V2Reason(FactorKey.LOAD, false, "", CallText.reason(r, level, today, lang))
            else -> V2Reason(null, false, "", CallText.reason(r, level, today, lang))
        }
    }

    /** "Erg ontspannen, 15:10–15:45 (+6 Body Battery). Je hartslag lag 7 bpm onder … Wat was het?" (ADR 0010 §5). */
    fun momentQuestion(m: Moment, lang: Lang): String {
        val v2 = lang.dict.v2
        val stressful = m.kind == MomentKind.STRESSFUL
        val name = if (stressful) v2.momentStressful else v2.momentRelaxed
        val time = if (stressful) formatTime(m.start) else "${formatTime(m.start)}–${formatTime(m.end)}"
        val n = m.bodyBatteryImpact
        val impact = "${if (n > 0) "+" else if (n < 0) "−" else ""}${formatNumber(abs(n), lang)} Body Battery"
        val hr = m.heartRate?.takeIf { !stressful && abs(it.delta) >= 3 }?.let {
            val size = abs(it.delta)
            v2.heartRateClause(formatNumber(size, lang, if (size % 1.0 == 0.0) 0 else 1), it.delta < 0)
        }
        return v2.momentQuestion(name, time, impact, hr)
    }
}
