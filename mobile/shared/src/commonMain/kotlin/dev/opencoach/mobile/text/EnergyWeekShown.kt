package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.BatteryPart
import dev.opencoach.mobile.api.CurveSource
import dev.opencoach.mobile.api.DayMeasured
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyOwnRef
import dev.opencoach.mobile.api.EnergyWeek
import dev.opencoach.mobile.api.LookbackDay
import dev.opencoach.mobile.api.WeekKey
import dev.opencoach.mobile.api.WeekMoment
import dev.opencoach.mobile.api.WeekSeries
import dev.opencoach.mobile.api.WeekState
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.formatDayMonth
import dev.opencoach.mobile.format.formatDayShort
import dev.opencoach.mobile.format.formatWeekdayLong
import dev.opencoach.mobile.format.instantEpochSeconds
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.i18n.energy
import kotlin.math.max
import kotlin.math.min

/**
 * What "Terugkijken" decides to show (ADR 0034 section 23, design docs/design/ux/2026-12-28-energy-week.md): the place of a point on the time
 * axis, the line over seven days, which sentence hangs on what (design 7), the twelve weeks and the pushing apart of numbers. Pure, so a test
 * proves each rule; the Composables only draw the answer. The client keeps no arithmetic of the server's (no mean, no lowest).
 */
object EnergyWeekShown {
    /** The line of a day and the first of the next are one line when their two points are at most this far apart (minutes). */
    const val JOIN_MINUTES = 60

    /** A series with this many days or more gets its picture. */
    const val PICTURE_DAYS = 5

    /** The space between two numbers that stand beside each other. */
    const val NUMBER_GAP = 4.0

    /** The number stands this far under its dot. */
    const val NUMBER_OFFSET = 8.0

    // ---- the time axis (23.2) ----

    /**
     * The place of an instant in its own day, 0 to 1: `(at - start) / (end - start)`, both served per day, so a day of 23 or 25 hours and a phone in another
     * time zone are right without counting. An instant outside the day stays on its edge: no point of the day is dropped. Null for an unreadable instant.
     */
    fun place(at: String, start: String, end: String): Double? {
        val a = instantEpochSeconds(at) ?: return null
        val s = instantEpochSeconds(start) ?: return null
        val e = instantEpochSeconds(end) ?: return null
        if (e <= s) return 0.0
        return ((a - s).toDouble() / (e - s)).coerceIn(0.0, 1.0)
    }

    /** A point of the week: [x] in days from the start of the first day (0 to 7). */
    data class WeekPoint(val x: Double, val level: Int)

    /**
     * The line of the seven days as runs. Per day the rules of the day chart (over 60 minutes breaks it, the Garmin part of a mixed line is one stretch up to
     * `firstOwnAt`); then the last run of a day and the first of the next are one line when their two points are at most [JOIN_MINUTES] apart. A day of
     * 25 hours keeps its 25 hours: the minutes are real ones, the place is the axis.
     */
    fun runs(days: List<LookbackDay>): List<List<WeekPoint>> {
        val out = mutableListOf<MutableList<WeekPoint>>()
        var lastSec = Long.MIN_VALUE
        days.forEachIndexed { k, d ->
            val pts = d.curve.points.mapNotNull { p ->
                val s = instantEpochSeconds(p.at) ?: return@mapNotNull null
                val x = place(p.at, d.start, d.end) ?: return@mapNotNull null
                if (p.level !in 0..100) null else Triple(s, k + x, p.level)
            }.sortedBy { it.first }
            val firstOwn = d.curve.firstOwnAt?.takeIf { d.curve.firstOwnSaid && d.curve.source == CurveSource.MIXED }?.let { instantEpochSeconds(it) }
            // the Garmin part of a mixed line (before the first own sample) is one stretch whatever its spacing; none said = the whole line is that part
            val free = if (d.curve.source == CurveSource.MIXED && d.curve.firstOwnSaid) {
                if (d.curve.firstOwnAt == null) pts.size - 1 else pts.indexOfFirst { it.first >= (firstOwn ?: Long.MAX_VALUE) }.let { if (it < 0) pts.size - 1 else it }
            } else -1
            pts.forEachIndexed { i, (sec, x, level) ->
                val joins = out.isNotEmpty() && ((i in 1..free) || sec - lastSec <= JOIN_MINUTES * 60L)
                val point = WeekPoint(x, level)
                if (joins) out.last().add(point) else out.add(mutableListOf(point))
                lastSec = sec
            }
        }
        return out
    }

    /** The lowest point of a day: its place on the week's axis, in days. */
    data class Dot(val day: Int, val x: Double, val level: Int, val time: String)

    /** One dot a day, at its lowest point, only where the server served a lowest (a `PART` day has none). */
    fun dots(days: List<LookbackDay>, offset: UtcOffset = DeviceOffset): List<Dot> = days.mapIndexedNotNull { k, d ->
        val low = lowestOf(d) ?: return@mapIndexedNotNull null
        val x = place(low.at, d.start, d.end) ?: return@mapIndexedNotNull null
        Dot(k, k + x, low.level, EnergyChart.hhmm(low.at, offset))
    }

    // ---- the numbers under the dots (design 6b) ----

    /** The number's size: the ordinary text size, at most 8.2% of the width of the chart, and in the app at most [cap]. */
    fun numberSize(base: Double, chartWidth: Double, cap: Double = 24.0): Double = min(base, min(0.082 * chartWidth, cap))

    /** The number's top, under its dot (level 0 at the base line, 100 at the top). Under the base line there is always room: see [belowBase]. */
    fun numberTop(level: Int, chartHeight: Double): Double = (100 - level) / 100.0 * chartHeight + NUMBER_OFFSET

    /** The room kept under the base line for a number of [size]: 1.35 times its size, so that the page does not jump on a step. */
    fun belowBase(size: Double): Double = 1.35 * size

    /** A number's box in the plot: left edge, width, top and bottom (px). */
    data class NumBox(val l: Double, val w: Double, val t: Double, val b: Double)

    /** The plate behind a number is this much wider than the digits on both sides, and reaches this much lower (design 6b: a dash beside "34" reads as a minus). */
    const val PLATE_SIDE = 6.0
    const val PLATE_BELOW = 5.0

    /**
     * The plate of a number placed as [b] (after [pushApart], which measured the digits alone): [PLATE_SIDE] wider on both sides, [PLATE_BELOW] lower, never
     * outside the plot's width; above the base line it ends 1 before it, unless the digits themselves go over it.
     */
    fun plate(b: NumBox, chartHeight: Double, plotWidth: Double): NumBox {
        val bottom = if (b.b > chartHeight) b.b + PLATE_BELOW else min(b.b + PLATE_BELOW, chartHeight - 1.0)
        val l = max(0.0, b.l - PLATE_SIDE)
        val r = min(plotWidth, b.l + b.w + PLATE_SIDE)
        return NumBox(l, max(0.0, r - l), b.t, max(b.t, bottom))
    }

    /**
     * The weight of the place of the n-th score of a day (0, 1, 2), by position and not by which score it is: the first place is wider, so that "Lichaam 100"
     * fits at 360, and a name stands at the same x on every day whether or not another score was given.
     */
    fun placeWeight(position: Int): Float = if (position == 0) 1.15f else 1f

    /**
     * Sideways shifts for numbers in the order of their days: none leaves the plot (at an edge it moves inward), two that stand at the same height and would
     * touch move apart until [gap] are between them. Numbers at another height never touch and stay where they are. Port of `pushApart` of the web.
     */
    fun pushApart(boxes: List<NumBox>, plotWidth: Double, gap: Double = NUMBER_GAP): List<Double> {
        val dx = DoubleArray(boxes.size) { i -> max(-boxes[i].l, min(0.0, plotWidth - boxes[i].l - boxes[i].w)) }
        fun clampTo(i: Int) {
            val n = boxes[i]
            dx[i] = max(-n.l, min(plotWidth - n.l - n.w, dx[i]))
        }
        for (pass in 0 until 60) {
            var moved = false
            for (i in 1 until boxes.size) {
                val p = boxes[i - 1]
                val n = boxes[i]
                if (n.t >= p.b || p.t >= n.b) continue
                val over = p.l + dx[i - 1] + p.w + gap - (n.l + dx[i])
                if (over <= 0) continue
                val roomRight = max(0.0, plotWidth - (n.l + dx[i] + n.w))
                val roomLeft = max(0.0, p.l + dx[i - 1])
                var right = min(roomRight, over / 2)
                val left = min(roomLeft, over - right)
                right = min(roomRight, over - left)
                dx[i] += right
                dx[i - 1] -= left
                clampTo(i)
                clampTo(i - 1)
                moved = true
            }
            if (!moved) break
        }
        return dx.toList()
    }

    /**
     * The "0" of the scale is left out when a number would touch it: a number whose bottom goes over the base line and whose left edge is within [labelRight]
     * of the left of the plot. [boxes] are the numbers as placed (after [pushApart]).
     */
    fun zeroShown(boxes: List<NumBox>, chartHeight: Double, labelRight: Double): Boolean =
        boxes.none { it.b > chartHeight && it.l < labelRight }

    // ---- measures the drawing takes from the type (design 6b, 6e; values of the designer's list) ----

    /** The size of the scale's "100" and "0" in the small pictures: the ordinary small size, at most 7% of the panel's inner width. */
    fun pictureLabelSize(small: Double, panelInner: Double): Double = min(small, 0.07 * panelInner)

    /** The room above a small picture's plot for the "100" that is centred on its top line. */
    fun pictureTop(label: Double): Double = 0.55 * label + 4.0

    /** The room above the seven-day plot on a phone: the "100" above the top line, at least 20. */
    fun chartTop(label: Double): Double = max(20.0, 1.1 * label + 4.0)

    /** The size of the dates under a picture: [label], or smaller so that the widest date of all four fits its block; one size for all of them. */
    fun dateSize(label: Double, widest: Double, block: Double): Double = if (widest <= block || widest <= 0.0) label else label * block / widest

    /** The three scores of a day stand beside each other when the widest ("Lichaam 100") plus 8 fits its place, else under each other. */
    fun scoresBeside(widest: Double, place: Double): Boolean = widest + 8.0 <= place

    /**
     * A name that is wider than its place breaks with a drawn hyphen, never anywhere ("Boodschapp / en"): [fits] says whether a text fits the place. A word that
     * fits stays whole; else it breaks at its curated points ([SoftHyphens.points]) and, with none, at the widest prefix that fits, with at least 3 letters on
     * each side. Lines are joined with a line feed; the spoken name is the name itself.
     */
    fun breakName(name: String, fits: (String) -> Boolean): String = name.split(' ').joinToString(" ") { word ->
        if (word.length < 7 || fits(word)) return@joinToString word
        val points = SoftHyphens.points(word).ifEmpty { (3..word.length - 3).toList() }
        val lines = mutableListOf<String>()
        var rest = word
        var offset = 0
        while (rest.isNotEmpty() && !fits(rest)) {
            val cut = points.map { it - offset }.filter { it in 3..rest.length - 3 }.lastOrNull { fits(rest.substring(0, it) + "-") }
                ?: points.map { it - offset }.firstOrNull { it in 3..rest.length - 3 } ?: break
            lines.add(rest.substring(0, cut) + "-")
            rest = rest.substring(cut)
            offset += cut
        }
        lines.add(rest)
        lines.joinToString("\n")
    }

    // ---- which sentence hangs on what (design 7) ----

    /** [OTHER] is a `measured` of a newer server: what is served (line, lowest) is drawn and nothing is said of the day (not "niet gemeten", not "deels gemeten"). */
    enum class Kind { FULL, PART, NONE, OTHER }

    /** As the web: a `FULL` day with no lowest is read as `PART`; a `PART` day's lowest is not drawn (see [lowestOf]). */
    fun kind(d: LookbackDay): Kind = when (d.measured) {
        DayMeasured.FULL -> if (d.lowest == null) Kind.PART else Kind.FULL
        DayMeasured.PART -> Kind.PART
        DayMeasured.NONE -> Kind.NONE
        DayMeasured.UNKNOWN -> Kind.OTHER
    }

    /** The lowest a day draws and says: only a day that is measured in full (or of a kind this client does not know) has one. */
    fun lowestOf(d: LookbackDay) = d.lowest?.takeIf { kind(d).let { k -> k == Kind.FULL || k == Kind.OTHER } }

    /** The day counts as measured: a day of a kind this client does not know only with a point or a lowest (as the web's `weekFacts`). */
    fun worn(d: LookbackDay): Boolean = when (kind(d)) {
        Kind.NONE -> false
        Kind.OTHER -> d.lowest != null || d.curve.points.isNotEmpty()
        else -> true
    }

    fun hasScores(d: LookbackDay): Boolean = d.scores?.let { it.body != null || it.feeling != null || it.mind != null } == true

    fun hasOwn(d: LookbackDay): Boolean = d.moments.any { momentValid(it) } || hasScores(d) || d.overLimit != null

    /** A moment the page can name: a known fixed category or an own one. */
    fun momentValid(m: WeekMoment): Boolean = (m.category != null && m.category != EnergyCategory.UNKNOWN) || m.ownCategory != null

    /** The icon of a moment: the fixed category's own, or the own category's picture (STAR for one the page does not list). */
    fun glyphOf(m: WeekMoment, own: List<EnergyOwnRef>): EnergyGlyph =
        m.category?.takeIf { it != EnergyCategory.UNKNOWN }?.let { EnergyGlyph.Fixed(it) } ?: EnergyGlyph.Picture(own.firstOrNull { it.id == m.ownCategory }?.icon ?: EnergyIcon.STAR)

    /** One thing done: the time, its icon, the name and how long (null: "weet ik niet"). */
    data class MomentLine(val time: String, val glyph: EnergyGlyph, val name: String, val duration: String?) {
        /** "10:30 Boodschappen 45 min". */
        val spoken: String get() = listOfNotNull(time, name.ifEmpty { null }, duration).joinToString(" ")
    }

    data class ScoreLine(val part: BatteryPart, val name: String, val value: Int) {
        val spoken: String get() = "$name $value"
    }

    /** What the person filled in on a day: moments, the scores that exist, and "over je grens" (null = no answer). */
    data class OwnDay(val moments: List<MomentLine>, val scores: List<ScoreLine>, val over: Boolean?, val overText: String?) {
        /** Everything the day draws, said as one: "10:30 Boodschappen 45 min. Lichaam 42. Over je grens: nee." */
        val spoken: String get() = (moments.map { it.spoken } + scores.map { it.spoken } + listOfNotNull(overText)).joinToString(". ") + "."
    }

    data class DayView(
        val index: Int,
        val date: String,
        val kind: Kind,
        /** "wo" under the chart. */
        val weekday: String,
        /** "Woensdag" with a capital. */
        val weekdayLong: String,
        val dayNumber: Int,
        val lowestLevel: Int?,
        /** The time of the lowest, as the device says it. Only where there is a lowest. */
        val lowestTime: String?,
        /** The sentence a screen reader hears for the day's column: null when the page says nothing of the day (all seven days unmeasured). */
        val sentence: String?,
        val own: OwnDay?,
    )

    data class Seven(
        val days: List<DayView>,
        /** The chart with its heading ("7 dagen" / "Van je horloge") and key: a day is FULL or PART. */
        val chart: Boolean,
        /** `key` and `explain.lowest`. */
        val key: Boolean,
        /** `limit` with the threshold. */
        val limit: String?,
        /** "Niet gemeten: vrijdag." for 1 to 3 unmeasured days; the wide form says it in the column. */
        val noneList: String?,
        val partList: String?,
        /** "Zelf ingevuld" is there. */
        val own: Boolean,
        /** "Van deze 7 dagen is er niets om te laten zien." */
        val nothing: String?,
        /** The lines of "Wat is dit?" in order; empty when there is nothing to show (then there is no "Wat is dit?"). */
        val explain: List<String>,
        /** Under a day in the wide form: "niet gemeten" for 1 to 3 days that are NONE (not all seven); from four on the empty columns say it. */
        val noneInColumn: Boolean,
        val noneWord: String,
        val partWord: String,
    )

    private val NB = Char(0xA0)

    /** Never broken over two lines (design 7), in the drawn text only: "’s ochtends". The spoken text keeps its plain spaces. */
    fun glueKey(t: String): String = t.replace(Regex("(’s) (\\S+)"), "$1$NB$2")

    /** "energie: 25". */
    fun glueLimit(t: String): String = t.replace(Regex("(\\S+:) (\\d+)\\s*$"), "$1$NB$2")

    /** "punt 31," and "rond 17:30.". */
    fun glueDay(t: String): String = t.replace(Regex("(\\p{L}+) (\\d+),"), "$1$NB$2,").replace(Regex("(\\p{L}+) (\\d{1,2}:\\d{2}\\.)"), "$1$NB$2")

    /** "Woensdag". */
    fun capital(s: String): String = s.replaceFirstChar { it.uppercase() }

    fun seven(lang: Lang, week: EnergyWeek, offset: UtcOffset = DeviceOffset): Seven {
        val w = lang.energy
        val days = week.days
        val noneCount = days.count { kind(it) == Kind.NONE }
        val worn = days.any { worn(it) }
        val lowest = days.any { lowestOf(it) != null }
        val part = days.any { kind(it) == Kind.PART }
        val own = days.any { hasOwn(it) }
        val scores = days.any { hasScores(it) }
        val over = days.any { it.overLimit != null }
        val nothing = !worn && !own
        val noneListed = noneCount in 1..3 && noneCount < days.size
        val allNone = noneCount == days.size
        fun long(d: LookbackDay) = capital(formatWeekdayLong(d.date, lang))
        val views = days.mapIndexed { i, d ->
            val k = kind(d)
            val low = lowestOf(d)
            val time = low?.let { EnergyChart.hhmm(it.at, offset) }
            val sentence = when {
                low != null && time != null -> w.fill("energy.week.day.full", "day" to long(d), "n" to low.level.toString(), "time" to time)
                k == Kind.PART -> w.fill("energy.week.day.part", "day" to long(d))
                // a kind this client does not know, with no lowest: nothing is said of the day but its name (as the web)
                k == Kind.OTHER -> long(d)
                allNone -> null
                else -> w.fill("energy.week.day.none", "day" to long(d))
            }
            DayView(i, d.date, k, formatWeekdayShortOf(d.date, lang), long(d), CalendarDate.parse(d.date)?.day ?: 0, low?.level, time, sentence, ownDay(lang, d, week.ownCategories, offset))
        }
        fun names(pick: (DayView) -> Boolean) = joinedNames(lang, views.filter(pick).map { v -> formatWeekdayLong(v.date, lang) })
        return Seven(
            days = views,
            chart = worn,
            key = lowest,
            limit = if (worn) w.fill("energy.week.limit", "n" to week.threshold.toString()) else null,
            noneList = if (noneListed) w.fill("energy.week.none.list", "days" to names { it.kind == Kind.NONE }) else null,
            partList = if (part) w.fill("energy.week.part.list", "days" to names { it.kind == Kind.PART }) else null,
            own = own,
            nothing = if (nothing) w["energy.week.nothing"] else null,
            explain = if (nothing) emptyList() else listOfNotNull(
                w["energy.week.explain.energy"].takeIf { worn },
                w["energy.week.explain.lowest"].takeIf { lowest },
                w["energy.week.explain.part"].takeIf { part },
                w["energy.week.explain.limit"].takeIf { worn },
                w["energy.week.explain.scores"].takeIf { scores },
                w["energy.week.explain.over"].takeIf { over },
            ),
            noneInColumn = noneListed,
            noneWord = w["energy.week.none"],
            partWord = w["energy.week.part"],
        )
    }

    private fun formatWeekdayShortOf(date: String, lang: Lang): String = dev.opencoach.mobile.format.formatWeekdayShort(date, lang)

    private fun joinedNames(lang: Lang, names: List<String>): String = dev.opencoach.mobile.text.FunctionsText.joinList(names, lang)

    private fun ownDay(lang: Lang, d: LookbackDay, own: List<EnergyOwnRef>, offset: UtcOffset): OwnDay? {
        if (!hasOwn(d)) return null
        val w = lang.energy
        val b = lang.batteries
        val moments = d.moments.filter { momentValid(it) }.sortedBy { it.at }.map { m ->
            val name = EnergyChart.categoryName(lang, EnergyMoment("", m.category, m.ownCategory, m.at, m.minutes), own.map { EnergyOwnName(it.id, it.name, it.icon) })
            MomentLine(EnergyChart.hhmm(m.at, offset), glyphOf(m, own), name, m.minutes?.let { EnergyChart.durationText(lang, it) })
        }
        val s = d.scores
        val scores = listOf(BatteryPart.BODY, BatteryPart.FEELING, BatteryPart.MIND).mapNotNull { p ->
            val v = s?.of(p) ?: return@mapNotNull null
            ScoreLine(p, b["battery.name.${p.name}"], v)
        }
        val over = d.overLimit
        return OwnDay(moments, scores, over, over?.let { w[if (it) "energy.check.answer.overYes" else "energy.check.answer.overNo"] })
    }

    // ---- the period (23.5) ----

    /** "2 t/m 8 december": the month once when both days have the same one. */
    fun period(lang: Lang, from: String, to: String): String {
        val a = CalendarDate.parse(from)
        val b = CalendarDate.parse(to)
        val same = a != null && b != null && a.year == b.year && a.month == b.month
        return lang.energy.fill("energy.week.period", "from" to (a?.takeIf { same }?.day?.toString() ?: formatDayMonth(from, lang)), "to" to formatDayMonth(to, lang))
    }

    /** What a screen reader says when a step lands: the new period. */
    fun periodOf(lang: Lang, week: EnergyWeek): String = period(lang, week.from ?: "", week.to ?: "")

    // ---- the form by width and text size (design 6b to 6e) ----

    /** The height of 0 to 100: 220, and 240 at an accessibility size or on a wide page. */
    fun chartHeight(wide: Boolean, accessibilitySize: Boolean): Double = if (wide || accessibilitySize) 240.0 else 220.0

    /** The table under the chart (and the pictures two by two) from 640 pt, never at an accessibility size. */
    fun wideForm(widthDp: Double, accessibilitySize: Boolean): Boolean = widthDp >= 640.0 && !accessibilitySize

    /** Sentences under the weekdays instead of times: at an accessibility size, or when "00:00" plus 4 is wider than a column. */
    fun sentencesInstead(accessibilitySize: Boolean, columnDp: Double, timeDp: Double): Boolean = accessibilitySize || timeDp + 4.0 > columnDp

    /** The small pictures: four beside each other from 960, two by two from 640, else under each other (an accessibility size: always under each other). */
    fun pictureColumns(widthDp: Double, accessibilitySize: Boolean): Int = when {
        accessibilitySize -> 1
        widthDp >= 960.0 -> 4
        widthDp >= 640.0 -> 2
        else -> 1
    }

    // ---- the twelve weeks (design 3 and 8) ----

    val OWN_KEYS = listOf(WeekKey.BODY, WeekKey.FEELING, WeekKey.MIND)

    /** One small picture: its name, the days with a value, the means of its blocks and the sentence a screen reader hears. */
    data class Picture(val series: WeekSeries, val name: String, val alt: String, val spoken: String)

    data class Twelve(
        /** The part "12 weken" is there at all: a series has a day. */
        val any: Boolean,
        val answers: List<Picture>,
        val measured: Picture?,
        /** `how`: a series has 5 days or more. */
        val how: Boolean,
        /** `how.mean`: a drawn picture has an average. */
        val mean: Boolean,
        /** `small`: one of the three answers has two or three averages. */
        val small: Boolean,
        /** `few`: "Te weinig dagen om te laten zien: Lichaam." for the series with 1 to 4 days. */
        val few: String?,
        val blocks: List<String>,
        val from: String,
        val to: String,
        val period: String,
    )

    fun name(lang: Lang, key: WeekKey): String = when (key) {
        WeekKey.LOWEST -> lang.energy["energy.measured.label.LOWEST"]
        WeekKey.UNKNOWN -> ""
        else -> lang.batteries["battery.name.${key.name}"]
    }

    /** "Gemiddelde van 4 weken. Vanaf 23 september: 66. Vanaf 21 oktober: te weinig dagen. Vanaf 18 november: 43." */
    fun alt(lang: Lang, series: WeekSeries, blocks: List<String>): String {
        val w = lang.energy
        val list = blocks.mapIndexed { i, b ->
            val avg = series.averages.getOrNull(i)
            if (avg == null) w.fill("energy.week.alt.none", "from" to formatDayMonth(b, lang)) else w.fill("energy.week.alt.part", "from" to formatDayMonth(b, lang), "n" to avg.toString())
        }.joinToString(" ")
        return w.fill("energy.week.alt", "list" to list)
    }

    fun twelve(lang: Lang, week: EnergyWeek): Twelve? {
        val weeks = week.weeks ?: return null
        val known = weeks.series.filter { it.key != WeekKey.UNKNOWN }
        if (known.none { it.days.isNotEmpty() }) return null
        val drawn = known.filter { it.days.size >= PICTURE_DAYS }
        fun pic(s: WeekSeries): Picture {
            val n = name(lang, s.key)
            val a = alt(lang, s, weeks.blocks)
            return Picture(s, n, a, "$n. $a")
        }
        val answers = drawn.filter { it.key in OWN_KEYS }.map(::pic)
        val few = known.filter { it.days.size in 1 until PICTURE_DAYS }.map { if (it.key == WeekKey.LOWEST) lang.energy["energy.measured.name.LOWEST"] else name(lang, it.key) }
        return Twelve(
            any = true,
            answers = answers,
            measured = drawn.firstOrNull { it.key == WeekKey.LOWEST }?.let(::pic),
            how = drawn.isNotEmpty(),
            mean = drawn.any { s -> s.averages.any { it != null } },
            small = drawn.any { it.key in OWN_KEYS && it.averages.count { a -> a != null } >= 2 },
            few = if (few.isEmpty()) null else lang.energy.fill("energy.week.few", "names" to joinedNames(lang, few)),
            blocks = weeks.blocks,
            from = weeks.from,
            to = weeks.to,
            period = period(lang, weeks.from, weeks.to),
        )
    }

    /** The date under a block, short: "23 sep". */
    fun blockDate(lang: Lang, date: String): String = formatDayShort(date, lang)

    /** The index (0 to 83) of a day in the twelve weeks, null outside them. */
    fun dayIndex(from: String, date: String): Int? {
        val a = CalendarDate.parse(from) ?: return null
        val b = CalendarDate.parse(date) ?: return null
        val i = (b.epochDay - a.epochDay).toInt()
        return if (i in 0 until TWELVE_DAYS) i else null
    }

    const val TWELVE_DAYS = 84

    // ---- the page as a whole (design 8) ----

    /** What the page is, before its parts: the first state that matches. */
    enum class Phase { CONSENT_MISSING, INVALID, PAGE }

    fun phase(week: EnergyWeek): Phase = when (week.state) {
        WeekState.CONSENT_MISSING -> Phase.CONSENT_MISSING
        // seven days, each with a start and an end that can be read (ADR 0034 section 23.5): else the error
        WeekState.OK -> if (week.days.size == 7 && week.from != null && week.to != null &&
            week.days.all { instantEpochSeconds(it.start) != null && instantEpochSeconds(it.end) != null }
        ) Phase.PAGE else Phase.INVALID
        WeekState.UNKNOWN -> Phase.INVALID
    }

    /** The steps row is there when `earlier` or `later` is. */
    fun stepsShown(week: EnergyWeek): Boolean = week.earlier != null || week.later != null
}
