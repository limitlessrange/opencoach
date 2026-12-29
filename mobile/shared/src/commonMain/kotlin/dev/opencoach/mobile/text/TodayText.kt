package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.DataStatus
import dev.opencoach.mobile.api.FactorRange
import dev.opencoach.mobile.api.Moment
import dev.opencoach.mobile.api.MomentKind
import dev.opencoach.mobile.api.RangeStatus
import dev.opencoach.mobile.api.TodaysCall
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.format.formatTime
import dev.opencoach.mobile.i18n.Lang
import kotlin.math.abs

// Today in design v2 form (system.md §7 CallPanel, ReadoutPanel; the `today` mock). Structured API fields in, words out.

/** Where a value sits against its band, in the neutral v2 words, with an arrow direction (−1, 0, +1). */
data class BandPlace(val word: String, val direction: Int)

object TodayText {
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
