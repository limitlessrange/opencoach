package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.WeightResponse
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.ChartDot
import dev.garmincoach.mobile.text.CompChart
import dev.garmincoach.mobile.text.CompositionChart
import dev.garmincoach.mobile.text.CompositionKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0037 section 4 geometry (domains, shared kg scale, thinning) and ADR 0038 sections 1-5 on the contract fixtures: the running average, the gap rule,
 * the change texts, the dates and the legend, every app number of section 5 pinned to 1e-3.
 */
class CompositionChartTest {
    private val nb = Char(0xA0)
    private val minus = Char(0x2212)
    private fun decode(json: String): WeightResponse = ApiJson.decodeFromString(WeightResponse.serializer(), json)
    private val sparse get() = decode(Fixtures.adr37WeightChartsOwnerSparse)
    private val dense get() = decode(Fixtures.adr37WeightChartsDense)
    private val noWater get() = decode(Fixtures.adr37WeightChartsNoWater)

    private fun near(expected: Double, actual: Double, what: String) = assertTrue(abs(expected - actual) < 1e-9, "$what: expected $expected, was $actual")
    private fun near3(expected: Double, actual: Double, what: String) = assertTrue(abs(expected - actual) < 1e-3, "$what: expected $expected, was $actual")
    private fun day(date: String) = assertNotNull(CalendarDate.parse(date)).epochDay
    private fun date(day: Long) = CalendarDate.fromEpochDay(day).toString()
    private fun List<CompChart>.of(kind: CompositionKind) = assertNotNull(firstOrNull { it.kind == kind }, "chart $kind")

    @Test
    fun `owner sparse draws Vet Spieren and Vocht with points only`() {
        val charts = CompositionChart.charts(sparse, Lang.NL)
        assertEquals(listOf(CompositionKind.FAT, CompositionKind.MUSCLE, CompositionKind.WATER), charts.map { it.kind })
        assertEquals(listOf("Vet", "Spieren", "Vocht"), charts.map { it.title })
        assertEquals(listOf(8, 8, 7), charts.map { it.dots.size }) // Vocht skips the day without water
        assertEquals(listOf(7, 7, 6), charts.map { it.segments.size }) // one segment per neighbouring pair of values
    }

    @Test
    fun `owner sparse y domains pad to the minimum span and share the kg scale`() {
        val charts = CompositionChart.charts(sparse, Lang.NL)
        val fat = charts.of(CompositionKind.FAT)
        val muscle = charts.of(CompositionKind.MUSCLE)
        val water = charts.of(CompositionKind.WATER)
        near(23.125, fat.lo, "fat lo"); near(25.125, fat.hi, "fat hi")
        near(37.25, muscle.lo, "muscle lo"); near(39.25, muscle.hi, "muscle hi")
        near(51.8, water.lo, "water lo"); near(53.8, water.hi, "water hi")
    }

    @Test
    fun `the x domain is the weight points first to last date`() {
        CompositionChart.charts(sparse, Lang.NL).forEach {
            assertEquals(day("2026-09-14"), it.dayFrom)
            assertEquals(day("2026-12-06"), it.dayTo)
        }
    }

    @Test
    fun `the x domain stays at the weight points range when a composition date lies outside it`() {
        // Move the first composition day a week before the first weight point: the domain must not follow it (C10).
        val moved = dense.let { w ->
            val c = assertNotNull(w.composition)
            w.copy(composition = c.copy(points = listOf(c.points.first().copy(date = "2026-09-02")) + c.points.drop(1)))
        }
        CompositionChart.charts(moved, Lang.NL).forEach {
            assertEquals(day("2026-09-09"), it.dayFrom)
            assertEquals(day("2026-12-05"), it.dayTo)
        }
    }

    /** One row of ADR 0038 section 5: the lead-computed numbers, pinned independently of the code. */
    private data class Ref(
        val fixture: String, val kind: CompositionKind, val lo: Double, val hi: Double, val t1: Double, val tn: Double, val change: String,
        val startY: Double, val secondX: Double, val secondY: Double, val nowY: Double, val dashed: List<String>,
    )

    private val sparseDashed = listOf("2026-09-14>2026-09-29", "2026-10-12>2026-10-27", "2026-11-09>2026-11-25")
    private val refs = listOf(
        Ref("sparse", CompositionKind.FAT, 23.125, 25.125, 23.7177, 24.6228, "+1,1${nb}kg sinds 14${nb}sep", 34.35, 61.6627, 31.3312, 15.0403, sparseDashed),
        Ref("sparse", CompositionKind.MUSCLE, 37.25, 39.25, 38.0559, 38.4084, "+0,3${nb}kg sinds 14${nb}sep", 26.70, 61.6627, 27.4944, 21.1491, sparseDashed),
        Ref("sparse", CompositionKind.WATER, 51.8, 53.8, 53.0117, 52.5517, "${minus}0,5 procentpunt sinds 14${nb}sep", 18.60, 61.6627, 20.1888, 28.4694, sparseDashed.dropLast(1) + "2026-11-09>2026-12-01"),
        Ref("dense", CompositionKind.FAT, 18.0852, 21.5448, 21.0566, 18.6712, "${minus}2,5${nb}kg sinds 9${nb}sep", 9.4839, 16.6207, 11.0798, 35.9022, emptyList()),
        Ref("dense", CompositionKind.MUSCLE, 33.1752, 36.6348, 35.0417, 34.7814, "${minus}0,3${nb}kg sinds 9${nb}sep", 22.1790, 16.6207, 22.5780, 25.2858, emptyList()),
        Ref("dense", CompositionKind.WATER, 55.072, 57.428, 55.5000, 56.8325, "+1,3 procentpunt sinds 9${nb}sep", 35.4601, 16.6207, 35.4601, 15.0991, emptyList()),
        Ref("no-water", CompositionKind.FAT, 16.935, 18.935, 17.8362, 17.9067, "even hoog als op 20${nb}okt", 23.91, 104.0, 25.7777, 24.5091, emptyList()),
        Ref("no-water", CompositionKind.MUSCLE, 33.88, 35.88, 34.8932, 34.8918, "even hoog als op 20${nb}okt", 24.54, 104.0, 23.7618, 23.7882, emptyList()),
    )

    @Test
    fun `every ADR 0038 section 5 number and text is pinned for the app`() {
        refs.forEach { r ->
            val w = when (r.fixture) { "sparse" -> sparse; "dense" -> dense; else -> noWater }
            val c = CompositionChart.charts(w, Lang.NL).of(r.kind)
            val what = "${r.fixture} ${r.kind}"
            near3(r.lo, c.lo, "$what lo"); near3(r.hi, c.hi, "$what hi")
            near3(r.t1, c.average[1].value, "$what t1"); near3(r.tn, c.average.last().value, "$what tn")
            assertEquals(c.average.last(), c.now, "$what now is the last average point")
            near3(r.startY, c.y(c.start, 48.0), "$what start-level y")
            near3(c.dots.first().value, c.start, "$what start level is the first value")
            near3(r.secondX, c.x(c.average[1].day, 320.0), "$what 2nd point x")
            near3(r.secondY, c.y(c.average[1].value, 48.0), "$what 2nd point y")
            near3(314.0, c.x(c.now.day, 320.0), "$what now x")
            near3(r.nowY, c.y(c.now.value, 48.0), "$what now y")
            assertEquals(r.change, c.change, "$what change")
            assertEquals(r.dashed, c.segments.filter { it.dashed }.map { "${date(it.from.day)}>${date(it.to.day)}" }, "$what dashed")
        }
    }

    @Test
    fun `the change text rounds half up and not down and has the real minus sign`() {
        // Vet +1.0728 reads 1,1 (a truncation reads 1,0); Vocht -0.46 reads 0,5 (a truncation 0,4); the sign is U+2212, never a hyphen.
        val s = CompositionChart.charts(sparse, Lang.NL)
        assertEquals("+1,1${nb}kg sinds 14${nb}sep", s.of(CompositionKind.FAT).change)
        assertEquals("${minus}0,5 procentpunt sinds 14${nb}sep", s.of(CompositionKind.WATER).change)
        assertTrue(s.none { '-' in it.change }, "no ASCII hyphen-minus")
        assertEquals("${minus}2,5${nb}kg sinds 9${nb}sep", CompositionChart.charts(dense, Lang.NL).of(CompositionKind.FAT).change)
    }

    private val d0 = day("2026-09-14")
    private fun change(start: Double, end: Double, pct: Boolean = false) = CompositionChart.changeText(d0, start, end, pct, Lang.NL).visible

    @Test
    fun `the change rounds the half up boundary and reads same from both signs`() {
        // Exactly 0.05 reads +0,1 and -0,1; 0.04 either sign reads same (SF1). 20.15 - 20.0 is 0.14999999999999858 in doubles: half up of the
        // decimal 0.15 is 0,2, which only the rounding nudge gives.
        assertEquals("+0,1${nb}kg sinds 14${nb}sep", change(0.0, 0.05))
        assertEquals("${minus}0,1${nb}kg sinds 14${nb}sep", change(0.05, 0.0))
        assertEquals("even hoog als op 14${nb}sep", change(0.0, 0.04))
        assertEquals("even hoog als op 14${nb}sep", change(0.04, 0.0))
        assertEquals("+0,2${nb}kg sinds 14${nb}sep", change(20.0, 20.15))
        assertEquals("+0,1 procentpunt sinds 14${nb}sep", change(0.0, 0.05, pct = true))
        assertEquals("even hoog als op 14${nb}sep", change(1.0, 0.96, pct = true))
    }

    @Test
    fun `the visible short date is one unbroken run and the spoken long date has a plain space`() {
        val c = CompositionChart.changeText(d0, 0.0, 1.0, false, Lang.NL)
        assertTrue("14${nb}sep" in c.visible && "14 sep" !in c.visible, c.visible)
        assertEquals("+1,0${nb}kg sinds 14 september", c.spoken)
        val same = CompositionChart.changeText(d0, 0.0, 0.0, false, Lang.EN)
        assertEquals("same as on 14${nb}Sept", same.visible)
    }

    @Test
    fun `English changes use the point and the English words`() {
        val s = CompositionChart.charts(sparse, Lang.EN)
        // The app's own short day ("Sept", Dates.kt MONTH_SHORT) is what formatDayShort gives; the ADR's "Sep" is the web's Intl.
        assertEquals("+1.1${nb}kg since 14${nb}Sept", s.of(CompositionKind.FAT).change)
        assertEquals("${minus}0.5 percentage points since 14${nb}Sept", s.of(CompositionKind.WATER).change)
        assertEquals("same as on 20${nb}Oct",CompositionChart.charts(noWater, Lang.EN).first().change)
        assertEquals("same as on 20 October", CompositionChart.charts(noWater, Lang.EN).first().changeSpoken)
    }

    @Test
    fun `the spoken change has the long date`() {
        assertEquals("+1,1${nb}kg sinds 14 september", CompositionChart.charts(sparse, Lang.NL).of(CompositionKind.FAT).changeSpoken)
        assertEquals("even hoog als op 20 oktober", CompositionChart.charts(noWater, Lang.NL).first().changeSpoken)
    }

    @Test
    fun `the running average of two values is worked by hand with tau 7`() {
        // t_1 = 10 + (1 - e^(-7/7)) x (12 - 10) = 11.2642411; a gap of 14 days counts 1 - e^-2 = 0.8646647 of the new value.
        val one = CompositionChart.runningAverage(listOf(ChartDot(0, 10.0), ChartDot(7, 12.0)))
        near3(10.0, one[0].value, "t0"); near(11.264241117657115, one[1].value, "t1")
        near(10.0 + 0.8646647167633873 * 2.0, CompositionChart.runningAverage(listOf(ChartDot(0, 10.0), ChartDot(14, 12.0)))[1].value, "14 days")
        // Same-day values do not move it; the third value builds on the second.
        near(10.0, CompositionChart.runningAverage(listOf(ChartDot(0, 10.0), ChartDot(0, 12.0)))[1].value, "same day")
        val three = CompositionChart.runningAverage(listOf(ChartDot(0, 10.0), ChartDot(7, 12.0), ChartDot(14, 10.0)))
        near(three[1].value + 0.6321205588285577 * (10.0 - three[1].value), three[2].value, "t2")
        assertTrue(CompositionChart.runningAverage(emptyList()).isEmpty())
    }

    private fun twoPoints(gapDays: Long): WeightResponse {
        val c = assertNotNull(dense.composition)
        val a = c.points.first().copy(date = "2026-10-01", fatKg = 20.0, muscleKg = 35.0, waterPct = 55.0)
        val b = a.copy(date = date(day("2026-10-01") + gapDays), fatKg = 21.0, muscleKg = 35.0, waterPct = 56.0)
        return dense.copy(composition = c.copy(points = listOf(a, b)))
    }

    @Test
    fun `a segment of exactly 14 days is solid and 15 days is dashed`() {
        assertEquals(listOf(false, false, false), CompositionChart.charts(twoPoints(14), Lang.NL).map { it.segments.single().dashed })
        assertEquals(listOf(true, true, true), CompositionChart.charts(twoPoints(15), Lang.NL).map { it.segments.single().dashed })
        assertEquals(listOf(false), CompositionChart.segments(listOf(ChartDot(0, 1.0), ChartDot(14, 2.0)), listOf(ChartDot(0, 1.0), ChartDot(14, 1.5))).map { it.dashed })
        assertEquals(listOf(true), CompositionChart.segments(listOf(ChartDot(0, 1.0), ChartDot(15, 2.0)), listOf(ChartDot(0, 1.0), ChartDot(15, 1.5))).map { it.dashed })
    }

    @Test
    fun `exactly two values draw one segment and its change`() {
        val charts = CompositionChart.charts(twoPoints(14), Lang.NL)
        assertEquals(3, charts.size)
        charts.forEach { assertEquals(1, it.segments.size); assertEquals(2, it.average.size) }
        // t_1 = 20 + (1 - e^-2) x 1 = 20.8647 -> +0,9 for Vet; Spieren stays 35: same.
        assertEquals("+0,9${nb}kg sinds 1${nb}okt", charts.of(CompositionKind.FAT).change)
        assertEquals("even hoog als op 1${nb}okt", charts.of(CompositionKind.MUSCLE).change)
    }

    @Test
    fun `the legend gap item exists only when a drawn chart has a dashed segment`() {
        val s = assertNotNull(CompositionChart.key(CompositionChart.charts(sparse, Lang.NL), Lang.NL))
        assertEquals("niet gewogen", s.gap)
        assertNull(CompositionChart.key(CompositionChart.charts(dense, Lang.NL), Lang.NL)?.gap)
        assertNull(CompositionChart.key(CompositionChart.charts(noWater, Lang.NL), Lang.NL)?.gap)
        assertNull(CompositionChart.key(CompositionChart.charts(twoPoints(14), Lang.NL), Lang.NL)?.gap)
        assertEquals("niet gewogen", CompositionChart.key(CompositionChart.charts(twoPoints(15), Lang.NL), Lang.NL)?.gap)
        // A dashed segment in only one chart (Vocht, 11-09 to 12-01 is 22 days, the others too): any chart is enough.
        assertEquals("not weighed", CompositionChart.key(CompositionChart.charts(sparse, Lang.EN), Lang.EN)?.gap)
    }

    @Test
    fun `the dates and legend words are those of the section 5 table`() {
        fun key(w: WeightResponse, lang: Lang = Lang.NL) = assertNotNull(CompositionChart.key(CompositionChart.charts(w, lang), lang))
        assertEquals("14 sep" to "6 dec", key(sparse).let { it.dateFrom to it.dateTo })
        assertEquals("9 sep" to "5 dec", key(dense).let { it.dateFrom to it.dateTo })
        assertEquals("20 okt" to "3 dec", key(noWater).let { it.dateFrom to it.dateTo })
        assertEquals("lopend gemiddelde" to "weegmoment", key(sparse).let { it.line to it.dot })
        assertEquals("running average" to "weigh-in", key(sparse, Lang.EN).let { it.line to it.dot })
        assertNull(CompositionChart.key(emptyList(), Lang.NL))
    }

    @Test
    fun `no chart text has a range caption`() {
        listOf(sparse, dense, noWater).forEach { w ->
            CompositionChart.charts(w, Lang.NL).forEach { assertTrue('–' !in it.change && "kg" !in it.title, it.change) }
        }
    }

    @Test
    fun `D10 Vet and Spieren have the same y span and the muscle chart is not stretched to its own range`() {
        val charts = CompositionChart.charts(dense, Lang.NL)
        val fat = charts.of(CompositionKind.FAT)
        val muscle = charts.of(CompositionKind.MUSCLE)
        // Vet 18.42..21.21: span 2.79 + 2 x 12 % = 3.4596. Spieren 34.73..35.08 would pad to 0.75 on its own; it takes the shared 3.4596.
        near(3.4596, fat.hi - fat.lo, "fat span")
        near(fat.hi - fat.lo, muscle.hi - muscle.lo, "muscle span equals fat span")
        near(34.905, (muscle.hi + muscle.lo) / 2, "muscle centred on its own values")
        near(19.815, (fat.hi + fat.lo) / 2, "fat centred on its own values")
        val steps = (muscle.y(34.73, 48.0) - muscle.y(35.08, 48.0)) / (fat.y(18.42, 48.0) - fat.y(18.77, 48.0))
        near(1.0, steps, "equal kg, equal height")
    }

    @Test
    fun `Vocht keeps its own scale with the 12 percent padding above the minimum span`() {
        val water = CompositionChart.charts(dense, Lang.NL).of(CompositionKind.WATER)
        near(2.356, water.hi - water.lo, "water span") // 55.3..57.2 = 1.9 + 2 x 0.228
        near(56.25, (water.hi + water.lo) / 2, "water centre")
    }

    @Test
    fun `no water has two charts`() {
        val charts = CompositionChart.charts(noWater, Lang.NL)
        assertEquals(listOf(CompositionKind.FAT, CompositionKind.MUSCLE), charts.map { it.kind })
        near(2.0, charts[0].hi - charts[0].lo, "fat span is the minimum")
        near(2.0, charts[1].hi - charts[1].lo, "muscle span is the minimum")
    }

    @Test
    fun `one day and no composition draw no chart`() {
        assertTrue(CompositionChart.charts(decode(Fixtures.adr37WeightChartsOneDay), Lang.NL).isEmpty())
        assertTrue(CompositionChart.charts(decode(Fixtures.adr37WeightChartsNone), Lang.NL).isEmpty())
    }

    @Test
    fun `an older server body without points draws no chart`() {
        val root = Json.parseToJsonElement(Fixtures.adr37WeightChartsDense).jsonObject
        val old = JsonObject(root + ("composition" to JsonObject(root.getValue("composition").jsonObject - setOf("waterPct", "points", "fatLine", "muscleLine"))))
        assertTrue(CompositionChart.charts(decode(old.toString()), Lang.NL).isEmpty())
    }

    @Test
    fun `dots are thinned to at least 6 apart and the plot keeps the 6 inset on every side`() {
        val fat = CompositionChart.charts(dense, Lang.NL).of(CompositionKind.FAT)
        assertEquals(30, fat.thinned(320.0).size) // 3 days are 10.6 apart at 320: nothing to thin
        val kept = fat.thinned(160.0)
        assertTrue(kept.size in 2 until fat.dots.size, "thinned ${kept.size} of ${fat.dots.size}")
        kept.zipWithNext().forEach { (a, b) -> assertTrue(fat.x(b.day, 160.0) - fat.x(a.day, 160.0) >= 6.0) }
        assertEquals(fat.dots.first(), kept.first())
        near(6.0, fat.x(fat.dayFrom, 320.0), "left inset")
        near(314.0, fat.x(fat.dayTo, 320.0), "right inset")
        near(6.0, fat.y(fat.hi, 48.0), "top inset")
        near(42.0, fat.y(fat.lo, 48.0), "bottom inset")
        // The sparse owner has 8 points far apart: none are thinned.
        assertEquals(8, CompositionChart.charts(sparse, Lang.NL).first().thinned(320.0).size)
    }
}
