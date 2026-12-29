package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.BatteryScores
import dev.opencoach.mobile.api.CurveSource
import dev.opencoach.mobile.api.DayMeasured
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyCurve
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.api.EnergyLowest
import dev.opencoach.mobile.api.EnergyOwnRef
import dev.opencoach.mobile.api.EnergyPoint
import dev.opencoach.mobile.api.EnergyWeek
import dev.opencoach.mobile.api.LookbackDay
import dev.opencoach.mobile.api.WeekKey
import dev.opencoach.mobile.api.WeekMoment
import dev.opencoach.mobile.api.WeekSeries
import dev.opencoach.mobile.api.WeekState
import dev.opencoach.mobile.api.WeekValue
import dev.opencoach.mobile.api.WeekWeeks
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.text.EnergyGlyph
import dev.opencoach.mobile.text.EnergyWeekShown
import dev.opencoach.mobile.text.EnergyWeekShown.Kind
import dev.opencoach.mobile.text.EnergyWeekShown.NumBox
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0034 section 23 and design `2026-12-28-energy-week.md` in the app: the time axis, the runs, what hangs on what, the twelve weeks and the pushing apart of numbers. */
class EnergyWeekShownTest {
    private val amsterdam: (Long) -> Int = { 3600 }
    private val nl = Lang.NL
    private fun week(json: String) = ApiJson.decodeFromString<EnergyWeek>(json)

    private fun iso(epochSeconds: Long) = EnergyChart.isoInstant(epochSeconds)
    private fun midnightUtc(date: String): Long = (CalendarDate.parse(date) ?: error(date)).epochDay * 86400

    /** A day from `date` 00:00 UTC (the zone does not matter to the axis), of [hours] hours, with points at the given minutes since its start. */
    private fun day(
        date: String,
        measured: DayMeasured = DayMeasured.FULL,
        hours: Int = 24,
        minutes: List<Pair<Int, Int>> = emptyList(),
        lowest: Pair<Int, Int>? = null,
        moments: List<WeekMoment> = emptyList(),
        scores: BatteryScores? = null,
        over: Boolean? = null,
        source: CurveSource? = CurveSource.GARMIN,
        firstOwnAt: String? = null,
    ): LookbackDay {
        val s = midnightUtc(date)
        return LookbackDay(
            date, iso(s), iso(s + hours * 3600L), measured,
            lowest?.let { EnergyLowest(it.second, iso(s + it.first * 60L)) },
            EnergyCurve(if (minutes.isEmpty()) null else source, minutes.map { EnergyPoint(iso(s + it.first * 60L), it.second) }, firstOwnAt),
            moments, scores, over,
        )
    }

    private fun dates(from: String = "2026-12-09") = (0..6).map { (CalendarDate.parse(from) ?: error(from)).plusDays(it.toLong()).toString() }

    private fun seven(vararg days: LookbackDay): EnergyWeek = EnergyWeek(WeekState.OK, days.first().date, days.last().date, null, null, 25, days.toList(), emptyList(), null)

    private fun none(date: String) = day(date, DayMeasured.NONE)
    private fun full(date: String, vararg more: Pair<Int, Int>) = day(date, minutes = listOf(0 to 50, 600 to 31) + more, lowest = 600 to 31)

    // ---- the time axis ----

    @Test
    fun `a point stands at its place in its own day by start and end`() {
        val d = day("2026-12-09", hours = 24)
        assertEquals(0.0, EnergyWeekShown.place(d.start, d.start, d.end))
        assertEquals(0.5, EnergyWeekShown.place(iso(midnightUtc("2026-12-09") + 12 * 3600L), d.start, d.end))
        assertEquals(1.0, EnergyWeekShown.place(d.end, d.start, d.end))
    }

    @Test
    fun `an instant outside its day stays on the edge and is not dropped`() {
        val d = day("2026-12-09")
        assertEquals(0.0, EnergyWeekShown.place(iso(midnightUtc("2026-12-09") - 600), d.start, d.end))
        assertEquals(1.0, EnergyWeekShown.place(iso(midnightUtc("2026-12-09") + 86400L + 600), d.start, d.end))
        assertNull(EnergyWeekShown.place("soon", d.start, d.end))
    }

    @Test
    fun `the last point of a day of 25 hours stands inside its own column`() {
        // a day of 25 hours: 24:30 after its start is past 24 hours but inside the day
        val d = day("2026-10-25", hours = 25, minutes = (0..1470 step 30).map { it to 40 })
        val runs = EnergyWeekShown.runs(listOf(d))
        val last = runs.single().last()
        assertTrue(last.x < 1.0, "inside column 0: ${last.x}")
        assertEquals(1470.0 / 1500.0, last.x, 1e-9)
        // a counting client would have placed it at 1470 / 1440 = 1.02, in the next column
        assertTrue(1470.0 / 1440.0 > 1.0)
    }

    @Test
    fun `the last point of a day of 23 hours stands inside its own column`() {
        val d = day("2026-03-29", hours = 23, minutes = (0..1370 step 30).map { it to 40 } + (1370 to 35))
        val last = EnergyWeekShown.runs(listOf(d)).single().last()
        assertEquals(1370.0 / 1380.0, last.x, 1e-9)
        assertTrue(last.x < 1.0)
    }

    @Test
    fun `no point of a day of 25 hours is dropped`() {
        val pts = (0..49).map { it * 30 to 50 }
        val d = day("2026-10-25", hours = 25, minutes = pts.filter { it.first < 1500 })
        assertEquals(50, EnergyWeekShown.runs(listOf(d)).sumOf { it.size })
    }

    @Test
    fun `the day of 25 hours of the contract fixture keeps every point inside its column and breaks its line at the gap of 90 minutes`() {
        val w = week(Fixtures.adr34EnergyWeekClock)
        assertEquals("2026-10-25", w.days[0].date)
        val first = EnergyWeekShown.runs(listOf(w.days[0]))
        assertEquals(w.days[0].curve.points.size, first.sumOf { it.size }, "no point dropped")
        // 23:30 to 01:00 is 90 minutes: the served gap breaks the line and nothing works around it
        assertEquals(listOf(4, 44), first.map { it.size })
        // every point of the day of 25 hours stands inside column 0, the last one at 24,5 of 25 hours
        assertTrue(first.flatten().all { it.x < 1.0 })
        assertEquals(24.5 / 25.0, first.last().last().x, 1e-9)
        // and the whole week keeps every point
        assertEquals(w.days.sumOf { it.curve.points.size }, EnergyWeekShown.runs(w.days).sumOf { it.size })
    }

    // ---- the line over seven days ----

    @Test
    fun `the line goes on over midnight when the two points are at most 60 minutes apart`() {
        val a = day("2026-12-09", minutes = listOf(1380 to 40, 1430 to 41))
        val b = day("2026-12-10", minutes = listOf(30 to 42, 90 to 44))
        val runs = EnergyWeekShown.runs(listOf(a, b))
        assertEquals(1, runs.size)
        assertEquals(4, runs.single().size)
    }

    @Test
    fun `the line breaks at midnight when the two points are more than 60 minutes apart`() {
        val a = day("2026-12-09", minutes = listOf(1380 to 40))
        val b = day("2026-12-10", minutes = listOf(30 to 42, 90 to 44))
        // 1380 to 1470 = 90 minutes
        assertEquals(2, EnergyWeekShown.runs(listOf(a, b)).size)
        // exactly 60 joins
        val c = day("2026-12-09", minutes = listOf(1410 to 40))
        assertEquals(1, EnergyWeekShown.runs(listOf(c, b)).size)
    }

    @Test
    fun `a gap of more than an hour inside a day breaks the line`() {
        val d = day("2026-12-09", minutes = listOf(0 to 40, 60 to 41, 121 to 42))
        assertEquals(listOf(2, 1), EnergyWeekShown.runs(listOf(d)).map { it.size })
    }

    @Test
    fun `the Garmin part of a mixed line is one stretch whatever its spacing`() {
        val s = midnightUtc("2026-12-09")
        val d = day("2026-12-09", minutes = listOf(0 to 40, 300 to 45, 600 to 50, 900 to 52), source = CurveSource.MIXED, firstOwnAt = iso(s + 600 * 60L))
        // the three first points are the Garmin part; the own sample at 600 is the first own one, 300 minutes after: still joined (index <= free)
        val runs = EnergyWeekShown.runs(listOf(d))
        assertEquals(listOf(3, 1), runs.map { it.size })
        // an older server that does not say it connects nothing over an hour
        val old = d.copy(curve = EnergyCurve(CurveSource.MIXED, d.curve.points))
        assertEquals(4, EnergyWeekShown.runs(listOf(old)).size)
    }

    @Test
    fun `a run of one point is a run of its own`() {
        val d = day("2026-12-09", minutes = listOf(0 to 40, 500 to 41))
        assertEquals(listOf(1, 1), EnergyWeekShown.runs(listOf(d)).map { it.size })
    }

    @Test
    fun `a level outside 0 to 100 and a point nobody can read are left out of the line`() {
        val d = day("2026-12-09", minutes = listOf(0 to 40, 30 to 140, 60 to 41))
        assertEquals(2, EnergyWeekShown.runs(listOf(d)).sumOf { it.size })
        val bad = d.copy(curve = EnergyCurve(CurveSource.GARMIN, listOf(EnergyPoint("later", 40)), null))
        assertTrue(EnergyWeekShown.runs(listOf(bad)).isEmpty())
    }

    @Test
    fun `a day without a point has no line and the others keep theirs`() {
        val runs = EnergyWeekShown.runs(listOf(day("2026-12-09", DayMeasured.NONE), day("2026-12-10", minutes = listOf(0 to 50, 30 to 40))))
        assertEquals(2, runs.single().size)
        assertTrue(runs.single().all { it.x >= 1.0 })
    }

    @Test
    fun `one dot a day at its lowest only where the server served a lowest`() {
        val days = listOf(full("2026-12-09"), day("2026-12-10", DayMeasured.PART, minutes = listOf(0 to 40, 60 to 38)), none("2026-12-11"))
        val dots = EnergyWeekShown.dots(days, amsterdam)
        assertEquals(1, dots.size)
        assertEquals(0, dots.single().day)
        assertEquals(31, dots.single().level)
        assertEquals("11:00", dots.single().time, "the time as the device says it: 600 minutes after 00:00 UTC in winter time")
        assertEquals(600.0 / 1440.0, dots.single().x, 1e-9)
    }

    @Test
    fun `a lowest on a day of 25 hours stands inside its own column`() {
        val d = day("2026-10-25", hours = 25, minutes = listOf(0 to 40, 1490 to 20), lowest = 1490 to 20)
        val dot = EnergyWeekShown.dots(listOf(d), amsterdam).single()
        assertTrue(dot.x < 1.0)
        assertEquals(1490.0 / 1500.0, dot.x, 1e-9)
    }

    // ---- numbers ----

    @Test
    fun `the number is the text size but capped by the width of the chart and by 24`() {
        assertEquals(16.0, EnergyWeekShown.numberSize(16.0, 700.0))
        assertEquals(0.082 * 250.0, EnergyWeekShown.numberSize(40.0, 250.0), 1e-9)
        assertEquals(24.0, EnergyWeekShown.numberSize(40.0, 300.0), "in the app at most 24")
        assertEquals(24.0, EnergyWeekShown.numberSize(53.0, 2000.0))
    }

    @Test
    fun `a lowest of 0 puts its number over the base line and a lowest of 100 under the top`() {
        assertEquals(220.0 + 8.0, EnergyWeekShown.numberTop(0, 220.0), 1e-9)
        assertEquals(8.0, EnergyWeekShown.numberTop(100, 220.0), 1e-9)
        assertEquals(1.35 * 16.0, EnergyWeekShown.belowBase(16.0), 1e-9)
        // the number of a 0 stays inside the room kept under the line: 8 + 16 <= 8 + 1.35 * 16
        assertTrue(16.0 <= EnergyWeekShown.belowBase(16.0))
    }

    @Test
    fun `numbers at the edges stay inside the chart`() {
        val boxes = listOf(NumBox(-6.0, 30.0, 100.0, 116.0), NumBox(280.0, 30.0, 100.0, 116.0))
        val dx = EnergyWeekShown.pushApart(boxes, 300.0)
        assertEquals(6.0, dx[0], 1e-9)
        assertEquals(-10.0, dx[1], 1e-9)
        for (i in boxes.indices) {
            assertTrue(boxes[i].l + dx[i] >= 0.0)
            assertTrue(boxes[i].l + dx[i] + boxes[i].w <= 300.0)
        }
    }

    @Test
    fun `two lows side by side do not touch`() {
        // 22 at 23:45 beside 24 at 08:00: their boxes overlap by 6 and the same height
        val boxes = listOf(NumBox(100.0, 24.0, 100.0, 116.0), NumBox(118.0, 24.0, 100.0, 116.0))
        val dx = EnergyWeekShown.pushApart(boxes, 400.0)
        val gap = (boxes[1].l + dx[1]) - (boxes[0].l + dx[0] + boxes[0].w)
        assertTrue(gap >= 4.0 - 1e-9, "gap $gap")
        assertTrue(dx[0] < 0.0 && dx[1] > 0.0, "both give way")
    }

    @Test
    fun `two numbers at another height stay where they are`() {
        val boxes = listOf(NumBox(100.0, 24.0, 100.0, 116.0), NumBox(110.0, 24.0, 140.0, 156.0))
        assertEquals(listOf(0.0, 0.0), EnergyWeekShown.pushApart(boxes, 400.0))
    }

    @Test
    fun `two numbers that only just touch move apart by the gap`() {
        val boxes = listOf(NumBox(100.0, 24.0, 100.0, 116.0), NumBox(124.0, 24.0, 100.0, 116.0))
        val dx = EnergyWeekShown.pushApart(boxes, 400.0)
        assertEquals(4.0, (boxes[1].l + dx[1]) - (boxes[0].l + dx[0] + boxes[0].w), 1e-9)
    }

    @Test
    fun `at the edge the one that cannot give way pushes the other inward`() {
        val boxes = listOf(NumBox(0.0, 24.0, 100.0, 116.0), NumBox(20.0, 24.0, 100.0, 116.0))
        val dx = EnergyWeekShown.pushApart(boxes, 300.0)
        assertEquals(0.0, dx[0], 1e-9)
        assertEquals(8.0, dx[1], 1e-9)
    }

    @Test
    fun `the zero of the scale is left out only when a number would touch it`() {
        val over = NumBox(2.0, 24.0, 228.0, 244.0)
        val faraway = NumBox(200.0, 24.0, 228.0, 244.0)
        val high = NumBox(2.0, 24.0, 100.0, 116.0)
        assertFalse(EnergyWeekShown.zeroShown(listOf(over), 220.0, 20.0))
        assertTrue(EnergyWeekShown.zeroShown(listOf(faraway), 220.0, 20.0))
        assertTrue(EnergyWeekShown.zeroShown(listOf(high), 220.0, 20.0))
        assertTrue(EnergyWeekShown.zeroShown(emptyList(), 220.0, 20.0))
    }

    // ---- which sentence hangs on what ----

    private fun sevenOf(vararg d: LookbackDay) = EnergyWeekShown.seven(nl, seven(*d), amsterdam)
    private val ds = dates()
    private fun mixed() = arrayOf(full(ds[0]), day(ds[1], DayMeasured.PART, minutes = listOf(0 to 40, 60 to 38)), none(ds[2]), full(ds[3]), full(ds[4]), full(ds[5]), full(ds[6]))

    @Test
    fun `the chart with its heading limit and first explaining lines hang on a day that is FULL or PART`() {
        val withWatch = sevenOf(*mixed())
        assertTrue(withWatch.chart)
        assertEquals("Jouw grens voor energie: 25", withWatch.limit)
        assertTrue(withWatch.explain.contains(nl.energy["energy.week.explain.energy"]))
        assertTrue(withWatch.explain.contains(nl.energy["energy.week.explain.limit"]))
        val onlyPart = sevenOf(day(ds[0], DayMeasured.PART, minutes = listOf(0 to 40)), *ds.drop(1).map { none(it) }.toTypedArray())
        assertTrue(onlyPart.chart, "PART alone is a watch")
        val noWatch = sevenOf(*ds.map { none(it) }.toTypedArray())
        assertFalse(noWatch.chart)
        assertNull(noWatch.limit)
        assertTrue(noWatch.explain.isEmpty())
    }

    @Test
    fun `the key and the lowest explanation hang on a day with a lowest`() {
        assertTrue(sevenOf(*mixed()).key)
        val parts = sevenOf(*ds.map { day(it, DayMeasured.PART, minutes = listOf(0 to 40, 60 to 38)) }.toTypedArray())
        assertFalse(parts.key, "only PART days: no key")
        assertFalse(parts.explain.any { it.contains("laagste punt is dat van 8 uur") })
        assertTrue(sevenOf(*mixed()).explain.any { it.contains("laagste punt is dat van 8 uur") })
    }

    @Test
    fun `the lowest and its time under a day hang on that day having a lowest`() {
        val s = sevenOf(*mixed())
        assertEquals(31, s.days[0].lowestLevel)
        assertEquals("11:00", s.days[0].lowestTime)
        assertEquals("Woensdag: laagste punt 31, rond 11:00.", s.days[0].sentence)
        assertNull(s.days[1].lowestLevel)
        assertNull(s.days[1].lowestTime)
        assertNull(s.days[2].lowestLevel)
    }

    @Test
    fun `a lowest on a NONE day is not shown`() {
        val odd = none(ds[2]).copy(lowest = EnergyLowest(30, iso(midnightUtc(ds[2]) + 3600)))
        val s = sevenOf(*(mixed().also { it[2] = odd }))
        assertNull(s.days[2].lowestLevel)
        assertEquals("Vrijdag: niet gemeten.", s.days[2].sentence)
    }

    @Test
    fun `the partly measured sentences hang on a PART day`() {
        val s = sevenOf(*mixed())
        assertEquals("Deels gemeten: donderdag.", s.partList)
        assertEquals("Donderdag: deels gemeten.", s.days[1].sentence)
        assertTrue(s.explain.any { it.contains("deels gemeten is") })
        val noPart = sevenOf(*ds.map { full(it) }.toTypedArray())
        assertNull(noPart.partList)
        assertFalse(noPart.explain.any { it.contains("deels gemeten is") })
    }

    @Test
    fun `not measured is said for 1 to 3 days and not all seven`() {
        assertEquals("Niet gemeten: vrijdag.", sevenOf(*mixed()).noneList)
        val three = sevenOf(*ds.mapIndexed { i, d -> if (i in 1..3) none(d) else full(d) }.toTypedArray())
        assertEquals("Niet gemeten: donderdag, vrijdag en zaterdag.", three.noneList)
        assertTrue(three.noneInColumn)
        val four = sevenOf(*ds.mapIndexed { i, d -> if (i in 1..4) none(d) else full(d) }.toTypedArray())
        assertNull(four.noneList, "from four on the empty columns say it")
        assertFalse(four.noneInColumn)
        assertEquals("Donderdag: niet gemeten.", four.days[1].sentence, "but the list for the screen reader has all seven, also with four or more")
        assertTrue(four.days.all { it.sentence != null })
        val one = sevenOf(*(listOf(full(ds[0])) + ds.drop(1).map { d -> none(d) }).toTypedArray())
        assertNull(one.noneList)
        assertNotNull(one.days[1].sentence)
        val all = sevenOf(*ds.map { none(it) }.toTypedArray())
        assertNull(all.noneList)
        assertTrue(all.days.all { it.sentence == null }, "all seven NONE: no sentence of a day")
    }

    @Test
    fun `Zelf ingevuld hangs on a day with moments scores or an answer`() {
        assertFalse(sevenOf(*mixed()).own)
        val m = WeekMoment(EnergyCategory.GROCERIES, null, iso(midnightUtc(ds[0]) + 9 * 3600L), 45)
        assertTrue(sevenOf(*mixed().also { it[0] = full(ds[0]).copy(moments = listOf(m)) }).own)
        assertTrue(sevenOf(*mixed().also { it[0] = full(ds[0]).copy(scores = BatteryScores(body = 42)) }).own)
        assertTrue(sevenOf(*mixed().also { it[0] = full(ds[0]).copy(overLimit = false) }).own, "an answer of no is an answer")
        // scores with every part null is nothing, and a moment of an unknown category is nothing
        assertFalse(sevenOf(*mixed().also { it[0] = full(ds[0]).copy(scores = BatteryScores()) }).own)
        assertFalse(sevenOf(*mixed().also { it[0] = full(ds[0]).copy(moments = listOf(WeekMoment(EnergyCategory.UNKNOWN, null, m.at, null))) }).own)
    }

    @Test
    fun `the answer over your limit hangs on overLimit not being null`() {
        val yes = sevenOf(*mixed().also { it[0] = full(ds[0]).copy(overLimit = true) })
        assertEquals("Over je grens: ja", yes.days[0].own?.overText)
        assertTrue(yes.explain.any { it.contains("Over je grens’ is jouw antwoord") })
        val no = sevenOf(*mixed().also { it[0] = full(ds[0]).copy(overLimit = false) })
        assertEquals("Over je grens: nee", no.days[0].own?.overText)
        val unanswered = sevenOf(*mixed().also { it[0] = full(ds[0]).copy(scores = BatteryScores(body = 42)) })
        assertNull(unanswered.days[0].own?.overText)
        assertFalse(unanswered.explain.any { it.contains("Over je grens’ is jouw antwoord") })
    }

    @Test
    fun `the explanation of the scores hangs on a day with scores`() {
        val with = sevenOf(*mixed().also { it[0] = full(ds[0]).copy(scores = BatteryScores(body = 42, feeling = null, mind = 7)) })
        assertTrue(with.explain.any { it.contains("Lichaam, Gevoel en Hoofd vulde je zelf in") })
        assertEquals(listOf("Lichaam 42", "Hoofd 7"), with.days[0].own?.scores?.map { it.spoken })
        assertFalse(sevenOf(*mixed()).explain.any { it.contains("Lichaam, Gevoel en Hoofd vulde je zelf in") })
    }

    @Test
    fun `nothing in the seven days says so once and has no explanation`() {
        val s = sevenOf(*ds.map { none(it) }.toTypedArray())
        assertEquals("Van deze 7 dagen is er niets om te laten zien.", s.nothing)
        assertTrue(s.explain.isEmpty())
        assertFalse(s.own)
        // a watch with nothing filled in is not nothing; a person with no watch but a score is not nothing either
        assertNull(sevenOf(*mixed()).nothing)
        assertNull(sevenOf(*ds.mapIndexed { i, d -> if (i == 3) none(d).copy(overLimit = true) else none(d) }.toTypedArray()).nothing)
    }

    @Test
    fun `a day filled in lists its moments by time with their name and how long`() {
        val s0 = midnightUtc(ds[0])
        val own = listOf(EnergyOwnRef(3, "Wandelen", EnergyIcon.WALK, true))
        val d = full(ds[0]).copy(moments = listOf(
            WeekMoment(null, 3, iso(s0 + 15 * 3600L), null),
            WeekMoment(EnergyCategory.GROCERIES, null, iso(s0 + 9 * 3600L), 45),
            WeekMoment(null, 99, iso(s0 + 16 * 3600L), 30),
        ))
        val view = EnergyWeekShown.seven(nl, EnergyWeek(WeekState.OK, ds[0], ds[6], null, null, 25, listOf(d) + ds.drop(1).map { none(it) }, own, null), amsterdam).days[0].own
        assertNotNull(view)
        assertEquals(listOf("10:00 Boodschappen 45 min", "16:00 Wandelen", "17:00 30 min"), view.moments.map { it.spoken })
        assertEquals(EnergyGlyph.Fixed(EnergyCategory.GROCERIES), view.moments[0].glyph)
        assertEquals(EnergyGlyph.Picture(EnergyIcon.WALK), view.moments[1].glyph, "an archived own category keeps its name and picture")
        assertEquals(EnergyGlyph.Picture(EnergyIcon.STAR), view.moments[2].glyph, "an own category the page does not list draws the star")
        assertEquals("10:00 Boodschappen 45 min. 16:00 Wandelen. 17:00 30 min.", view.spoken)
    }

    @Test
    fun `a day of the contract fixture filled in says each fact once`() {
        val w = week(Fixtures.adr34EnergyWeekOk)
        val s = EnergyWeekShown.seven(nl, w, amsterdam)
        assertTrue(s.own)
        val filled = s.days.mapNotNull { it.own }
        assertTrue(filled.isNotEmpty())
        for (d in filled) assertTrue(d.spoken.endsWith("."))
    }

    // ---- the period and the form ----

    @Test
    fun `the period says the month once when both days have the same one`() {
        assertEquals("2 t/m 8 december", EnergyWeekShown.period(nl, "2026-12-02", "2026-12-08"))
        assertEquals("30 november t/m 6 december", EnergyWeekShown.period(nl, "2026-11-30", "2026-12-06"))
        assertEquals("2 to 8 December", EnergyWeekShown.period(Lang.EN, "2026-12-02", "2026-12-08"))
    }

    @Test
    fun `a period over two years says both months`() {
        assertEquals("30 december t/m 5 januari", EnergyWeekShown.period(nl, "2026-12-30", "2027-01-05"))
        // the same month of two different years is not the same month
        assertEquals("30 januari t/m 5 januari", EnergyWeekShown.period(nl, "2026-01-30", "2027-01-05"))
    }

    @Test
    fun `the form follows the width and the text size`() {
        assertEquals(220.0, EnergyWeekShown.chartHeight(false, false))
        assertEquals(240.0, EnergyWeekShown.chartHeight(false, true))
        assertEquals(240.0, EnergyWeekShown.chartHeight(true, false))
        assertTrue(EnergyWeekShown.wideForm(640.0, false))
        assertFalse(EnergyWeekShown.wideForm(639.0, false))
        assertFalse(EnergyWeekShown.wideForm(1180.0, true), "an accessibility size is the phone form")
        assertEquals(listOf(1, 2, 4, 1), listOf(390.0 to false, 700.0 to false, 1000.0 to false, 1180.0 to true).map { EnergyWeekShown.pictureColumns(it.first, it.second) })
        assertTrue(EnergyWeekShown.sentencesInstead(true, 100.0, 20.0))
        assertTrue(EnergyWeekShown.sentencesInstead(false, 24.0, 21.0), "00:00 plus 4 wider than a column")
        assertFalse(EnergyWeekShown.sentencesInstead(false, 45.0, 34.0))
    }

    @Test
    fun `the page phase follows the state and a week that is not whole is invalid`() {
        assertEquals(EnergyWeekShown.Phase.CONSENT_MISSING, EnergyWeekShown.phase(week(Fixtures.adr34EnergyWeekConsentMissing)))
        assertEquals(EnergyWeekShown.Phase.PAGE, EnergyWeekShown.phase(week(Fixtures.adr34EnergyWeekOk)))
        assertEquals(EnergyWeekShown.Phase.INVALID, EnergyWeekShown.phase(week("""{"state":"OK","from":"2026-12-09","to":"2026-12-15","days":[]}""")))
        assertEquals(EnergyWeekShown.Phase.INVALID, EnergyWeekShown.phase(week("""{"state":"NEW"}""")))
        assertTrue(EnergyWeekShown.stepsShown(week(Fixtures.adr34EnergyWeekOk)))
        assertFalse(EnergyWeekShown.stepsShown(week(Fixtures.adr34EnergyWeekEmpty)), "earlier and later both null: no row of steps")
    }

    // ---- the twelve weeks ----

    private fun series(key: WeekKey, days: Int, averages: List<Int?> = listOf(null, null, null)) =
        WeekSeries(key, (1..days).map { WeekValue("2026-10-" + it.toString().padStart(2, '0'), 50) }, averages)

    private fun twelveOf(vararg s: WeekSeries) =
        EnergyWeekShown.twelve(nl, EnergyWeek(WeekState.OK, "2026-12-09", "2026-12-15", null, null, 25, emptyList(), emptyList(), WeekWeeks("2026-09-23", "2026-12-15", listOf("2026-09-23", "2026-10-21", "2026-11-18"), s.toList())))

    @Test
    fun `all four series empty has no part twelve weeks and no weeks at all neither`() {
        assertNull(twelveOf(series(WeekKey.BODY, 0), series(WeekKey.FEELING, 0), series(WeekKey.MIND, 0), series(WeekKey.LOWEST, 0)))
        assertNull(EnergyWeekShown.twelve(nl, week(Fixtures.adr34EnergyWeekConsentMissing)))
        assertNull(EnergyWeekShown.twelve(nl, week(Fixtures.adr34EnergyWeekEmpty)))
    }

    @Test
    fun `three days in all give one sentence naming the parts and no how and no halves`() {
        val t = EnergyWeekShown.twelve(nl, week(Fixtures.adr34EnergyWeekLittle))
        assertNotNull(t)
        assertEquals("Te weinig dagen om te laten zien: Lichaam, Gevoel, Hoofd en laagste energie.", t.few)
        assertFalse(t.how)
        assertTrue(t.answers.isEmpty())
        assertNull(t.measured)
    }

    @Test
    fun `a part with 0 days is not named and one with 1 to 4 days is named without a picture`() {
        val t = twelveOf(series(WeekKey.BODY, 20, listOf(60, null, 50)), series(WeekKey.FEELING, 4), series(WeekKey.MIND, 0), series(WeekKey.LOWEST, 1))
        assertNotNull(t)
        assertEquals(listOf(WeekKey.BODY), t.answers.map { it.series.key })
        assertEquals("Te weinig dagen om te laten zien: Gevoel en laagste energie.", t.few)
        assertNull(t.measured)
    }

    @Test
    fun `5 days draw a picture and 4 do not`() {
        val five = twelveOf(series(WeekKey.BODY, 5), series(WeekKey.FEELING, 4))
        assertNotNull(five)
        assertEquals(listOf(WeekKey.BODY), five.answers.map { it.series.key })
        assertTrue(five.how)
    }

    @Test
    fun `5 days or more and no block with 5 draw dots without a mean`() {
        val t = twelveOf(series(WeekKey.BODY, 7), series(WeekKey.LOWEST, 7))
        assertNotNull(t)
        assertTrue(t.how)
        assertFalse(t.mean)
        assertFalse(t.small)
        assertEquals("Gemiddelde van 4 weken. Vanaf 23 september: te weinig dagen. Vanaf 21 oktober: te weinig dagen. Vanaf 18 november: te weinig dagen.", t.answers.single().alt)
    }

    @Test
    fun `an average hangs the how mean line and two or three averages of an answer hang the small line`() {
        assertTrue(twelveOf(series(WeekKey.BODY, 20, listOf(60, null, null)))!!.mean)
        assertFalse(twelveOf(series(WeekKey.BODY, 20, listOf(60, null, null)))!!.small, "one average is nothing to compare")
        assertTrue(twelveOf(series(WeekKey.BODY, 20, listOf(60, null, 50)))!!.small)
        assertTrue(twelveOf(series(WeekKey.MIND, 30, listOf(60, 55, 50)))!!.small)
        // the measured one has no such line: for the lowest energy this was not counted
        assertFalse(twelveOf(series(WeekKey.LOWEST, 30, listOf(36, 36, 32)))!!.small)
        assertTrue(twelveOf(series(WeekKey.LOWEST, 30, listOf(36, 36, 32)))!!.mean)
    }

    @Test
    fun `one half missing leaves the other with its picture`() {
        val noWatch = EnergyWeekShown.twelve(nl, week(Fixtures.adr34EnergyWeekNoGarmin))
        assertNotNull(noWatch)
        assertNull(noWatch.measured)
        assertEquals(3, noWatch.answers.size)
        val onlyWatch = twelveOf(series(WeekKey.LOWEST, 30, listOf(36, 36, 32)))
        assertNotNull(onlyWatch)
        assertTrue(onlyWatch.answers.isEmpty())
        assertNotNull(onlyWatch.measured)
    }

    @Test
    fun `a block under 5 days between two full ones says too few days for that block`() {
        val t = EnergyWeekShown.twelve(nl, week(Fixtures.adr34EnergyWeekOk))
        assertNotNull(t)
        assertEquals("Lichaam. Gemiddelde van 4 weken. Vanaf 23 september: 80. Vanaf 21 oktober: 53. Vanaf 18 november: 40.", t.answers[0].spoken)
        assertEquals("Hoofd. Gemiddelde van 4 weken. Vanaf 23 september: 58. Vanaf 21 oktober: te weinig dagen. Vanaf 18 november: 53.", t.answers[2].spoken)
        assertEquals("Laagste energie van de dag. Gemiddelde van 4 weken. Vanaf 23 september: 36. Vanaf 21 oktober: 36. Vanaf 18 november: 32.", t.measured?.spoken)
        assertNull(t.few)
        assertTrue(t.small)
    }

    @Test
    fun `an unknown series of a newer server is left out`() {
        val t = twelveOf(series(WeekKey.UNKNOWN, 30), series(WeekKey.BODY, 6))
        assertNotNull(t)
        assertEquals(1, t.answers.size)
        assertNull(t.few)
    }

    @Test
    fun `the index of a day in the twelve weeks is null outside them`() {
        assertEquals(0, EnergyWeekShown.dayIndex("2026-09-23", "2026-09-23"))
        assertEquals(83, EnergyWeekShown.dayIndex("2026-09-23", "2026-12-15"))
        assertNull(EnergyWeekShown.dayIndex("2026-09-23", "2026-09-22"))
        assertNull(EnergyWeekShown.dayIndex("2026-09-23", "2026-12-16"))
    }

    // ---- no word of better or worse ----

    @Test
    fun `no sentence of the page says lower higher better or worse`() {
        val banned = listOf("lager", "hoger", "beter", "slechter", "lower", "higher", "better", "worse")
        for (lang in Lang.entries) {
            val ok = week(Fixtures.adr34EnergyWeekOk)
            val s = EnergyWeekShown.seven(lang, ok, amsterdam)
            val t = EnergyWeekShown.twelve(lang, ok)
            val all = (s.explain + listOfNotNull(s.limit, s.noneList, s.partList, s.nothing, t?.few) + s.days.mapNotNull { it.sentence } + (t?.answers.orEmpty() + listOfNotNull(t?.measured)).map { it.spoken })
            for (text in all) for (word in banned) assertFalse(text.lowercase().contains(word), "$word in $text")
        }
    }

    @Test
    fun `a day with a measured of a newer server is its own case drawn as served and nothing is said of it`() {
        val days = mixed().also { it[3] = it[3].copy(measured = DayMeasured.UNKNOWN) }
        val s = sevenOf(*days)
        assertEquals(Kind.OTHER, s.days[3].kind)
        // the line and the lowest that are served are drawn
        assertEquals(1, EnergyWeekShown.dots(days.toList()).count { it.day == 3 })
        assertEquals(31, s.days[3].lowestLevel)
        assertEquals(nl.energy.fill("energy.week.day.full", "day" to "Zaterdag", "n" to "31", "time" to s.days[3].lowestTime.orEmpty()), s.days[3].sentence)
        // not read as NONE: only Friday is "niet gemeten", and not as PART either: only Thursday is "deels gemeten"
        assertEquals(nl.energy.fill("energy.week.none.list", "days" to "vrijdag"), s.noneList)
        assertEquals(nl.energy.fill("energy.week.part.list", "days" to "donderdag"), s.partList)
        // without a lowest nothing is said of the day but its name (as the web does)
        val bare = mixed().also { it[3] = it[3].copy(measured = DayMeasured.UNKNOWN, lowest = null) }
        assertEquals("Zaterdag", sevenOf(*bare).days[3].sentence)
        assertEquals(Kind.OTHER, sevenOf(*bare).days[3].kind)
    }

    @Test
    fun `an unknown state of the week is the error and not a page`() {
        val w = seven(*mixed()).copy(state = WeekState.UNKNOWN)
        assertEquals(EnergyWeekShown.Phase.INVALID, EnergyWeekShown.phase(w))
    }

    @Test
    fun `an own category of an icon the app does not know keeps the activity and its name with the star`() {
        val m = WeekMoment(null, 7, iso(midnightUtc(ds[0]) + 36_000L), 30)
        val own = listOf(EnergyOwnRef(7, "Tuinieren", EnergyIcon.UNKNOWN))
        assertEquals(EnergyGlyph.Picture(EnergyIcon.UNKNOWN), EnergyWeekShown.glyphOf(m, own))
        val w = seven(*mixed().also { it[0] = it[0].copy(moments = listOf(m)) }).copy(ownCategories = own)
        val line = EnergyWeekShown.seven(nl, w, amsterdam).days[0].own?.moments?.single()
        assertEquals("Tuinieren", line?.name)
    }

    private fun boxAt(level: Int, l: Double = 100.0, w: Double = 20.0, h: Double = 220.0, size: Double = 16.0): NumBox {
        val top = EnergyWeekShown.numberTop(level, h)
        return NumBox(l, w, top, top + size * 1.2)
    }

    @Test
    fun `the plate of a number on the limit line is wider by 6 each side and covers the dash that crosses the digits`() {
        // the limit is 25: y = 165 of 220. A 34 stands at 153 to 172, so the dash runs through it.
        val digits = boxAt(34)
        val plate = EnergyWeekShown.plate(digits, 220.0, 300.0)
        assertEquals(digits.l - 6.0, plate.l, 1e-9)
        assertEquals(digits.w + 12.0, plate.w, 1e-9)
        assertTrue(plate.t <= 165.0 && 165.0 <= plate.b, "the dash at 165 lies behind the plate: ${plate.t} to ${plate.b}")
        assertEquals(digits.b + 5.0, plate.b, 1e-9)
        // a 25 on the line: the dash lies above its plate, which starts 8 under the dot
        val onLine = EnergyWeekShown.plate(boxAt(25), 220.0, 300.0)
        assertEquals(173.0, onLine.t, 1e-9)
        assertTrue(onLine.b - onLine.t >= 16.0 * 1.2 + 5.0 - 1e-9)
    }

    @Test
    fun `the plate of a number near 0 goes lower than the base line with the digits and stays inside the plot`() {
        val digits = boxAt(2)
        assertTrue(digits.b > 220.0, "the digits are over the base line")
        val plate = EnergyWeekShown.plate(digits, 220.0, 300.0)
        assertEquals(digits.b + 5.0, plate.b, 1e-9)
        val reserve = EnergyWeekShown.NUMBER_OFFSET + EnergyWeekShown.belowBase(16.0) + EnergyWeekShown.PLATE_BELOW
        assertTrue(plate.b <= 220.0 + reserve, "inside the room kept under the line: ${plate.b} of ${220.0 + reserve}")
        // at the edge the plate does not leave the plot
        val atLeft = EnergyWeekShown.plate(boxAt(40, l = 0.0), 220.0, 300.0)
        assertEquals(0.0, atLeft.l, 1e-9)
        val atRight = EnergyWeekShown.plate(boxAt(40, l = 280.0), 220.0, 300.0)
        assertEquals(300.0, atRight.l + atRight.w, 1e-9)
    }

    @Test
    fun `above the base line the plate ends one before it`() {
        val plate = EnergyWeekShown.plate(boxAt(15), 220.0, 300.0)
        assertEquals(219.0, plate.b, 1e-9)
    }

    @Test
    fun `the plate is measured after the numbers were pushed apart and the pushing apart sees the digits alone`() {
        val a = boxAt(30, l = 100.0)
        val b = boxAt(30, l = 112.0)
        val dx = EnergyWeekShown.pushApart(listOf(a, b), 300.0)
        assertTrue((b.l + dx[1]) - (a.l + dx[0] + a.w) >= 4.0 - 1e-9)
        assertTrue(dx[0] <= 0.0 && dx[1] >= 0.0)
    }

    @Test
    fun `the first place of a day's scores is the wider one and the other two the same width by position`() {
        assertEquals(1.15f, EnergyWeekShown.placeWeight(0))
        assertEquals(1f, EnergyWeekShown.placeWeight(1))
        assertEquals(1f, EnergyWeekShown.placeWeight(2))
    }

    @Test
    fun `an unknown day counts as measured only with a point or a lowest`() {
        val bare = mixed().also { for (i in 0..6) it[i] = it[i].copy(measured = DayMeasured.NONE, lowest = null, curve = it[i].curve.copy(points = emptyList())) }
        // six NONE days and one unknown day with nothing: no chart, the sentence that there is nothing to show
        val none = bare.also { it[3] = it[3].copy(measured = DayMeasured.UNKNOWN) }.let { d -> d.map { it.copy(moments = emptyList(), scores = null, overLimit = null) } }
        val a = EnergyWeekShown.seven(nl, seven(*none.toTypedArray()), amsterdam)
        assertFalse(a.chart)
        assertEquals(nl.energy["energy.week.nothing"], a.nothing)
        // with a lowest, or with a point, the day is measured
        val low = mixed()[0].lowest
        val withLowest = none.toMutableList().also { it[3] = it[3].copy(lowest = low) }
        assertTrue(EnergyWeekShown.seven(nl, seven(*withLowest.toTypedArray()), amsterdam).chart)
        val point = mixed()[0].curve.points.first()
        val withPoint = none.toMutableList().also { it[3] = it[3].copy(curve = it[3].curve.copy(points = listOf(point))) }
        assertTrue(EnergyWeekShown.seven(nl, seven(*withPoint.toTypedArray()), amsterdam).chart)
    }

    @Test
    fun `an unknown day without a lowest says its weekday as the web does`() {
        val bare = mixed().also { it[3] = it[3].copy(measured = DayMeasured.UNKNOWN, lowest = null) }
        assertEquals("Zaterdag", sevenOf(*bare).days[3].sentence)
    }

    @Test
    fun `a full day without a lowest is read as part and a part day with a lowest draws no dot`() {
        val full = mixed().also { it[0] = it[0].copy(measured = DayMeasured.FULL, lowest = null) }
        assertEquals(Kind.PART, sevenOf(*full).days[0].kind)
        assertEquals(0, EnergyWeekShown.dots(full.toList()).count { it.day == 0 })
        val part = mixed().also { it[0] = it[0].copy(measured = DayMeasured.PART, lowest = mixed()[0].lowest) }
        assertEquals(0, EnergyWeekShown.dots(part.toList()).count { it.day == 0 })
        assertNull(sevenOf(*part).days[0].lowestLevel)
        assertEquals(nl.energy.fill("energy.week.day.part", "day" to "Woensdag"), sevenOf(*part).days[0].sentence)
    }

    @Test
    fun `a day whose start or end cannot be read makes the page an error and so do six days`() {
        val w = seven(*mixed())
        assertEquals(EnergyWeekShown.Phase.PAGE, EnergyWeekShown.phase(w))
        assertEquals(EnergyWeekShown.Phase.INVALID, EnergyWeekShown.phase(w.copy(days = w.days.mapIndexed { i, d -> if (i == 2) d.copy(start = "soon") else d })))
        assertEquals(EnergyWeekShown.Phase.INVALID, EnergyWeekShown.phase(w.copy(days = w.days.mapIndexed { i, d -> if (i == 5) d.copy(end = "") else d })))
        assertEquals(EnergyWeekShown.Phase.INVALID, EnergyWeekShown.phase(w.copy(days = w.days.drop(1))))
    }

    @Test
    fun `a long name breaks with a drawn hyphen and a name that fits stays whole`() {
        val fits = { s: String -> s.length <= 12 }
        assertEquals("Boodschappen", EnergyWeekShown.breakName("Boodschappen", fits))
        val long = EnergyWeekShown.breakName("Aaaaaaaaaaaaaaaaaaaaaaaa", fits)
        val lines = long.split("\n")
        assertTrue(lines.size >= 2, long)
        assertTrue(lines.dropLast(1).all { it.endsWith("-") && fits(it) }, long)
        assertEquals("Aaaaaaaaaaaaaaaaaaaaaaaa", lines.joinToString("") { it.removeSuffix("-") })
        // never a piece of two letters at an end
        assertTrue(lines.all { it.removeSuffix("-").length >= 3 }, long)
    }

    @Test
    fun `the measures the picture and the chart take from the type`() {
        assertEquals(12.6, EnergyWeekShown.pictureLabelSize(14.0, 180.0), 1e-9)
        assertEquals(14.0, EnergyWeekShown.pictureLabelSize(14.0, 400.0), 1e-9)
        assertEquals(0.55 * 14.0 + 4.0, EnergyWeekShown.pictureTop(14.0), 1e-9)
        assertEquals(20.0, EnergyWeekShown.chartTop(12.0), 1e-9)
        assertEquals(1.1 * 24.0 + 4.0, EnergyWeekShown.chartTop(24.0), 1e-9)
        assertEquals(12.0, EnergyWeekShown.dateSize(12.0, 40.0, 50.0), 1e-9)
        assertEquals(9.0, EnergyWeekShown.dateSize(12.0, 40.0, 30.0), 1e-9)
        assertTrue(EnergyWeekShown.scoresBeside(100.0, 108.0))
        assertFalse(EnergyWeekShown.scoresBeside(100.0, 107.0))
    }

    @Test
    fun `the three pairs that must not break are glued in the drawn text only`() {
        val nb = Char(0xA0)
        assertEquals("Woensdag: laagste punt${nb}31, rond${nb}16:30.", EnergyWeekShown.glueDay("Woensdag: laagste punt 31, rond 16:30."))
        assertEquals("Lage energie:${nb}25", EnergyWeekShown.glueLimit("Lage energie: 25"))
        assertEquals("’s${nb}ochtends", EnergyWeekShown.glueKey("’s ochtends"))
    }
}
