package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.formatDayMonth
import dev.opencoach.mobile.format.formatDayShort
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.composition
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/** One drawn value: a calendar day (days since 1970-01-01) and its value in the chart's unit. */
data class ChartDot(val day: Long, val value: Double)

/** One piece of the running average between two neighbouring values; [dashed] when more than [CompositionChart.GAP_DAYS] lie between them (E3). */
data class ChartSegment(val from: ChartDot, val to: ChartDot, val dashed: Boolean)

enum class CompositionKind { FAT, MUSCLE, WATER }

/**
 * One small chart of ADR 0038 (on ADR 0037 section 4), all in dp of the drawing: [dots] are the series values (null water skipped), [average] the
 * running average at the same days (E1), [segments] its pieces with the gap rule (E3), [now] its last point (the r-5 mark), [start] the level of its
 * first point (the solid start line), [lo]..[hi] the y-domain over the values only, [dayFrom]..[dayTo] the x-domain of the weight points, [change]
 * the header's right part (E6) and [changeSpoken] the same with the long date (E9).
 */
data class CompChart(
    val kind: CompositionKind,
    val title: String,
    val dots: List<ChartDot>,
    val average: List<ChartDot>,
    val segments: List<ChartSegment>,
    val start: Double,
    val now: ChartDot,
    val lo: Double,
    val hi: Double,
    val dayFrom: Long,
    val dayTo: Long,
    val change: String,
    val changeSpoken: String,
) {
    fun x(day: Long, width: Double): Double = CompositionChart.INSET_X + (day - dayFrom).toDouble() / (dayTo - dayFrom) * (width - 2 * CompositionChart.INSET_X)

    fun y(value: Double, height: Double): Double = CompositionChart.INSET_Y + (hi - value) / (hi - lo) * (height - 2 * CompositionChart.INSET_Y)

    /** The dots drawn at [width]: only where neighbours are at least 6 apart (the `WeightMini` thinning); the first is always drawn. */
    fun thinned(width: Double): List<ChartDot> {
        var lastX = -Double.MAX_VALUE
        return dots.filter { d ->
            val px = x(d.day, width)
            (px - lastX >= CompositionChart.DOT_GAP).also { if (it) lastX = px }
        }
    }
}

/** The once-only parts under the last chart (E7, E8): the dates of the shared x-axis and the legend words; [gap] is null when no chart draws a dashed segment. */
data class ChartKey(val dateFrom: String, val dateTo: String, val line: String, val dot: String, val gap: String?)

/** ADR 0038 geometry, running average and words, a pure function of the response; the drawing only paints these numbers. */
object CompositionChart {
    const val WIDTH = 320.0
    /** On a wide window (#182.3): the width of the web's mini and charts, so all four are as wide and start at one edge. */
    const val WIDTH_WIDE = 360.0
    const val HEIGHT = 48.0
    const val INSET_X = 6.0
    const val INSET_Y = 6.0 // D11
    const val DOT_GAP = 6.0
    const val MIN_SPAN = 2.0 // C11: kg for Vet and Spieren, %-points for Vocht
    const val TAU_DAYS = 7.0 // E1
    const val GAP_DAYS = 14L // E3: strictly more is dashed
    private const val PAD_SHARE = 0.12
    private const val PAD_MIN = 0.2 // the app's WeightMini pad
    private val NBSP: Char = Char(0xA0)
    private val MINUS: Char = Char(0x2212)

    /** The charts to draw in order Vet, Spieren, Vocht; a series with fewer than 2 values is left out, no composition = none. */
    fun charts(r: WeightResponse, lang: Lang): List<CompChart> {
        val c = r.composition ?: return emptyList()
        val days = c.points.map { CalendarDate.parse(it.date)?.epochDay ?: return emptyList() }
        val fat = c.points.indices.map { ChartDot(days[it], c.points[it].fatKg) }
        val muscle = c.points.indices.map { ChartDot(days[it], c.points[it].muscleKg) }
        val water = c.points.indices.mapNotNull { i -> c.points[i].waterPct?.let { ChartDot(days[i], it) } }
        val weightDays = r.points.mapNotNull { CalendarDate.parse(it.date)?.epochDay }
        // C10: the weight points' first to last date, the weight mini's domain; the composition dates only when there are no weight points.
        val xDays = weightDays.ifEmpty { days }
        val from = xDays.min()
        val to = xDays.max().coerceAtLeast(from + 1)

        val fatDomain = if (fat.size >= 2) domain(fat) else null
        val muscleDomain = if (muscle.size >= 2) domain(muscle) else null
        // D10: Vet and Spieren share one kg-per-height scale, each centred on its own values.
        val kgSpan = listOfNotNull(fatDomain?.span, muscleDomain?.span, MIN_SPAN).max()
        val t = lang.composition
        fun build(kind: CompositionKind, key: String, dots: List<ChartDot>, d: Domain?, span: Double?, pct: Boolean): CompChart? {
            if (d == null || span == null) return null
            val average = runningAverage(dots)
            val change = changeText(average.first().day, average.first().value, average.last().value, pct, lang)
            return CompChart(
                kind, t[key], dots, average, segments(dots, average), average.first().value, average.last(), d.centre - span / 2, d.centre + span / 2, from, to,
                change.visible, change.spoken,
            )
        }
        val waterDomain = if (water.size >= 2) domain(water) else null
        return listOfNotNull(
            build(CompositionKind.FAT, "composition.chart.fat", fat, fatDomain, kgSpan, pct = false),
            build(CompositionKind.MUSCLE, "composition.chart.muscle", muscle, muscleDomain, kgSpan, pct = false),
            build(CompositionKind.WATER, "composition.chart.water", water, waterDomain, waterDomain?.span?.let { max(it, MIN_SPAN) }, pct = true),
        )
    }

    /** E1: `t_0 = v_0`, `t_i = t_(i-1) + (1 - e^(-days/7)) x (v_i - t_(i-1))` over whole calendar days, one point per value. */
    fun runningAverage(dots: List<ChartDot>): List<ChartDot> {
        if (dots.isEmpty()) return emptyList()
        val out = ArrayList<ChartDot>(dots.size)
        out.add(dots.first())
        for (i in 1 until dots.size) {
            val prev = out[i - 1].value
            val k = 1.0 - exp(-(dots[i].day - dots[i - 1].day).toDouble() / TAU_DAYS)
            out.add(ChartDot(dots[i].day, prev + k * (dots[i].value - prev)))
        }
        return out
    }

    /** E3: one segment per neighbouring pair of the [average]; dashed when the values' days are more than [GAP_DAYS] apart. */
    fun segments(dots: List<ChartDot>, average: List<ChartDot>): List<ChartSegment> =
        (1 until average.size).map { ChartSegment(average[it - 1], average[it], dots[it].day - dots[it - 1].day > GAP_DAYS) }

    internal data class Change(val visible: String, val spoken: String)

    /**
     * E6: `c = end - start` rounded half up to one decimal; 0.0 either sign = same; the visible text has the short day (day and month joined by a
     * no-break space, ADR 0038 section 4) and the spoken one the plain long day (E9).
     */
    internal fun changeText(startDay: Long, start: Double, end: Double, pct: Boolean, lang: Lang): Change {
        val t = lang.composition
        val first = CalendarDate.fromEpochDay(startDay).toString()
        val c = end - start
        val amount = formatNumber(abs(c), lang, 1)
        fun text(date: String): String =
            if (amount == formatNumber(0.0, lang, 1)) t.fill("composition.chart.same", "date" to date)
            else {
                val sign = if (c < 0) MINUS.toString() else "+"
                if (pct) t.fill("composition.chart.changePct", "sign" to sign, "pct" to amount, "date" to date)
                else t.fill("composition.chart.changeKg", "sign" to sign, "kg" to amount, "date" to date).replace(Regex("""(\d) kg"""), "$1${NBSP}kg")
            }
        return Change(text(formatDayShort(first, lang).replace(' ', NBSP)),text(formatDayMonth(first, lang)))
    }

    /** E7, E8: the dates and the legend words under the last chart; null without charts. The gap item only when a chart draws a dashed segment (F3). */
    fun key(charts: List<CompChart>, lang: Lang): ChartKey? {
        val first = charts.firstOrNull() ?: return null
        val t = lang.composition
        return ChartKey(
            formatDayShort(CalendarDate.fromEpochDay(first.dayFrom).toString(), lang),
            formatDayShort(CalendarDate.fromEpochDay(first.dayTo).toString(), lang),
            t["composition.chart.legendLine"],
            t["composition.chart.legendDot"],
            if (charts.any { ch -> ch.segments.any { it.dashed } }) t["composition.chart.legendGap"] else null,
        )
    }

    private data class Domain(val centre: Double, val span: Double)

    /** min..max of the drawn values, padded by max(12 % of the span, 0.2); the span is that padded span (C11: the line never widens it). */
    private fun domain(dots: List<ChartDot>): Domain {
        val values = dots.map { it.value }
        val lo = values.min()
        val hi = values.max()
        val pad = max((hi - lo) * PAD_SHARE, PAD_MIN)
        return Domain((lo + hi) / 2, hi - lo + 2 * pad)
    }
}
