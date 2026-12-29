package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CurveSource
import dev.opencoach.mobile.api.EnergyCategories
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.api.EnergyItem
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.api.EnergyMomentEffect
import dev.opencoach.mobile.api.EnergyPatterns
import dev.opencoach.mobile.api.EnergyQuestion
import dev.opencoach.mobile.api.EnergyQuestionKind
import dev.opencoach.mobile.api.EnergyState
import dev.opencoach.mobile.api.ItemKind
import dev.opencoach.mobile.api.MomentEffect
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.text.EnergyGlyph
import dev.opencoach.mobile.text.EnergyOwnName
import dev.opencoach.mobile.text.Pt
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0034 E11b: the pure helpers of the Energie day. The names mirror the web's `energy.test.ts` (E8b, E10). */
class EnergyChartTest {
    private val utc: (Long) -> Int = { 0 }
    private val amsterdam: (Long) -> Int = { 3600 } // winter time: the fixtures are 7 December
    private val date = "2026-12-07"
    private fun moment(id: String, at: String, category: EnergyCategory? = EnergyCategory.VISIT) = EnergyMoment(id, category, if (category == null) 1 else null, at)

    // ---- times ----

    @Test
    fun `hhmm shows the local time of an instant`() {
        assertEquals("14:45", EnergyChart.hhmm("2026-12-07T13:45:00Z", amsterdam))
        assertEquals("00:30", EnergyChart.hhmm("2026-12-06T23:30:00Z", amsterdam))
    }

    @Test
    fun `composeAt makes the instant of a local time`() {
        assertEquals("2026-12-07T13:45:00Z", EnergyChart.composeAt(date, "14:45", amsterdam))
        assertEquals("2026-12-06T23:30:00Z", EnergyChart.composeAt(date, "00:30", amsterdam))
        assertNull(EnergyChart.composeAt(date, "", amsterdam))
        assertNull(EnergyChart.composeAt(date, "25:00", amsterdam))
    }

    @Test
    fun `minutesOfDay counts from local midnight of the day`() {
        assertEquals(14 * 60 + 45.0, EnergyChart.minutesOfDay("2026-12-07T13:45:00Z", date, amsterdam))
        assertEquals(-30.0, EnergyChart.minutesOfDay("2026-12-06T23:30:00Z", date, utc))
    }

    @Test
    fun `ageText says minutes below an hour and whole hours after`() {
        assertEquals("35 min geleden", EnergyChart.ageText(Lang.NL, 35))
        assertEquals("2 uur geleden", EnergyChart.ageText(Lang.NL, 125))
        assertEquals("3 uur geleden", EnergyChart.ageText(Lang.NL, 205))
    }

    @Test
    fun `durationText says min hour and hour min`() {
        assertEquals("30 min", EnergyChart.durationText(Lang.NL, 30))
        assertEquals("1 uur", EnergyChart.durationText(Lang.NL, 60))
        assertEquals("1 uur 30 min", EnergyChart.durationText(Lang.NL, 90))
    }

    @Test
    fun `the check is due from 16 00`() {
        assertFalse(EnergyChart.checkIsDue(15))
        assertTrue(EnergyChart.checkIsDue(16))
    }

    @Test
    fun `the nine durations start at Weet ik niet`() {
        assertEquals(listOf(null, 15, 30, 45, 60, 90, 120, 180, 240), EnergyChart.DURATIONS)
    }

    @Test
    fun `categoryName uses the fixed word or the own name`() {
        val own = listOf(EnergyOwnName(1, "Wandelen", EnergyIcon.WALK))
        assertEquals("Bezoek", EnergyChart.categoryName(Lang.NL, moment("a", "2026-12-07T10:00:00Z"), own))
        assertEquals("Wandelen", EnergyChart.categoryName(Lang.NL, moment("b", "2026-12-07T10:00:00Z", null), own))
        assertEquals("", EnergyChart.categoryName(Lang.NL, moment("c", "2026-12-07T10:00:00Z", null), emptyList()))
    }

    // ---- the line ----

    private fun pts(vararg minutes: Int) = minutes.map { Pt(it.toDouble(), 50.0) }

    @Test
    fun `a gap over an hour breaks the line`() {
        val runs = EnergyChart.lineRuns(pts(0, 30, 60, 200, 230))
        assertEquals(2, runs.size)
        assertEquals(3, runs[0].size)
    }

    @Test
    fun `a lone point is its own run`() {
        val runs = EnergyChart.lineRuns(pts(0, 30, 300, 600, 630))
        assertEquals(listOf(2, 1, 2), runs.map { it.size })
    }

    @Test
    fun `a mixed curve connects the Garmin night part whatever its spacing`() {
        // 0, 180 and 390 are the Garmin night samples; the first own sample is at 600
        val runs = EnergyChart.lineRuns(pts(0, 180, 390, 600, 630, 900), CurveSource.MIXED, 600.0, said = true)
        assertEquals(listOf(5, 1), runs.map { it.size }, "the night part and the own start join; the 270 minute hole after 630 breaks")
    }

    @Test
    fun `a mixed curve with no own point is one connected night`() {
        val runs = EnergyChart.lineRuns(pts(0, 180, 390), CurveSource.MIXED, null, said = true)
        assertEquals(1, runs.size)
    }

    @Test
    fun `an older server that sends no firstOwnAt connects nothing over an hour`() {
        val runs = EnergyChart.lineRuns(pts(0, 180, 390), CurveSource.MIXED, null, said = false)
        assertEquals(3, runs.size)
    }

    @Test
    fun `the mixed day fixture joins its night to the first own sample and breaks over an hour after it`() {
        val d = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayOkMixed)
        val runs = EnergyChart.runsOf(d, utc)
        assertEquals(listOf(5, 1, 3), runs.map { it.size })
    }

    @Test
    fun `levelAt interpolates inside a run and is null inside a gap`() {
        val runs = listOf(listOf(Pt(0.0, 40.0), Pt(60.0, 60.0)), listOf(Pt(300.0, 20.0), Pt(360.0, 20.0)))
        assertEquals(50.0, EnergyChart.levelAt(runs, 30.0))
        assertNull(EnergyChart.levelAt(runs, 200.0))
        assertEquals(20.0, EnergyChart.levelAt(runs, 330.0))
        assertEquals(20.0, EnergyChart.levelAt(runs, 400.0), "within an hour after the last point it keeps the last level")
        assertNull(EnergyChart.levelAt(runs, 1000.0))
    }

    // ---- markers ----

    private val flat = listOf(listOf(Pt(0.0, 50.0), Pt(1440.0, 50.0)))

    @Test
    fun `far apart markers all sit on the line`() {
        val spots = EnergyChart.markerSpots(listOf(moment("a", "2026-12-07T06:00:00Z"), moment("b", "2026-12-07T12:00:00Z")), flat, date, 600.0, 200.0, utc)
        assertEquals(listOf(0, 0), spots.map { it.lane })
        assertTrue(spots.none { it.gap })
    }

    @Test
    fun `a close marker goes to lane 1 up while it stays inside the plot`() {
        // level 20 = low on the plot (centre 160 of 200): there is room above
        val low = listOf(listOf(Pt(0.0, 20.0), Pt(1440.0, 20.0)))
        val spots = EnergyChart.markerSpots(listOf(moment("a", "2026-12-07T12:00:00Z"), moment("b", "2026-12-07T12:05:00Z")), low, date, 600.0, 200.0, utc)
        assertEquals(2, spots.size)
        assertEquals(1, spots[1].lane)
        assertEquals(-EnergyChart.LANE_PX, spots[1].dy)
    }

    @Test
    fun `a close marker goes down when there is no room above`() {
        val high = listOf(listOf(Pt(0.0, 90.0), Pt(1440.0, 90.0)))
        val spots = EnergyChart.markerSpots(listOf(moment("a", "2026-12-07T12:00:00Z"), moment("b", "2026-12-07T12:05:00Z")), high, date, 600.0, 400.0, utc)
        assertEquals(EnergyChart.LANE_PX, spots[1].dy)
    }

    @Test
    fun `a third close moment folds into the lane 1 marker as a count`() {
        val ms = listOf(moment("a", "2026-12-07T12:00:00Z"), moment("b", "2026-12-07T12:05:00Z"), moment("c", "2026-12-07T12:06:00Z"))
        val spots = EnergyChart.markerSpots(ms, flat, date, 600.0, 300.0, utc)
        assertEquals(2, spots.size)
        assertEquals(2, spots[1].more)
    }

    @Test
    fun `a moment in a data gap sits on the base line with no stem`() {
        val runs = listOf(listOf(Pt(0.0, 40.0), Pt(60.0, 40.0)))
        val spots = EnergyChart.markerSpots(listOf(moment("a", "2026-12-07T12:00:00Z")), runs, date, 600.0, 200.0, utc)
        assertTrue(spots[0].gap)
        assertEquals(100.0, spots[0].top)
    }

    // ---- text alternative ----

    @Test
    fun `the chart alternative names start wake lowest now limit and moments`() {
        val d = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayOkMixed)
        val alt = EnergyChart.chartAlt(Lang.NL, d, false, listOf("Bezoek", "Dutje"), utc)
        assertTrue(alt.contains("55"), alt)
        assertTrue(alt.contains("13:45"), alt)
        assertTrue(alt.contains("25"), alt)
        assertTrue(alt.contains("Bezoek, Dutje"), alt)
    }

    // #373: the line is drawn from midnight, the lowest counts from 08:00 (ADR 0034 §6.1), so the sentence says so on both days
    @Test
    fun `the chart alternative says that the lowest counts from 8 in the morning today and yesterday`() {
        val today = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayOkMixed)
        val yesterday = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayYesterday)
        for ((day, isYesterday) in listOf(today to false, yesterday to true)) {
            val lowest = assertNotNull(day.lowest)
            val time = EnergyChart.hhmm(lowest.at, amsterdam)
            val nl = EnergyChart.chartAlt(Lang.NL, day, isYesterday, emptyList(), amsterdam)
            assertTrue(nl.contains("Laagste vanaf 8 uur ’s ochtends: ${lowest.level}, rond $time."), nl)
            val en = EnergyChart.chartAlt(Lang.EN, day, isYesterday, emptyList(), amsterdam)
            assertTrue(en.contains("Lowest from 8 in the morning: ${lowest.level}, around $time."), en)
        }
    }

    // ---- insights ----

    @Test
    fun `the moment effect names the usual change and the extra`() {
        val fx = EnergyMomentEffect(before = 58, after = 44, delta = -14, usualDelta = -6, extra = -8)
        val l = EnergyChart.effectLines(Lang.NL, fx)
        assertTrue(l.moment.contains("58") && l.moment.contains("44"), l.moment)
        assertNotNull(l.extra)
        assertTrue(l.extra.contains("8"), l.extra)
    }

    @Test
    fun `the moment effect has no extra line without a usual change`() {
        val l = EnergyChart.effectLines(Lang.NL, EnergyMomentEffect(50, 40, -10, null, null))
        assertNull(l.extra)
    }

    @Test
    fun `a negative extra reads zakte meer and a positive one reads minder`() {
        val more = EnergyChart.effectLines(Lang.NL, EnergyMomentEffect(50, 40, -10, -2, -8)).extra
        val less = EnergyChart.effectLines(Lang.NL, EnergyMomentEffect(50, 60, 10, -2, 12)).extra
        assertNotNull(more)
        assertNotNull(less)
        assertTrue(more != less)
    }

    @Test
    fun `itemNames take a journal item from the journal words`() {
        val n = EnergyChart.itemNames(Lang.NL, EnergyItem(ItemKind.JOURNAL, "ALCOHOL"))
        assertEquals("Alcohol", n.label)
        assertEquals("alcohol", n.inline.lowercase())
    }

    @Test
    fun `an own item is named by its own name`() {
        val n = EnergyChart.itemNames(Lang.NL, EnergyItem(ItemKind.OWN, null, 1, "Wandelen"))
        assertEquals("Wandelen", n.label)
        assertEquals("Wandelen", n.inline)
    }

    @Test
    fun `itemIcon draws a picture for category nap relax and workout and none for own journal and stress`() {
        assertEquals(EnergyGlyph.Fixed(EnergyCategory.VISIT), EnergyChart.itemIcon(EnergyItem(ItemKind.CATEGORY, "VISIT")))
        assertEquals(EnergyGlyph.Fixed(EnergyCategory.NAP), EnergyChart.itemIcon(EnergyItem(ItemKind.GARMIN, "GARMIN_NAP")))
        assertEquals(EnergyGlyph.Fixed(EnergyCategory.REST), EnergyChart.itemIcon(EnergyItem(ItemKind.GARMIN, "GARMIN_RELAX")))
        assertEquals(EnergyGlyph.Picture(EnergyIcon.SPORT), EnergyChart.itemIcon(EnergyItem(ItemKind.GARMIN, "WORKOUT")))
        assertNull(EnergyChart.itemIcon(EnergyItem(ItemKind.GARMIN, "GARMIN_STRESS")))
        assertNull(EnergyChart.itemIcon(EnergyItem(ItemKind.OWN, null, 1, "x")))
        assertNull(EnergyChart.itemIcon(EnergyItem(ItemKind.JOURNAL, "ALCOHOL")))
    }

    // ---- the contract fixtures ----

    private val strict = Json { ignoreUnknownKeys = false; explicitNulls = true }

    @Test
    fun `every ADR 0034 day fixture decodes without an unknown key`() {
        for ((name, json) in mapOf(
            "ok-fine" to Fixtures.adr34EnergyDayOkFine, "ok-mixed" to Fixtures.adr34EnergyDayOkMixed, "stale" to Fixtures.adr34EnergyDayStale,
            "learning" to Fixtures.adr34EnergyDayLearning, "no-data-yet" to Fixtures.adr34EnergyDayNoDataYet, "no-garmin" to Fixtures.adr34EnergyDayNoGarmin,
            "consent-missing" to Fixtures.adr34EnergyDayConsentMissing, "yesterday" to Fixtures.adr34EnergyDayYesterday,
            "questions" to Fixtures.adr34EnergyDayQuestions, "ahead" to Fixtures.adr34EnergyDayAhead,
            "ahead-soon" to Fixtures.adr34EnergyDayAheadSoon, "ahead-waiting" to Fixtures.adr34EnergyDayAheadWaiting,
        )) {
            val d = ApiJson.decodeFromString<EnergyDay>(json)
            assertTrue(d.state != EnergyState.UNKNOWN, name)
            // the contract check proper: a key the app does not know fails here, for EVERY fixture
            strict.decodeFromString(EnergyDay.serializer(), json)
        }
    }

    private val weekFixtures = mapOf(
        "ok" to Fixtures.adr34EnergyWeekOk, "earlier" to Fixtures.adr34EnergyWeekEarlier, "little" to Fixtures.adr34EnergyWeekLittle,
        "no-garmin" to Fixtures.adr34EnergyWeekNoGarmin, "empty" to Fixtures.adr34EnergyWeekEmpty, "quiet" to Fixtures.adr34EnergyWeekQuiet,
        "clock" to Fixtures.adr34EnergyWeekClock, "consent-missing" to Fixtures.adr34EnergyWeekConsentMissing,
    )

    @Test
    fun `every ADR 0034 week fixture decodes without an unknown key`() {
        for ((name, json) in weekFixtures) {
            val w = ApiJson.decodeFromString<dev.opencoach.mobile.api.EnergyWeek>(json)
            assertTrue(w.state != dev.opencoach.mobile.api.WeekState.UNKNOWN, name)
            // the contract check proper: a key the app does not know fails here, for EVERY fixture
            val s = strict.decodeFromString(dev.opencoach.mobile.api.EnergyWeek.serializer(), json)
            if (s.state == dev.opencoach.mobile.api.WeekState.OK) {
                assertEquals(7, s.days.size, name)
                assertEquals(4, s.weeks?.series?.size, name)
                assertEquals(3, s.weeks?.blocks?.size, name)
                assertTrue(s.days.none { it.measured == dev.opencoach.mobile.api.DayMeasured.UNKNOWN }, name)
            }
        }
        assertEquals("EnergyWeek(redacted)", ApiJson.decodeFromString<dev.opencoach.mobile.api.EnergyWeek>(Fixtures.adr34EnergyWeekOk).toString())
    }

    @Test
    fun `a week of a newer server is read with what the app knows`() {
        val w = ApiJson.decodeFromString<dev.opencoach.mobile.api.EnergyWeek>("""{"state":"NEW","days":[{"date":"2026-12-09","start":"2026-12-08T23:00:00Z","end":"2026-12-09T23:00:00Z","measured":"SOMETHING","extra":1}]}""")
        assertEquals(dev.opencoach.mobile.api.WeekState.UNKNOWN, w.state)
        assertEquals(dev.opencoach.mobile.api.DayMeasured.UNKNOWN, w.days.single().measured)
        assertEquals(emptyList(), w.days.single().curve.points)
        assertNull(w.days.single().scores)
    }

    @Test
    fun `the questions of the day and an asked moment arrive as the contract says`() {
        val d = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayQuestions)
        assertEquals(listOf(EnergyQuestionKind.NAP, EnergyQuestionKind.DOWN), d.questions?.map { it.kind })
        assertEquals(listOf(null to null, 52 to 43), d.questions?.map { it.before to it.after })
        assertEquals(listOf(true), d.moments.map { it.asked })
        // a kind of a newer server is not a broken day, and a server from before the questions has none
        assertEquals(EnergyQuestionKind.UNKNOWN, ApiJson.decodeFromString<EnergyQuestion>("""{"id":"q","kind":"NEW","start":"a","end":"b"}""").kind)
        assertNull(ApiJson.decodeFromString<EnergyDay>("""{"date":"2026-12-07","state":"OK"}""").questions)
        assertEquals(emptyList(), ApiJson.decodeFromString<EnergyDay>("""{"date":"2026-12-07","state":"OK","questions":[]}""").questions)
    }

    @Test
    fun `an absent effect is unknown and a present null is too few readings`() {
        val d = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayOkMixed)
        val tooFew = d.moments.first { it.id.endsWith("02") }
        assertIs<MomentEffect.TooFew>(tooFew.effect)
        assertIs<MomentEffect.Known>(d.moments.first { it.id.endsWith("01") }.effect)
        val fresh = ApiJson.decodeFromString<EnergyMoment>("""{"id":"x","category":"VISIT","ownCategory":null,"at":"2026-12-07T10:00:00Z","minutes":null}""")
        assertIs<MomentEffect.Unknown>(fresh.effect)
    }

    @Test
    fun `a mixed curve without firstOwnAt is not said and a null firstOwnAt is said`() {
        val mixed = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayOkMixed)
        assertTrue(mixed.curve.firstOwnSaid)
        val fine = ApiJson.decodeFromString<EnergyDay>(Fixtures.adr34EnergyDayOkFine)
        assertTrue(fine.curve.firstOwnSaid)
        assertNull(fine.curve.firstOwnAt)
        val old = ApiJson.decodeFromString<EnergyDay>("""{"date":"2026-12-07","state":"OK","curve":{"source":"MIXED","points":[]}}""")
        assertFalse(old.curve.firstOwnSaid)
    }

    @Test
    fun `the categories and patterns fixtures decode`() {
        assertEquals(6, ApiJson.decodeFromString<EnergyCategories>(Fixtures.adr34EnergyCategories).fixed.size)
        assertTrue(ApiJson.decodeFromString<EnergyPatterns>(Fixtures.adr34EnergyPatternsOk).cards.isNotEmpty())
        strict.decodeFromString(EnergyCategories.serializer(), Fixtures.adr34EnergyCategories)
        for (json in listOf(Fixtures.adr34EnergyPatternsOk, Fixtures.adr34EnergyPatternsLearning, Fixtures.adr34EnergyPatternsConsentMissing, Fixtures.adr34EnergyPatternsUnclear)) {
            strict.decodeFromString(EnergyPatterns.serializer(), json)
        }
        val unclear = strict.decodeFromString(EnergyPatterns.serializer(), Fixtures.adr34EnergyPatternsUnclear)
        assertEquals(26, unclear.lookback?.weeks)
        assertEquals(59, unclear.lookback?.loggingDays)
        assertEquals(listOf("GROCERIES", null, "GARMIN_NAP"), unclear.unclear.map { it.item.code })
        assertEquals("Hardlopen", unclear.unclear[1].item.name)
        // the ok body now also carries its own category "Lezen" that is not clear (ADR 0034 amendment of #337); the empty list keeps its case in the learning body
        assertEquals(listOf("Lezen"), ApiJson.decodeFromString<EnergyPatterns>(Fixtures.adr34EnergyPatternsOk).unclear.map { it.item.name }, "the ok body names the one that is not clear")
        assertEquals(emptyList(), ApiJson.decodeFromString<EnergyPatterns>(Fixtures.adr34EnergyPatternsLearning).unclear, "the learning body has an empty list")
    }

    @Test
    fun `a time typed by a person is read as HH mm or refused`() {
        val table = mapOf(
            "14:45" to "14:45", "9:05" to "09:05", "1445" to "14:45", "14.45" to "14:45", "945" to "09:45", " 14:45 " to "14:45",
            "24:00" to null, "12:60" to null, "" to null, "1:5" to null, "abc" to null, "14:4" to null,
        )
        for ((typed, expected) in table) assertEquals(expected, EnergyChart.parseTime(typed), "typed '$typed'")
    }
}
