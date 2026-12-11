package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.CurveSource
import dev.garmincoach.mobile.api.EnergyCategory
import dev.garmincoach.mobile.api.EnergyDay
import dev.garmincoach.mobile.api.EnergyIcon
import dev.garmincoach.mobile.api.EnergyItem
import dev.garmincoach.mobile.api.EnergyMomentEffect
import dev.garmincoach.mobile.api.ItemKind
import dev.garmincoach.mobile.api.JournalItem
import dev.garmincoach.mobile.api.EnergyMoment
import dev.garmincoach.mobile.api.EnergyOwnCategory
import dev.garmincoach.mobile.api.EnergyPoint
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.deviceUtcOffsetSeconds
import dev.garmincoach.mobile.format.instantEpochSeconds
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.energy
import kotlin.math.abs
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
        val sorted = moments.sortedBy { it.at }
        val items = mutableListOf<MarkerSpot>()
        val px = mutableListOf<Double>()
        for (moment in sorted) {
            val minute = min(1440.0, max(0.0, minutesOfDay(moment.at, date, offset)))
            val x = (minute / 1440) * plotWidthPx
            val level = levelAt(runs, minute)
            val gap = level == null
            fun near(lane: Int) = items.indices.firstOrNull { items[it].lane == lane && abs(px[it] - x) < MARKER_CLEAR_PX } ?: -1
            if (near(0) < 0) {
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
        return items
    }

    /** The chart's text alternative (design 3.3): start, wake, lowest, now, limit, moments. */
    fun chartAlt(lang: Lang, day: EnergyDay, yesterday: Boolean, momentNames: List<String>, offset: UtcOffset = DeviceOffset): String {
        val w = lang.energy
        val parts = mutableListOf(w[if (yesterday) "energy.chart.alt.startYesterday" else "energy.chart.alt.start"])
        day.wake?.let { parts.add(w.fill("energy.chart.alt.wake", "level" to it.level.toString())) }
        day.lowest?.let { parts.add(w.fill("energy.chart.alt.lowest", "level" to it.level.toString(), "time" to hhmm(it.at, offset))) }
        val now = day.now
        if (now != null && !yesterday) parts.add(w.fill("energy.chart.alt.now", "level" to now.level.toString(), "time" to hhmm(now.at, offset)))
        parts.add(w.fill("energy.chart.alt.limit", "n" to day.threshold.toString()))
        if (momentNames.isNotEmpty()) parts.add(w.fill("energy.chart.alt.moments", "list" to momentNames.joinToString(", ")))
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
