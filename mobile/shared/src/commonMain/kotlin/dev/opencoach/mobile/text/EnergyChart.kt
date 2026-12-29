package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.CurveSource
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.api.EnergyItem
import dev.opencoach.mobile.api.EnergyMomentEffect
import dev.opencoach.mobile.api.ItemKind
import dev.opencoach.mobile.api.JournalItem
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyOwnCategory
import dev.opencoach.mobile.api.EnergyPoint
import dev.opencoach.mobile.api.EnergyQuestion
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.deviceUtcOffsetSeconds
import dev.opencoach.mobile.format.instantEpochSeconds
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The device's UTC offset at an epoch second; the tests pass a fixed one. */
typealias UtcOffset = (Long) -> Int

/** The device zone (the app assumes the backend's sync zone is the device's zone). */
val DeviceOffset: UtcOffset = { deviceUtcOffsetSeconds(it) }

/** One point of the line: minutes since local midnight of the chart's day, and the level 0-100. */
data class Pt(val x: Double, val level: Double)

/** Where a moment's marker goes (design 3.3; port of `markerSpots` of `frontend/lib/energy.ts`). */
data class MarkerSpot(
    /** The moment of the marker; with [more] > 1 the first of the folded ones. */
    val moment: EnergyMoment,
    /** More than 1: this one marker stands for that many moments ("+N") and opens the list. */
    val more: Int,
    /** Share of the plot's width, 0-100. */
    val left: Double,
    /** Share of the plot's height, 0-100 (the line's level there). Unused with [gap]. */
    val top: Double,
    /** In a data gap: the marker rests on the base line, no stem. */
    val gap: Boolean,
    /** 0 = on the line, 1 = one [EnergyChart.LANE_PX] away (up when it stays inside the plot, else down), with one stem to the line. */
    val lane: Int,
    /** Vertical offset from the line in px: 0, -LANE_PX (up) or +LANE_PX (down). */
    val dy: Double,
)

/** Where a question's dot stands: on the line (in a data gap: on the base line), one lane above it or one below it, with a stem. */
enum class DotPlace { LINE, UP, DOWN }

/** Where a question's dot goes (ADR 0034 section 20.14 "The chart"). */
data class DotSpot(val question: EnergyQuestion, val left: Double, val top: Double, val gap: Boolean, val place: DotPlace, val dy: Double) {
    override fun toString(): String = "DotSpot(redacted)" // [top] is the line's level at the question's time
}

/** One thing the chart draws on the line: a moment's marker or a question's dot. [epochSeconds] is the time it stands for. */
sealed interface ChartSpot {
    val epochSeconds: Long

    data class Marker(val spot: MarkerSpot) : ChartSpot {
        override val epochSeconds: Long get() = instantEpochSeconds(spot.moment.at) ?: 0L
        override fun toString(): String = "Marker(redacted)" // it holds a moment
    }

    data class Dot(val spot: DotSpot) : ChartSpot {
        override val epochSeconds: Long get() = instantEpochSeconds(spot.question.start) ?: 0L
        override fun toString(): String = "Dot(redacted)"
    }
}

/** An icon the day draws for a category: a fixed one or an own picture. */
sealed interface EnergyGlyph {
    data class Fixed(val category: EnergyCategory) : EnergyGlyph
    data class Picture(val icon: EnergyIcon) : EnergyGlyph
}

/**
 * Pure helpers of the Energie day (ADR 0034 sections 4-6 and 10, design docs/design/energy/proposal.md section 3): local times, the chart's
 * geometry and text alternative, the effect sentences. A port of `frontend/lib/energy.ts`; every word comes from `Lang.energy`.
 */
object EnergyChart {
    /** A gap of more than this between two points breaks the line (design 3.3). */
    const val GAP_MINUTES = 60

    /** Two markers closer than this (px) go into lanes: the 56 px hit area of a marker never covers another's. */
    const val MARKER_CLEAR_PX = 56.0

    /** How far a lane-1 marker sits from the line (px): one hit area. */
    const val LANE_PX = 56.0

    /** A marker's circle (px). */
    const val MARKER_PX = 36.0

    /** A question's dot (px); it keeps this size at large text, as markers keep [MARKER_PX]. */
    const val DOT_PX = 24.0

    /** The "now" dot keeps this far from a question's dot on the line (px). */
    const val NOW_CLEAR_PX = 28.0

    /** The centre of a dot keeps this far from every other centre as drawn, whatever its place (px): a tap on the dot has to reach the dot. */
    const val SPOT_CLEAR_PX = 40.0

    /** Fewer line points than this and there is no plot: the panel holds only the list (design 3.3). */
    const val MIN_PLOT_POINTS = 3

    /** The nine durations of the moment sheet (design 4.4): null = "Weet ik niet". */
    val DURATIONS: List<Int?> = listOf(null, 15, 30, 45, 60, 90, 120, 180, 240)

    private fun pad(n: Int) = n.toString().padStart(2, '0')

    /** The local epoch second of local midnight of [date] ("YYYY-MM-DD"); null for a malformed date. */
    fun midnight(date: String, offset: UtcOffset = DeviceOffset): Long? {
        val d = CalendarDate.parse(date) ?: return null
        val guess = d.epochDay * 86400
        return guess - offset(guess - offset(guess))
    }

    /** Minutes of an instant since local midnight of [date] (below 0 or above 1440 for another day). */
    fun minutesOfDay(iso: String, date: String, offset: UtcOffset = DeviceOffset): Double {
        val at = instantEpochSeconds(iso) ?: return 0.0
        val midnight = midnight(date, offset) ?: return 0.0
        return (at - midnight) / 60.0
    }

    /** The person's local "HH:mm" of an instant (24 hours). */
    fun hhmm(iso: String, offset: UtcOffset = DeviceOffset): String {
        val at = instantEpochSeconds(iso) ?: return ""
        val local = (at + offset(at)).mod(86400L)
        return "${pad((local / 3600).toInt())}:${pad(((local % 3600) / 60).toInt())}"
    }

    /** The instant of a local "HH:mm" on a local calendar date, as ISO-8601 UTC ("...Z"). Null when the time is empty or malformed. */
    fun composeAt(date: String, time: String, offset: UtcOffset = DeviceOffset): String? {
        val m = Regex("""^(\d{2}):(\d{2})$""").matchEntire(time) ?: return null
        val h = m.groupValues[1].toInt()
        val mi = m.groupValues[2].toInt()
        if (h > 23 || mi > 59) return null
        val midnight = midnight(date, offset) ?: return null
        val guess = midnight + h * 3600L + mi * 60L
        // the offset at the wanted instant (a DST change between midnight and the time moves it)
        val corrected = guess + offset(midnight) - offset(guess)
        return isoInstant(corrected)
    }

    /** What a person types for a time ("14:45", "9:05", "1445", "14.45") as "HH:mm"; null when it is none. */
    fun parseTime(text: String): String? {
        val t = text.trim()
        val m = Regex("""^(\d{1,2})[:.]?(\d{2})$""").matchEntire(t) ?: return null
        val h = m.groupValues[1].toInt()
        val mi = m.groupValues[2].toInt()
        if (h > 23 || mi > 59) return null
        return "${pad(h)}:${pad(mi)}"
    }

    /** "2026-12-07T13:05:00Z" of an epoch second. */
    fun isoInstant(epochSeconds: Long): String {
        val day = CalendarDate.fromEpochDay(epochSeconds.floorDiv(86400L))
        val s = epochSeconds.mod(86400L)
        return "$day" + "T${pad((s / 3600).toInt())}:${pad(((s % 3600) / 60).toInt())}:${pad((s % 60).toInt())}Z"
    }

    /** The 16:00 rule (ADR 0034 section 5.3): from 16:00 local an unanswered check sits under the number. */
    fun checkIsDue(hour: Int): Boolean = hour >= 16

    fun yesterdayOf(date: String): String = CalendarDate.parse(date)?.plusDays(-1L)?.toString() ?: date

    /** "rond 14:20". */
    fun aroundTime(lang: Lang, iso: String, offset: UtcOffset = DeviceOffset): String = lang.energy.fill("energy.at", "time" to hhmm(iso, offset))

    /** "35 min geleden" / "2 uur geleden" from the server's whole minutes. */
    fun ageText(lang: Lang, minutes: Int): String =
        if (minutes < 60) lang.energy.fill("energy.age.min", "n" to max(0, minutes).toString())
        else lang.energy.fill("energy.age.hour", "n" to (minutes / 60.0).roundToInt().toString())

    /** "30 min", "1 uur", "1 uur 30 min". */
    fun durationText(lang: Lang, minutes: Int): String = when {
        minutes < 60 -> lang.energy.fill("energy.dur.min", "n" to minutes.toString())
        minutes % 60 == 0 -> lang.energy.fill("energy.dur.hour", "n" to (minutes / 60).toString())
        else -> lang.energy.fill("energy.dur.hourMin", "h" to (minutes / 60).toString(), "m" to (minutes % 60).toString())
    }

    /** The name of a moment's category: the fixed word or the own name (an own id the day does not list shows no name). */
    fun categoryName(lang: Lang, m: EnergyMoment, own: List<EnergyOwnName>): String {
        val c = m.category
        if (c != null && c != EnergyCategory.UNKNOWN) return lang.energy["energy.cat.${c.name}"]
        return own.firstOrNull { it.id == m.ownCategory }?.name ?: ""
    }

    // ---- the chart ----

    /** The line's points as minutes of the day, in time order, only the ones inside 00:00-24:00. */
    fun linePoints(points: List<EnergyPoint>, date: String, offset: UtcOffset = DeviceOffset): List<Pt> =
        points.map { Pt(minutesOfDay(it.at, date, offset), it.level.toDouble()) }
            .filter { it.x in 0.0..1440.0 && it.level in 0.0..100.0 }
            .sortedBy { it.x }

    /**
     * The line as separate runs: a gap over [GAP_MINUTES] starts a new one, so a missing hour never reads as a decline (ADR 0034 D13). For a
     * `MIXED` curve the Garmin night part (the points before the first own sample, `curve.firstOwnAt`) is one connected stretch whatever its
     * spacing; the break rule applies from the first own sample on. [firstOwnX] is that instant as minutes of the day: null with [said] means
     * the line has no own point (all of it is the Garmin part); not [said] means the server did not say (an older one), so nothing over an
     * hour is connected.
     */
    fun lineRuns(pts: List<Pt>, source: CurveSource? = CurveSource.GARMIN, firstOwnX: Double? = null, said: Boolean = false): List<List<Pt>> {
        var free = -1 // points up to this index are connected whatever the gap
        if (source == CurveSource.MIXED && said) {
            val own = if (firstOwnX == null) -1 else pts.indexOfFirst { it.x >= firstOwnX }
            free = if (own < 0) pts.size - 1 else own
        }
        val runs = mutableListOf<MutableList<Pt>>()
        pts.forEachIndexed { i, p ->
            val last = runs.lastOrNull()
            if (last != null && (i <= free || p.x - last.last().x <= GAP_MINUTES)) last.add(p) else runs.add(mutableListOf(p))
        }
        return runs
    }

    /** The runs of a day's curve with its own `firstOwnAt` rule applied. */
    fun runsOf(day: EnergyDay, offset: UtcOffset = DeviceOffset): List<List<Pt>> {
        val pts = linePoints(day.curve.points, day.date, offset)
        val first = day.curve.firstOwnAt?.takeIf { day.curve.firstOwnSaid }?.let { minutesOfDay(it, day.date, offset) }
        return lineRuns(pts, day.curve.source, first, day.curve.firstOwnSaid)
    }

    /** Whether a day has enough line to draw (the same rule the panel uses). */
    fun hasPlot(day: EnergyDay, offset: UtcOffset = DeviceOffset): Boolean = linePoints(day.curve.points, day.date, offset).size >= MIN_PLOT_POINTS

    /**
     * The line's level at a minute of the day, or null in a data gap: interpolated inside a run, the nearest end within an hour outside the line,
     * null between two runs or further out (nobody measured a level there, so no marker claims one).
     */
    fun levelAt(runs: List<List<Pt>>, minute: Double): Double? {
        for (r in runs) {
            if (minute < r.first().x || minute > r.last().x) continue
            for (i in 1 until r.size) {
                if (minute <= r[i].x) return r[i - 1].level + ((r[i].level - r[i - 1].level) * (minute - r[i - 1].x)) / max(1.0, r[i].x - r[i - 1].x)
            }
            return r.last().level
        }
        if (runs.isEmpty()) return null
        val first = runs.first().first()
        val last = runs.last().last()
        if (minute < first.x && first.x - minute <= GAP_MINUTES) return first.level
        if (minute > last.x && minute - last.x <= GAP_MINUTES) return last.level
        return null
    }

    /**
     * Where each moment's marker goes: on the line at its time (in a data gap: on the base line). A marker within [MARKER_CLEAR_PX] of one in
     * lane 0 goes to lane 1: up while it stays inside the plot box, else down. There are two lanes at most: more moments in reach of the same
     * lane-1 marker fold into it, and it shows their count instead of a picture.
     */
    fun markerSpots(moments: List<EnergyMoment>, runs: List<List<Pt>>, date: String, plotWidthPx: Double, plotHeightPx: Double, offset: UtcOffset = DeviceOffset): List<MarkerSpot> {
        val items = mutableListOf<MarkerSpot>()
        placeMarkers(items, mutableListOf(), moments, runs, date, plotWidthPx, plotHeightPx, offset)
        return items
    }

    /**
     * Places [list] (by time) into [items], next to what stands there already: the shared rule of [markerSpots] and [chartSpots]. A marker with a
     * level nearer than [NOW_CLEAR_PX] to the "now" dot ([nowX], px, null on yesterday) is placed as if a marker already stood on the line there
     * (#355): beside the line, or folded into the lane-1 marker in reach. In a gap it rests on the base line as always.
     */
    private fun placeMarkers(items: MutableList<MarkerSpot>, px: MutableList<Double>, list: List<EnergyMoment>, runs: List<List<Pt>>, date: String, plotWidthPx: Double, plotHeightPx: Double, offset: UtcOffset, nowX: Double? = null) {
        val sorted = list.sortedBy { it.at }
        for (moment in sorted) {
            val minute = min(1440.0, max(0.0, minutesOfDay(moment.at, date, offset)))
            val x = (minute / 1440) * plotWidthPx
            val level = levelAt(runs, minute)
            val gap = level == null
            fun near(lane: Int) = items.indices.firstOrNull { items[it].lane == lane && abs(px[it] - x) < MARKER_CLEAR_PX } ?: -1
            val coversNow = !gap && nowX != null && abs(nowX - x) < NOW_CLEAR_PX
            if (near(0) < 0 && !coversNow) {
                items.add(MarkerSpot(moment, 1, (minute / 1440) * 100, if (level == null) 100.0 else 100 - level, gap, 0, 0.0))
                px.add(x)
                continue
            }
            val folded = near(1)
            if (folded >= 0) {
                items[folded] = items[folded].copy(more = items[folded].more + 1)
                continue
            }
            // the centre of the line's marker, from the plot's top; room above = its top edge stays inside the plot box
            val centre = if (level == null) plotHeightPx - MARKER_PX / 2 else ((100 - level) / 100) * plotHeightPx
            val up = centre - LANE_PX - MARKER_PX / 2 >= 0
            val down = centre + LANE_PX + MARKER_PX / 2 <= plotHeightPx
            val goUp = up || (!down && centre >= plotHeightPx - centre)
            items.add(MarkerSpot(moment, 1, (minute / 1440) * 100, if (level == null) 100.0 else 100 - level, gap, 1, if (goUp) -LANE_PX else LANE_PX))
            px.add(x)
        }
    }

    /**
     * Everything the chart draws on the line, in reading order (by time; a dot first when it shares the time of a marker). ADR 0034 section 20.14
     * "The chart": the markers of the moments go as always, the ones that answered a question (`asked`) after the others by the same rule, then the
     * dots: a dot takes the first free place, on the line, [LANE_PX] above it, [LANE_PX] below it (the dot of [DOT_PX] stays inside the plot), else it
     * has none. Free = [MARKER_CLEAR_PX] from every marker and dot in that place (up and down counted apart), and on the line also [NOW_CLEAR_PX] from
     * the "now" dot ([nowMinute], null on yesterday). A dot is never folded into a "+N" and never moves a marker. Port of `chartSpots` of `frontend/lib/energy.ts`.
     */
    fun chartSpots(
        moments: List<EnergyMoment>,
        questions: List<EnergyQuestion>,
        runs: List<List<Pt>>,
        date: String,
        plotWidthPx: Double,
        plotHeightPx: Double,
        nowMinute: Double? = null,
        offset: UtcOffset = DeviceOffset,
    ): List<ChartSpot> {
        val items = mutableListOf<MarkerSpot>()
        val px = mutableListOf<Double>()
        val nowX = nowMinute?.let { (it / 1440) * plotWidthPx }
        placeMarkers(items, px, moments.filter { !it.asked }, runs, date, plotWidthPx, plotHeightPx, offset, nowX)
        placeMarkers(items, px, moments.filter { it.asked }, runs, date, plotWidthPx, plotHeightPx, offset, nowX)
        val dots = mutableListOf<DotSpot>()
        val dotPx = mutableListOf<Double>()
        for (question in questions.sortedBy { it.start }) {
            val minute = min(1440.0, max(0.0, minutesOfDay(question.start, date, offset)))
            val x = (minute / 1440) * plotWidthPx
            val level = levelAt(runs, minute)
            val gap = level == null
            val centre = if (level == null) plotHeightPx - DOT_PX / 2 else ((100 - level) / 100) * plotHeightPx
            // the centres as drawn: a falling or rising line brings a marker (or a dot) at another place to the height of this one, and a tap on the dot must reach the dot
            fun covered(dy: Double) =
                items.indices.any { i ->
                    val s = items[i]
                    hypot(px[i] - x, (if (s.gap) plotHeightPx - MARKER_PX / 2 else (s.top / 100) * plotHeightPx + s.dy) - (centre + dy)) < SPOT_CLEAR_PX
                } || dots.indices.any { i ->
                    val d = dots[i]
                    hypot(dotPx[i] - x, (if (d.gap) plotHeightPx - DOT_PX / 2 else (d.top / 100) * plotHeightPx) + d.dy - (centre + dy)) < SPOT_CLEAR_PX
                }
            fun free(place: DotPlace) =
                !covered(when (place) { DotPlace.UP -> -LANE_PX; DotPlace.DOWN -> LANE_PX; DotPlace.LINE -> 0.0 }) &&
                items.indices.none { markerPlace(items[it]) == place && abs(px[it] - x) < MARKER_CLEAR_PX } &&
                    dots.indices.none { dots[it].place == place && abs(dotPx[it] - x) < MARKER_CLEAR_PX } &&
                    !(place == DotPlace.LINE && nowX != null && abs(nowX - x) < NOW_CLEAR_PX)
            fun room(place: DotPlace) = when (place) {
                DotPlace.LINE -> true
                DotPlace.UP -> centre - LANE_PX - DOT_PX / 2 >= 0
                DotPlace.DOWN -> centre + LANE_PX + DOT_PX / 2 <= plotHeightPx
            }
            val place = DotPlace.entries.firstOrNull { room(it) && free(it) } ?: continue
            dots.add(DotSpot(question, (minute / 1440) * 100, if (level == null) 100.0 else 100 - level, gap, place, when (place) { DotPlace.UP -> -LANE_PX; DotPlace.DOWN -> LANE_PX; DotPlace.LINE -> 0.0 }))
            dotPx.add(x)
        }
        val all: List<ChartSpot> = items.map { ChartSpot.Marker(it) } + dots.map { ChartSpot.Dot(it) }
        // reading order: by time (a dot first at the same time); the sort is stable
        return all.sortedWith(compareBy<ChartSpot> { it.epochSeconds }.thenBy { if (it is ChartSpot.Dot) 0 else 1 })
    }

    private fun markerPlace(s: MarkerSpot): DotPlace = if (s.lane == 0) DotPlace.LINE else if (s.dy < 0) DotPlace.UP else DotPlace.DOWN

    /** The chart's text alternative (design 3.3): start, wake, lowest, now, limit, moments, and the times of the questions. */
    fun chartAlt(lang: Lang, day: EnergyDay, yesterday: Boolean, momentNames: List<String>, offset: UtcOffset = DeviceOffset, questionTimes: List<String> = emptyList()): String {
        val w = lang.energy
        val parts = mutableListOf(w[if (yesterday) "energy.chart.alt.startYesterday" else "energy.chart.alt.start"])
        day.wake?.let { parts.add(w.fill("energy.chart.alt.wake", "level" to it.level.toString())) }
        day.lowest?.let { parts.add(w.fill("energy.chart.alt.lowest", "level" to it.level.toString(), "time" to hhmm(it.at, offset))) }
        val now = day.now
        if (now != null && !yesterday) parts.add(w.fill("energy.chart.alt.now", "level" to now.level.toString(), "time" to hhmm(now.at, offset)))
        parts.add(w.fill("energy.chart.alt.limit", "n" to day.threshold.toString()))
        if (momentNames.isNotEmpty()) parts.add(w.fill("energy.chart.alt.moments", "list" to momentNames.joinToString(", ")))
        if (questionTimes.isNotEmpty()) parts.add(w.fill("energy.chart.alt.questions", "list" to questionTimes.joinToString(", ")))
        return parts.joinToString(" ")
    }

    // ---- insights (ADR 0034 section 10; design section 9) ----

    /** The effect sentence of a moment and the strong second line (design 9.2): `usual` and `extra` are separate lines. */
    data class EffectLines(val moment: String, val extra: String?)

    fun effectLines(lang: Lang, fx: EnergyMomentEffect): EffectLines {
        val w = lang.energy
        val u = fx.usualDelta ?: return EffectLines(w.fill("energy.effect.moment.noUsual", "before" to fx.before.toString(), "after" to fx.after.toString()), null)
        val usual = w.fill(if (u < 0) "energy.effect.usual.lower" else if (u > 0) "energy.effect.usual.higher" else "energy.effect.usual.same", "n" to abs(u).toString())
        val x = fx.extra
        return EffectLines(
            w.fill("energy.effect.moment", "before" to fx.before.toString(), "after" to fx.after.toString(), "usual" to usual),
            // the level fell by -extra more than usual: a negative extra reads "zakte n meer"
            if (x == null) null else w.fill(if (x < 0) "energy.effect.extra.more" else if (x > 0) "energy.effect.extra.less" else "energy.effect.extra.same", "n" to abs(x).toString()),
        )
    }

    /** "Rond bezoek zakte je energie gemiddeld 7 meer ... (6 keer)". */
    fun momentEffectText(lang: Lang, item: String, extraMean: Int, n: Int): String {
        val key = if (extraMean < 0) "more" else if (extraMean > 0) "less" else "same"
        return lang.energy.fill("energy.effect.item.$key", "item" to item, "n" to abs(extraMean).toString(), "k" to n.toString())
    }

    /** The two forms of an item's name: [label] for a row ("Bezoek", the own name), [inline] inside a sentence ("bezoek"). */
    data class ItemNames(val label: String, val inline: String)

    fun itemNames(lang: Lang, item: EnergyItem): ItemNames {
        val w = lang.energy
        val code = item.code ?: ""
        return when (item.kind) {
            ItemKind.OWN -> ItemNames(item.name ?: "", item.name ?: "")
            ItemKind.CATEGORY -> ItemNames(if (w.has("energy.cat.$code")) w["energy.cat.$code"] else code, if (w.has("energy.item.$code")) w["energy.item.$code"] else code)
            ItemKind.GARMIN -> ItemNames(if (w.has("energy.item.label.$code")) w["energy.item.label.$code"] else code, if (w.has("energy.item.$code")) w["energy.item.$code"] else code)
            else -> {
                val j = JournalItem.entries.firstOrNull { it.name == code }?.let { lang.dict.journal.items[it] }
                ItemNames(j?.name ?: code, j?.inline ?: code)
            }
        }
    }

    /** The icon of an item (D17): the fixed category's own, a picture for NAP/REST/SPORT; own, journal and stress items draw none. */
    fun itemIcon(item: EnergyItem): EnergyGlyph? = when (item.kind) {
        ItemKind.CATEGORY -> EnergyCategory.entries.firstOrNull { it.name == item.code && it != EnergyCategory.UNKNOWN }?.let { EnergyGlyph.Fixed(it) }
        ItemKind.GARMIN -> when (item.code) {
            "GARMIN_NAP" -> EnergyGlyph.Fixed(EnergyCategory.NAP)
            "GARMIN_RELAX" -> EnergyGlyph.Fixed(EnergyCategory.REST)
            "WORKOUT" -> EnergyGlyph.Picture(EnergyIcon.SPORT)
            else -> null
        }
        else -> null
    }
}

/** A name an own category goes by in a day (the day's `ownCategories` or the categories read). */
data class EnergyOwnName(val id: Int, val name: String, val icon: EnergyIcon)

fun EnergyOwnCategory.named() = EnergyOwnName(id, name, icon)
